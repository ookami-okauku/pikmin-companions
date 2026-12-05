package com.pikmin.companions;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

// 木こり(ユーザーの指定: 整地の木こりはなくして、別の機能に。整地のように範囲を決めて、そこの木を切る)。
// 木こりの杭(LumberMarkerItem)で地面を2か所右クリックすると、木こりの範囲(森)ができる。
// 範囲の中に根元がある木を、そばで解散しているピクミン・木こりの係が、幹をよじ登って上の原木から壊す(LumberGoal)。
// ・範囲はプレイヤーごとに MAX_FORESTS 個まで。畑と同じで終わらない。世界ごとの SavedData "pikmin_lumber"
// ・範囲ごとのチェスト(切った原木を運ぶ。苗木もここから取る)
// ・苗木を植える(replant、範囲ごと。初めはオフ。インベントリの「木こりの設定」タブ client/LumberScreen で切りかえ):
//   切った木の根元(stumps に覚える)に、チェストの苗木を植える(同じ種類を優先)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class LumberData extends SavedData {

    private static final String FILE_NAME = "pikmin_lumber";

    // ★1人が持てる範囲の数・範囲の大きさの上限(横・奥行き)
    public static final int MAX_FORESTS = 16;
    public static final int MAX_SIZE = 48;
    // ★木の根元を探す高さ: 杭の地面の、この段数下から、上この段数まで
    public static final int DEPTH_BELOW = 1;
    public static final int HEIGHT_ABOVE = 4;
    // ★1本の木とみなす原木の数の上限・根元からの横の広がり(ブロック)
    public static final int TREE_MAX_LOGS = 256;
    public static final int TREE_RADIUS = 8;

    // 木こりの範囲(番号・角・杭の地面の高さ・チェスト・苗木を植えるか・苗木を植える根元(切った木のあと))
    public record Forest(long id, int minX, int minZ, int maxX, int maxZ, int baseY, @Nullable BlockPos chest,
                         boolean replant, List<BlockPos> stumps, AreaHeight height) {
        // 前からの作り方(高さは自動。あとで拠点に合わせる)
        public Forest(long id, int minX, int minZ, int maxX, int maxZ, int baseY, @Nullable BlockPos chest, boolean replant, List<BlockPos> stumps) {
            this(id, minX, minZ, maxX, maxZ, baseY, chest, replant, stumps, AreaHeight.DEFAULT);
        }

        public Forest withHeight(AreaHeight newHeight) {
            return new Forest(id, minX, minZ, maxX, maxZ, baseY, chest, replant, stumps, newHeight);
        }

        // 高さは範囲ごと(AreaHeight。初めは自動 = 拠点の高さと同じ。ユーザーの指定)
        public int yMin() {
            return height.yMin(baseY);
        }

        public int yMax() {
            return height.yMax(baseY);
        }

        public AABB box() {
            return new AABB(minX, yMin(), minZ, maxX + 1, yMax() + 1, maxZ + 1);
        }

        // 根元(や切り株)がこの範囲の中か
        public boolean containsBase(BlockPos pos) {
            return pos.getX() >= minX && pos.getX() <= maxX && pos.getZ() >= minZ && pos.getZ() <= maxZ
                    && pos.getY() >= yMin() && pos.getY() <= yMax();
        }

        public boolean isNear(double x, double y, double z, double margin) {
            return x >= minX - margin && x <= maxX + 1 + margin && z >= minZ - margin && z <= maxZ + 1 + margin
                    && y >= yMin() - margin && y <= yMax() + 1 + margin;
        }

        public double distanceTo(double x, double z) {
            double dx = Math.max(0.0D, Math.max(minX - x, x - (maxX + 1)));
            double dz = Math.max(0.0D, Math.max(minZ - z, z - (maxZ + 1)));
            return Math.sqrt(dx * dx + dz * dz);
        }

        public BlockPos center() {
            return new BlockPos((minX + maxX) / 2, baseY + 1, (minZ + maxZ) / 2);
        }

        public int sizeX() {
            return maxX - minX + 1;
        }

        public int sizeZ() {
            return maxZ - minZ + 1;
        }

        public Forest withChest(@Nullable BlockPos newChest) {
            return new Forest(id, minX, minZ, maxX, maxZ, baseY, newChest, replant, stumps, height);
        }

        public Forest withReplant(boolean newReplant) {
            return new Forest(id, minX, minZ, maxX, maxZ, baseY, chest, newReplant, newReplant ? stumps : List.of(), height);
        }

        public Forest withStumps(List<BlockPos> newStumps) {
            return new Forest(id, minX, minZ, maxX, maxZ, baseY, chest, replant, List.copyOf(newStumps), height);
        }
    }

    private final Map<UUID, List<Forest>> forests = new HashMap<>();
    private final Map<UUID, BlockPos> firstStakes = new HashMap<>();
    // ★範囲ごとの回収役の人数(範囲の id → 人数。保存する。ユーザーの指定: 登る係は原木を下に落とし、回収役が運ぶ)
    public static final int MAX_COLLECTORS = 30;
    private final Map<Long, Integer> collectors = new HashMap<>();

    public static LumberData get(ServerLevel level) {
        LumberData data = level.getDataStorage().computeIfAbsent(LumberData::load, LumberData::new, FILE_NAME);
        if (!data.autoChecked) {
            data.autoChecked = true;   // 読みこんだら1回、自動の高さを拠点に合わせる(前のセーブ・拠点の高さが変わっていたとき)
            HomeBase homes = HomeBase.get(level);
            for (UUID owner : new ArrayList<>(data.forests.keySet())) {
                data.refreshAuto(owner, homes.getBase(owner));
            }
        }
        return data;
    }

    // 読みこんだあと、自動の高さを合わせたか(保存しない)
    private boolean autoChecked = false;

    // 自動の高さを、拠点に合わせ直す(AreaHeight.refreshOwner)
    public void refreshAuto(UUID owner, @Nullable HomeBase.Base base) {
        List<Forest> list = this.forests.get(owner);
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            Forest a = list.get(i);
            AreaHeight h = a.height().resolved(base, a.baseY());
            if (!h.equals(a.height())) {
                list.set(i, a.withHeight(h));
                this.setDirty();
            }
        }
    }

    // 番号(0から)の範囲の高さを変える(設定タブの「高さ」。AreaHeight.SetPacket)
    public void changeHeight(UUID owner, int index, java.util.function.BiFunction<AreaHeight, Integer, AreaHeight> change) {
        List<Forest> list = this.forests.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        Forest a = list.get(index);
        list.set(index, a.withHeight(change.apply(a.height(), a.baseY())));
        this.setDirty();
    }

    private static LumberData load(CompoundTag tag) {
        LumberData data = new LumberData();
        ListTag list = tag.getList("Forests", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag one = list.getCompound(i);
            BlockPos chest = one.contains("Chest") ? BlockPos.of(one.getLong("Chest")) : null;
            List<BlockPos> stumps = new ArrayList<>();
            for (long p : one.getLongArray("Stumps")) {
                stumps.add(BlockPos.of(p));
            }
            data.forests.computeIfAbsent(one.getUUID("Owner"), k -> new ArrayList<>())
                    .add(new Forest(one.getLong("Id"), one.getInt("MinX"), one.getInt("MinZ"), one.getInt("MaxX"),
                            one.getInt("MaxZ"), one.getInt("BaseY"), chest, one.getBoolean("Replant"), List.copyOf(stumps))
                            .withHeight(AreaHeight.load(one)));
            if (one.getInt("Collectors") > 0) {
                data.collectors.put(one.getLong("Id"), one.getInt("Collectors"));
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, List<Forest>> e : this.forests.entrySet()) {
            for (Forest f : e.getValue()) {
                CompoundTag one = new CompoundTag();
                one.putUUID("Owner", e.getKey());
                one.putLong("Id", f.id());
                one.putInt("MinX", f.minX());
                one.putInt("MinZ", f.minZ());
                one.putInt("MaxX", f.maxX());
                one.putInt("MaxZ", f.maxZ());
                one.putInt("BaseY", f.baseY());
                f.height().save(one);
                if (f.chest() != null) {
                    one.putLong("Chest", f.chest().asLong());
                }
                one.putBoolean("Replant", f.replant());
                one.putLongArray("Stumps", f.stumps().stream().mapToLong(BlockPos::asLong).toArray());
                one.putInt("Collectors", this.collectors.getOrDefault(f.id(), 0));
                list.add(one);
            }
        }
        tag.put("Forests", list);
        return tag;
    }

    // ---- 範囲 ----

    public List<Forest> getForests(UUID owner) {
        List<Forest> list = this.forests.get(owner);
        return list == null ? List.of() : Collections.unmodifiableList(list);
    }

    @Nullable
    public Forest getForest(UUID owner, long id) {
        for (Forest f : this.getForests(owner)) {
            if (f.id() == id) {
                return f;
            }
        }
        return null;
    }

    public boolean addForest(UUID owner, Forest forest) {
        List<Forest> list = this.forests.computeIfAbsent(owner, k -> new ArrayList<>());
        if (list.size() >= MAX_FORESTS) {
            return false;
        }
        this.firstStakes.remove(owner);
        list.add(forest);
        this.setDirty();
        return true;
    }

    // その場所をふくむ範囲を消す。消したら番号(1から)、なければ 0
    public int removeForestAt(UUID owner, BlockPos pos) {
        List<Forest> list = this.forests.get(owner);
        if (list == null) {
            return 0;
        }
        for (int i = 0; i < list.size(); i++) {
            Forest f = list.get(i);
            if (pos.getX() >= f.minX() && pos.getX() <= f.maxX() && pos.getZ() >= f.minZ() && pos.getZ() <= f.maxZ()
                    && pos.getY() >= f.yMin() - 1 && pos.getY() <= f.yMax()) {
                list.remove(i);
                this.setDirty();
                return i + 1;
            }
        }
        return 0;
    }

    public boolean removeForest(UUID owner, int index) {
        List<Forest> list = this.forests.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return false;
        }
        list.remove(index);
        this.setDirty();
        return true;
    }

    // その範囲の回収役の人数(0 = 回収役なし。今までどおり、登ったピクミンが自分で運ぶ)
    public int getCollectors(long forestId) {
        return this.collectors.getOrDefault(forestId, 0);
    }

    public void changeCollectors(UUID owner, int index, int delta) {
        List<Forest> list = this.forests.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        long id = list.get(index).id();
        this.collectors.put(id, Math.max(0, Math.min(MAX_COLLECTORS, this.getCollectors(id) + delta)));
        this.setDirty();
    }

    public void toggleReplant(UUID owner, int index) {
        List<Forest> list = this.forests.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        Forest f = list.get(index);
        list.set(index, f.withReplant(!f.replant()));
        this.setDirty();
    }

    // 苗木を植える根元を足す・消す(植えるのがオンの範囲だけ)
    public void addStump(UUID owner, long id, BlockPos pos) {
        this.updateStumps(owner, id, stumps -> {
            if (!stumps.contains(pos)) {
                stumps.add(pos.immutable());
            }
        });
    }

    public void removeStump(UUID owner, long id, BlockPos pos) {
        this.updateStumps(owner, id, stumps -> stumps.remove(pos));
    }

    private void updateStumps(UUID owner, long id, java.util.function.Consumer<List<BlockPos>> change) {
        List<Forest> list = this.forests.get(owner);
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            Forest f = list.get(i);
            if (f.id() == id && f.replant()) {
                List<BlockPos> stumps = new ArrayList<>(f.stumps());
                change.accept(stumps);
                list.set(i, f.withStumps(stumps));
                this.setDirty();
                return;
            }
        }
    }


    @Nullable
    public BlockPos getFirstStake(UUID owner) {
        return this.firstStakes.get(owner);
    }

    public void setFirstStake(UUID owner, BlockPos pos) {
        this.firstStakes.put(owner, pos.immutable());
    }

    public boolean cancelFirstStake(UUID owner) {
        return this.firstStakes.remove(owner) != null;
    }

    // ---- 木の形 ----

    public static boolean isLog(Level level, BlockPos pos) {
        return level.getBlockState(pos).is(BlockTags.LOGS);
    }

    // 竹(ユーザーの指定: 木こりは竹も切る)。竹は1本の柱として、まっすぐ上だけをたどる
    public static boolean isBamboo(Level level, BlockPos pos) {
        return level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.BAMBOO);
    }

    // 切ってよい竹の根元か: いちばん下の竹で、上にも竹がある(いちばん下の1本は残して、また伸びるようにする)
    public static boolean isBambooBase(Level level, BlockPos pos) {
        return isBamboo(level, pos) && !isBamboo(level, pos.below()) && isBamboo(level, pos.above());
    }

    // 原木からつながった原木のうち、いちばん低いもの(根元)
    public static BlockPos findBase(Level level, BlockPos log) {
        BlockPos base = log;
        for (BlockPos p : connectedLogs(level, log, Integer.MIN_VALUE, log)) {
            if (p.getY() < base.getY()) {
                base = p;
            }
        }
        return base;
    }

    // 根元から上(同じ高さもふくむ)につながった原木。根元がもう壊れていても、そのまわりからたどる
    public static List<BlockPos> treeLogs(Level level, BlockPos base) {
        if (isBamboo(level, base)) {
            return bambooAbove(level, base);
        }
        return connectedLogs(level, base, base.getY(), base);
    }

    // 竹の根元より上の竹(根元そのものは切らずに残す)。上から切るので、切った竹の上にあった竹は残らない
    private static List<BlockPos> bambooAbove(Level level, BlockPos base) {
        List<BlockPos> stalk = new ArrayList<>();
        BlockPos at = base.above();
        while (stalk.size() < BAMBOO_MAX_HEIGHT && isBamboo(level, at)) {
            stalk.add(at);
            at = at.above();
        }
        return stalk;
    }

    // ★竹をたどる高さの上限(マイクラの竹は16〜ほどまで伸びる)
    private static final int BAMBOO_MAX_HEIGHT = 32;

    // 切っても、ほかの原木が根元から切りはなされない原木(枝の先っぽ)。
    // 根元からたどったとき、その先にたどる原木がないもの。ここから切れば、横にのびた枝が途中で切れて残らない
    // (前は同じ高さなら近いものから切っていて、枝を幹がわから切ると、その先の原木が木から外れて切り忘れていた)
    public static List<BlockPos> cuttableLogs(Level level, BlockPos base) {
        if (isBamboo(level, base)) {
            return bambooAbove(level, base);
        }
        List<BlockPos> logs = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Set<Long> parents = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(base);
        seen.add(base.asLong());
        if (isLog(level, base)) {
            logs.add(base);
        }
        int minY = base.getY();
        while (!queue.isEmpty() && logs.size() < TREE_MAX_LOGS) {
            BlockPos at = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos next = at.offset(dx, dy, dz);
                        if (next.getY() < minY || !seen.add(next.asLong())
                                || Math.abs(next.getX() - base.getX()) > TREE_RADIUS
                                || Math.abs(next.getZ() - base.getZ()) > TREE_RADIUS) {
                            continue;
                        }
                        if (isLog(level, next)) {
                            logs.add(next);
                            queue.add(next);
                            parents.add(at.asLong());
                        }
                    }
                }
            }
        }
        List<BlockPos> tips = new ArrayList<>();
        for (BlockPos p : logs) {
            if (!parents.contains(p.asLong())) {
                tips.add(p);
            }
        }
        return tips.isEmpty() ? logs : tips;
    }

    // start からつながった原木(斜めもつながりとみなす。center から横 TREE_RADIUS・TREE_MAX_LOGS まで。minY より下は見ない)
    private static List<BlockPos> connectedLogs(Level level, BlockPos start, int minY, BlockPos center) {
        List<BlockPos> logs = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start.asLong());
        if (isLog(level, start)) {
            logs.add(start);
        }
        while (!queue.isEmpty() && logs.size() < TREE_MAX_LOGS) {
            BlockPos at = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos next = at.offset(dx, dy, dz);
                        if (next.getY() < minY || !seen.add(next.asLong())
                                || Math.abs(next.getX() - center.getX()) > TREE_RADIUS
                                || Math.abs(next.getZ() - center.getZ()) > TREE_RADIUS) {
                            continue;
                        }
                        if (isLog(level, next)) {
                            logs.add(next);
                            queue.add(next);
                        }
                    }
                }
            }
        }
        return logs;
    }

    // ---- 画面へ知らせる ----

    public static void sync(ServerPlayer player) {
        LumberData data = get(player.serverLevel());
        UUID id = player.getUUID();
        List<Forest> list = new ArrayList<>(data.getForests(id));
        PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new SyncPacket(list, data.getFirstStake(id),
                        list.stream().mapToInt(f -> FarmArea.countWorkers(player.serverLevel(), id,
                                PikminEntity.WORK_LUMBER, f.id())).toArray(),
                        list.stream().mapToInt(f -> data.getCollectors(f.id())).toArray()));
    }

    public static void syncTo(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            sync(serverPlayer);
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        syncTo(event.getEntity());
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        syncTo(event.getEntity());
    }

    public static class SyncPacket {
        private final List<Forest> forests;
        @Nullable
        private final BlockPos firstStake;
        private final int[] workers;
        private final int[] collectors;

        public SyncPacket(List<Forest> forests, @Nullable BlockPos firstStake, int[] workers, int[] collectors) {
            this.collectors = collectors;
            this.forests = forests;
            this.firstStake = firstStake;
            this.workers = workers;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(this.forests.size());
            for (Forest f : this.forests) {
                buf.writeLong(f.id());
                buf.writeInt(f.minX());
                buf.writeInt(f.minZ());
                buf.writeInt(f.maxX());
                buf.writeInt(f.maxZ());
                buf.writeInt(f.baseY());
                buf.writeBoolean(f.chest() != null);
                if (f.chest() != null) {
                    buf.writeBlockPos(f.chest());
                }
                buf.writeBoolean(f.replant());
                f.height().write(buf);
            }
            buf.writeBoolean(this.firstStake != null);
            if (this.firstStake != null) {
                buf.writeBlockPos(this.firstStake);
            }
            buf.writeVarIntArray(this.workers);
            buf.writeVarIntArray(this.collectors);
        }

        public static SyncPacket decode(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            List<Forest> list = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                long id = buf.readLong();
                int minX = buf.readInt();
                int minZ = buf.readInt();
                int maxX = buf.readInt();
                int maxZ = buf.readInt();
                int baseY = buf.readInt();
                BlockPos chest = buf.readBoolean() ? buf.readBlockPos() : null;
                list.add(new Forest(id, minX, minZ, maxX, maxZ, baseY, chest, buf.readBoolean(), List.of()).withHeight(AreaHeight.read(buf)));
            }
            BlockPos first = buf.readBoolean() ? buf.readBlockPos() : null;
            return new SyncPacket(list, first, buf.readVarIntArray(), buf.readVarIntArray());
        }

        public static void handle(SyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> LumberClientData.set(msg.forests, msg.firstStake, msg.workers, msg.collectors));
            ctx.get().setPacketHandled(true);
        }
    }

    // 画面 → サーバー: 木こりの設定タブのボタン(苗木を植えるの切りかえ・範囲を消す)
    public enum Action { REPLANT, REMOVE, COLLECTORS_UP, COLLECTORS_DOWN }

    public static class ActionPacket {
        private final Action action;
        private final int index;

        public ActionPacket(Action action, int index) {
            this.action = action;
            this.index = index;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeEnum(this.action);
            buf.writeVarInt(this.index);
        }

        public static ActionPacket decode(FriendlyByteBuf buf) {
            return new ActionPacket(buf.readEnum(Action.class), buf.readVarInt());
        }

        public static void handle(ActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                LumberData data = get(player.serverLevel());
                switch (msg.action) {
                    case REPLANT -> data.toggleReplant(player.getUUID(), msg.index);
                    case REMOVE -> data.removeForest(player.getUUID(), msg.index);
                    case COLLECTORS_UP -> data.changeCollectors(player.getUUID(), msg.index, 1);
                    case COLLECTORS_DOWN -> data.changeCollectors(player.getUUID(), msg.index, -1);
                }
                sync(player);
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
