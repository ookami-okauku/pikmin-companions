package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

// お宝センサーの探知(サーバー)。持ち物(ホットバー・オフハンドも)にセンサーがあり、探知が on で、対象を選んでいる人だけ。
// ・探す(SearchJob): まわりのチャンクの区切り(16×16×16)を、近い順に少しずつ調べる。
//   区切りのパレット(入っているブロックの種類の表)に対象がなければ、中は見ない。読みこまれていないチャンクは飛ばす(読みこまない)。
//   見つけたものより近い区切りが残っていなければ、そこで終わり(いちばん近いものが決まる)。
//   1tick に調べる量は、全員あわせて GLOBAL_BUDGET まで。人数で分けて、順番を毎tick回す(だれかに偏らない)。
// ・知らせる(1秒ごと): 決まった結果から、距離の段階・向き・高さの上下だけを画面へ送る(座標は送らない)。
// ・探し直す: 対象を変えた・世界を移った・離れた(RESEARCH_MOVE_DISTANCE)・時間がたった(RESEARCH_INTERVAL_TICKS)・
//   見つけたものが壊された/チャンクが読みこまれなくなったとき。探し直しの途中は、前の結果を使う(途中の結果は使わない)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public final class TreasureSensorTracker {

    // ★探知範囲(ブロック、3次元の距離)
    public static final int RANGE = 64;
    // ★結果を画面へ知らせる間かく(tick)。20 = 1秒
    private static final int UPDATE_INTERVAL_TICKS = 20;
    // ★時間がたったら探し直す(tick)。新しく近くに来たもの・より近いものに切りかえるため
    private static final int RESEARCH_INTERVAL_TICKS = 100;
    // ★探した場所からこれだけ動いたら探し直す(ブロック)
    private static final double RESEARCH_MOVE_DISTANCE = 8.0;
    // ★1tick に全員あわせて使える量。パレットを見る = 1、区切りの中を全部見る = SCAN_COST
    private static final int GLOBAL_BUDGET = 512;
    private static final int SCAN_COST = 64;
    // ★高さの矢印を出す差(ブロック)。これより小さい差は「同じくらいの高さ」
    private static final double HEIGHT_ARROW_THRESHOLD = 2.0;
    // ★距離の段階のさかいめ(ブロック)。遠い順。これより遠ければ 1・2・3・4・5 段階、STAR_DISTANCE 以内で星
    private static final double[] LEVEL_DISTANCES = {32.0, 16.0, 8.0, 3.0, 1.0};
    public static final int MAX_LEVEL = 6;   // 5段階 + 星

    private static final Map<UUID, Tracker> TRACKERS = new HashMap<>();
    private static int rotation = 0;

    // ---- プレイヤーごとの状態 ----
    private static final class Tracker {
        ResourceKey<Level> dimension;
        TreasureTargets.Target target;
        @Nullable
        BlockPos result;            // 決まった結果(なければ null)
        boolean searched;           // 1回でも探し終わったか
        @Nullable
        SearchJob job;              // 探している途中
        Vec3 lastOrigin = Vec3.ZERO;
        long lastSearchEnd;
        int updateTimer;
        boolean dirty = true;       // すぐ画面へ知らせる
    }

    // ---- 少しずつ探す ----
    private static final class SearchJob {
        final TreasureTargets.Target target;
        final Vec3 origin;
        final long[] sections;      // 近い順の区切りの位置(SectionPos.asLong)
        final double[] minDistSq;   // 区切りまでのいちばん近い距離の2乗
        int index;
        @Nullable
        BlockPos best;
        double bestDistSq = Double.MAX_VALUE;

        SearchJob(ServerLevel level, TreasureTargets.Target target, Vec3 origin) {
            this.target = target;
            this.origin = origin;
            int ox = SectionPos.blockToSectionCoord(Mth.floor(origin.x));
            int oz = SectionPos.blockToSectionCoord(Mth.floor(origin.z));
            int minY = Math.max(level.getMinSection(), SectionPos.blockToSectionCoord(Mth.floor(origin.y) - RANGE));
            int maxY = Math.min(level.getMaxSection() - 1, SectionPos.blockToSectionCoord(Mth.floor(origin.y) + RANGE));
            int r = SectionPos.blockToSectionCoord(RANGE) + 1;
            double rangeSq = (double) RANGE * RANGE;
            List<long[]> list = new ArrayList<>();
            for (int cx = ox - r; cx <= ox + r; cx++) {
                for (int cz = oz - r; cz <= oz + r; cz++) {
                    for (int sy = minY; sy <= maxY; sy++) {
                        double d = distSqToSection(origin, cx, sy, cz);
                        if (d <= rangeSq) {
                            list.add(new long[] {SectionPos.asLong(cx, sy, cz), Double.doubleToRawLongBits(d)});
                        }
                    }
                }
            }
            list.sort((a, b) -> Double.compare(Double.longBitsToDouble(a[1]), Double.longBitsToDouble(b[1])));
            this.sections = new long[list.size()];
            this.minDistSq = new double[list.size()];
            for (int i = 0; i < list.size(); i++) {
                this.sections[i] = list.get(i)[0];
                this.minDistSq[i] = Double.longBitsToDouble(list.get(i)[1]);
            }
        }

        boolean finished() {
            return this.index >= this.sections.length
                    || (this.best != null && this.bestDistSq <= this.minDistSq[this.index]);
        }

        // budget だけ進める。使った量を返す
        int step(ServerLevel level, int budget) {
            int used = 0;
            double rangeSq = (double) RANGE * RANGE;
            while (used < budget && !this.finished()) {
                long packed = this.sections[this.index++];
                int cx = SectionPos.x(packed);
                int sy = SectionPos.y(packed);
                int cz = SectionPos.z(packed);
                used += 1;
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);   // 読みこまれていなければ null(読みこまない)
                if (chunk == null) {
                    continue;
                }
                LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(sy));
                if (section.hasOnlyAir() || !section.getStates().maybeHas(this.target::matches)) {
                    continue;   // パレットに対象がない区切りは、中を見ない
                }
                used += SCAN_COST;
                int baseX = SectionPos.sectionToBlockCoord(cx);
                int baseY = SectionPos.sectionToBlockCoord(sy);
                int baseZ = SectionPos.sectionToBlockCoord(cz);
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            if (!this.target.matches(section.getBlockState(x, y, z))) {
                                continue;
                            }
                            double dx = baseX + x + 0.5 - this.origin.x;
                            double dy = baseY + y + 0.5 - this.origin.y;
                            double dz = baseZ + z + 0.5 - this.origin.z;
                            double d = dx * dx + dy * dy + dz * dz;
                            if (d <= rangeSq && d < this.bestDistSq) {
                                this.bestDistSq = d;
                                this.best = new BlockPos(baseX + x, baseY + y, baseZ + z);
                            }
                        }
                    }
                }
            }
            return used;
        }
    }

    private static double distSqToSection(Vec3 p, int cx, int sy, int cz) {
        double minX = cx * 16.0;
        double minY = sy * 16.0;
        double minZ = cz * 16.0;
        double dx = Math.max(Math.max(minX - p.x, 0.0), p.x - (minX + 16.0));
        double dy = Math.max(Math.max(minY - p.y, 0.0), p.y - (minY + 16.0));
        double dz = Math.max(Math.max(minZ - p.z, 0.0), p.z - (minZ + 16.0));
        return dx * dx + dy * dy + dz * dz;
    }

    // 体の真ん中あたり(距離をはかる基準)
    private static Vec3 center(ServerPlayer player) {
        return player.position().add(0.0, player.getBbHeight() * 0.5, 0.0);
    }

    // 持ち物にセンサーがあって、探知が on で、対象を選んでいるか(いくつあっても1つ分だけ)
    @Nullable
    private static TreasureTargets.Target activeTarget(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) {
            return null;
        }
        boolean holding = TreasureSensorItem.hasAny(player);   // 持ち物のどこかにあればよい(ユーザーの指定。前は手に持つときだけ)
        if (!holding || !TreasureSensorSettings.isEnabled(player)) {
            return null;
        }
        return TreasureSensorSettings.getTarget(player);
    }

    // ---- 毎tick ----

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        List<ServerPlayer> searching = new ArrayList<>();

        // 使っていない人を外す・状態を合わせる
        Iterator<Map.Entry<UUID, Tracker>> it = TRACKERS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Tracker> e = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null) {
                it.remove();   // ログアウト
            } else if (activeTarget(player) == null) {
                it.remove();
                send(player, Gauge.HIDDEN);
            }
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            TreasureTargets.Target target = activeTarget(player);
            if (target == null) {
                continue;
            }
            Tracker t = TRACKERS.get(player.getUUID());
            if (t == null || t.target != target || t.dimension != player.level().dimension()) {
                t = new Tracker();   // はじめて・対象を変えた・世界を移った: 前の結果を捨てる
                t.target = target;
                t.dimension = player.level().dimension();
                TRACKERS.put(player.getUUID(), t);
            }
            tickTracker(player, t);
            if (t.job != null) {
                searching.add(player);
            }
        }

        // 探している人で、量を分ける(順番を毎tick回す)
        if (!searching.isEmpty()) {
            int n = searching.size();
            int share = Math.max(SCAN_COST + 1, GLOBAL_BUDGET / n);
            int left = GLOBAL_BUDGET;
            rotation = (rotation + 1) % n;
            for (int i = 0; i < n && left > 0; i++) {
                ServerPlayer player = searching.get((rotation + i) % n);
                Tracker t = TRACKERS.get(player.getUUID());
                if (t == null || t.job == null) {
                    continue;
                }
                left -= t.job.step(player.serverLevel(), Math.min(share, left));
                if (t.job.finished()) {
                    t.result = t.job.best;
                    t.lastOrigin = t.job.origin;
                    t.lastSearchEnd = player.level().getGameTime();
                    t.searched = true;
                    t.job = null;
                    t.dirty = true;
                }
            }
        }
    }

    private static void tickTracker(ServerPlayer player, Tracker t) {
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        Vec3 here = center(player);

        // 見つけたものが、まだあるか(壊された・チャンクが読みこまれなくなった)
        if (t.result != null && (!level.isLoaded(t.result) || !t.target.matches(level.getBlockState(t.result)))) {
            t.result = null;
            t.searched = false;   // すぐ探し直す
            t.dirty = true;
        }
        // 探し直すか
        if (t.job == null) {
            boolean moved = here.distanceTo(t.lastOrigin) > RESEARCH_MOVE_DISTANCE;
            boolean old = now - t.lastSearchEnd >= RESEARCH_INTERVAL_TICKS;
            if (!t.searched || moved || old) {
                t.job = new SearchJob(level, t.target, here);
            }
        }

        if (--t.updateTimer <= 0 || t.dirty) {
            t.updateTimer = UPDATE_INTERVAL_TICKS;
            t.dirty = false;
            send(player, gaugeFor(player, t, here));
        }
    }

    // 決まった結果から、画面へ送るもの(段階・向き・高さ)を作る
    private static Gauge gaugeFor(ServerPlayer player, Tracker t, Vec3 here) {
        boolean searching = !t.searched && t.job != null;
        if (t.result == null) {
            return new Gauge(0, 0.0F, 0, t.target.id, searching);
        }
        Vec3 c = Vec3.atCenterOf(t.result);
        double dist = c.distanceTo(here);
        int level = 0;
        if (dist <= RANGE) {
            level = 1;
            for (double edge : LEVEL_DISTANCES) {
                if (dist <= edge) {
                    level++;
                }
            }
        }
        if (level == 0) {
            return new Gauge(0, 0.0F, 0, t.target.id, searching);
        }
        float yaw = (float) (Mth.atan2(c.z - here.z, c.x - here.x) * Mth.RAD_TO_DEG) - 90.0F;   // マイクラの向きの数え方
        double dy = c.y - here.y;
        int vertical = dy > HEIGHT_ARROW_THRESHOLD ? 1 : dy < -HEIGHT_ARROW_THRESHOLD ? -1 : 0;
        return new Gauge(level, yaw, vertical, t.target.id, false);
    }

    private static void send(ServerPlayer player, Gauge gauge) {
        PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new GaugePacket(gauge));
    }

    // 世界を移った・死んだ・ログアウト: 前の結果を捨てる
    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        TRACKERS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        TRACKERS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        TRACKERS.remove(event.getEntity().getUUID());
    }

    // ---- 画面へ送るもの ----

    // level: 0 = 対象なし、1〜5 = ゲージの数、6 = 5 + 星 / -1 = HUD を消す
    // yaw: 対象への向き(世界の向き、プレイヤーの向きと比べて矢印にする) / vertical: 1 上・-1 下・0 同じくらい
    public record Gauge(int level, float yaw, int vertical, String targetId, boolean searching) {
        public static final Gauge HIDDEN = new Gauge(-1, 0.0F, 0, "", false);
    }

    public static class GaugePacket {
        private final Gauge gauge;

        public GaugePacket(Gauge gauge) {
            this.gauge = gauge;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeByte(this.gauge.level());
            buf.writeFloat(this.gauge.yaw());
            buf.writeByte(this.gauge.vertical());
            buf.writeUtf(this.gauge.targetId(), 64);
            buf.writeBoolean(this.gauge.searching());
        }

        public static GaugePacket decode(FriendlyByteBuf buf) {
            return new GaugePacket(new Gauge(buf.readByte(), buf.readFloat(), buf.readByte(),
                    buf.readUtf(64), buf.readBoolean()));
        }

        public static void handle(GaugePacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> com.pikmin.companions.client.TreasureGaugeHud.receive(msg.gauge)));
            ctx.get().setPacketHandled(true);
        }
    }

    // 段階 → 探知音の間かく(tick)。0 は鳴らさない(画面側で使う)
    public static final int[] BEEP_INTERVALS = {0, 60, 40, 20, 10, 4, 4};

    static {
        if (BEEP_INTERVALS.length != MAX_LEVEL + 1) {
            throw new IllegalStateException("BEEP_INTERVALS: " + Arrays.toString(BEEP_INTERVALS));
        }
    }

    private TreasureSensorTracker() {
    }
}
