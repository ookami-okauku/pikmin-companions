package com.pikmin.companions;

import java.util.HashMap;
import java.util.Map;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

// ピクミンの拠点(ユーザーの指定: 拠点の範囲を決めて、ピクミンを住人にすると、連れ歩き・解散から外れて自由に暮らす)。
// ・拠点はプレイヤーごとに1つ(ユーザーの指定)。大きさは MAX_SIZE まで。範囲(畑など)が中かは横の四角だけで見る。生き物の位置は高さ(下・上、設定で変えられる)も見る。世界ごとの SavedData "pikmin_bases"
// ・畑・牧場・木こり・倉庫の範囲は、拠点の中(範囲全体が入っていること)にしか作れない。拠点の外の範囲は止まる(ユーザーの指定。isActive)
//   整地は拠点の外でもよい
// ・住人(PikminEntity.isResident)は笛で呼べない・持ち主が抜けてもオニヨンに戻らない。係は必ず住人(係をやめても住人のまま)
// ・係でない住人は拠点の中を自由に歩き、拠点(+GUARD_MARGIN)に入ってきた敵を攻撃する。係は敵が近づくと逃げまどう(PikminEntity)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class HomeBase extends SavedData {

    private static final String FILE_NAME = "pikmin_bases";

    // ★拠点の大きさの上限(横・奥行き)
    public static final int MAX_SIZE = 128;
    // ★住人が敵を攻撃しに行くのは、拠点の四角からこの距離(ブロック)以内に入ってきた敵だけ(遠くまで追いかけない)
    public static final double GUARD_MARGIN = 6.0D;
    // ★拠点の高さの範囲(拠点の地面から、下・上のブロック数。敵を見る範囲・拠点の中にいるかに使う)。
    //   拠点ごとに「拠点の設定」タブで変えられる(ユーザーの指定): 初め BELOW・ABOVE、HEIGHT_STEP ずつ、下は MIN_BELOW〜MAX_BELOW、上は MIN_ABOVE〜MAX_ABOVE
    public static final int BELOW = 16;
    public static final int ABOVE = 32;
    public static final int HEIGHT_STEP = 4;
    public static final int MIN_BELOW = 4;
    public static final int MAX_BELOW = 64;
    public static final int MIN_ABOVE = 4;
    public static final int MAX_ABOVE = 128;

    // 拠点(角・杭の地面の高さ・下と上の高さ)
    public record Base(int minX, int minZ, int maxX, int maxZ, int baseY, int below, int above) {
        public Base(int minX, int minZ, int maxX, int maxZ, int baseY) {
            this(minX, minZ, maxX, maxZ, baseY, BELOW, ABOVE);
        }

        // 高さだけ変えたもの
        public Base withHeights(int newBelow, int newAbove) {
            return new Base(minX, minZ, maxX, maxZ, baseY,
                    Math.max(MIN_BELOW, Math.min(MAX_BELOW, newBelow)), Math.max(MIN_ABOVE, Math.min(MAX_ABOVE, newAbove)));
        }

        // いちばん下・いちばん上の高さ(この高さもふくむ)
        public int yMin() {
            return baseY - below;
        }

        public int yMax() {
            return baseY + above;
        }

        public int sizeX() {
            return maxX - minX + 1;
        }

        public int sizeZ() {
            return maxZ - minZ + 1;
        }

        // 範囲(横の四角)が全部、拠点の中に入っているか
        public boolean containsArea(int aMinX, int aMinZ, int aMaxX, int aMaxZ) {
            return aMinX >= minX && aMaxX <= maxX && aMinZ >= minZ && aMaxZ <= maxZ;
        }

        // その点が拠点の中か(横は margin だけ広げる、高さは 下 below〜上 above)
        public boolean isInside(double x, double y, double z, double margin) {
            return x >= minX - margin && x < maxX + 1 + margin && z >= minZ - margin && z < maxZ + 1 + margin
                    && y >= yMin() && y <= yMax();
        }

        public AABB box(double margin) {
            return new AABB(minX - margin, yMin(), minZ - margin, maxX + 1 + margin, yMax(), maxZ + 1 + margin);
        }

        public BlockPos center() {
            return new BlockPos((minX + maxX) / 2, baseY + 1, (minZ + maxZ) / 2);
        }
    }

    private final Map<UUID, Base> bases = new HashMap<>();
    // 1本目の杭(保存しない)
    private final Map<UUID, BlockPos> firstStakes = new HashMap<>();
    // 拠点の範囲を作り直している人(拠点の杭で拠点の中を右クリックしたあと。保存しない)
    private final java.util.Set<UUID> resetting = new java.util.HashSet<>();

    public boolean isResetting(UUID owner) {
        return this.resetting.contains(owner);
    }

    public void startReset(UUID owner) {
        this.resetting.add(owner);
        this.firstStakes.remove(owner);
    }

    public static HomeBase get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(HomeBase::load, HomeBase::new, FILE_NAME);
    }

    private static HomeBase load(CompoundTag tag) {
        HomeBase data = new HomeBase();
        ListTag list = tag.getList("Bases", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag one = list.getCompound(i);
            Base b = new Base(one.getInt("MinX"), one.getInt("MinZ"), one.getInt("MaxX"), one.getInt("MaxZ"), one.getInt("BaseY"));
            if (one.contains("Below")) {   // 前のセーブ(高さなし)は 初めの BELOW・ABOVE
                b = b.withHeights(one.getInt("Below"), one.getInt("Above"));
            }
            data.bases.put(one.getUUID("Owner"), b);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Base> e : this.bases.entrySet()) {
            Base b = e.getValue();
            CompoundTag one = new CompoundTag();
            one.putUUID("Owner", e.getKey());
            one.putInt("MinX", b.minX());
            one.putInt("MinZ", b.minZ());
            one.putInt("MaxX", b.maxX());
            one.putInt("MaxZ", b.maxZ());
            one.putInt("BaseY", b.baseY());
            one.putInt("Below", b.below());
            one.putInt("Above", b.above());
            list.add(one);
        }
        tag.put("Bases", list);
        return tag;
    }

    @Nullable
    public Base getBase(UUID owner) {
        return this.bases.get(owner);
    }

    public void setBase(UUID owner, Base base) {
        Base old = this.bases.get(owner);
        if (old != null) {
            base = base.withHeights(old.below(), old.above());   // 範囲を作り直しても、高さはそのまま
        }
        this.bases.put(owner, base);
        this.firstStakes.remove(owner);
        this.resetting.remove(owner);
        this.setDirty();
    }

    public boolean removeBase(UUID owner) {
        boolean had = this.bases.remove(owner) != null;
        if (had) {
            this.setDirty();
        }
        return had;
    }

    @Nullable
    public BlockPos getFirstStake(UUID owner) {
        return this.firstStakes.get(owner);
    }

    public void setFirstStake(UUID owner, BlockPos pos) {
        this.firstStakes.put(owner, pos.immutable());
    }

    public boolean cancelFirstStake(UUID owner) {
        boolean wasResetting = this.resetting.remove(owner);
        return this.firstStakes.remove(owner) != null || wasResetting;
    }

    // その点が、だれかの拠点の中か(高さもふくむ)
    public boolean isInAnyBase(double x, double y, double z) {
        for (Base b : this.bases.values()) {
            if (b.isInside(x, y, z, 0.0D)) {
                return true;
            }
        }
        return false;
    }

    // 拠点の中では、敵(原生生物もマイクラの敵も = MobCategory.MONSTER)が自然に出ない(ユーザーの指定 B。明るくしても出ていた)。
    // ふつうの出現・襲撃隊(パトロール)だけ止める。スポーンエッグ・スポナー・コマンドで出すものは今までどおり
    @SubscribeEvent
    public static void onSpawnPlacementCheck(net.minecraftforge.event.entity.living.MobSpawnEvent.SpawnPlacementCheck event) {
        net.minecraft.world.entity.MobSpawnType type = event.getSpawnType();
        // (チャンクを作るときの出現は、別のスレッドで動くので見ない。マイクラの敵はチャンクを作るときには出ない)
        if (type != net.minecraft.world.entity.MobSpawnType.NATURAL && type != net.minecraft.world.entity.MobSpawnType.PATROL) {
            return;
        }
        if (event.getEntityType().getCategory() != net.minecraft.world.entity.MobCategory.MONSTER) {
            return;
        }
        ServerLevel level = event.getLevel().getLevel();
        BlockPos pos = event.getPos();
        if (get(level).isInAnyBase(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D)) {
            event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY);
        }
    }

    // その範囲(畑・牧場・木こり・倉庫)が、持ち主の拠点の中にあって動くか(拠点がなければ、どの範囲も止まる。ユーザーの指定)
    public static boolean isActive(ServerLevel level, @Nullable UUID owner, int minX, int minZ, int maxX, int maxZ) {
        if (owner == null) {
            return false;
        }
        Base base = get(level).getBase(owner);
        return base != null && base.containsArea(minX, minZ, maxX, maxZ);
    }

    // ---- 画面へ知らせる ----

    // 住人(係でない)・係の数(読みこまれている、その人のもの)
    private static int[] countResidents(ServerLevel level, UUID owner) {
        int residents = 0;
        int workers = 0;
        for (PikminEntity p : level.getEntities(EntityTypeTest.forClass(PikminEntity.class),
                p -> p.isAlive() && owner.equals(p.getOwnerUUID()) && p.isHomeBound())) {
            if (p.isWorker()) {
                workers++;
            } else {
                residents++;
            }
        }
        return new int[]{residents, workers};
    }

    public static void sync(ServerPlayer player) {
        HomeBase data = get(player.serverLevel());
        UUID id = player.getUUID();
        int[] counts = countResidents(player.serverLevel(), id);
        PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new SyncPacket(data.getBase(id), data.getFirstStake(id), counts[0], counts[1]));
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
        @Nullable
        private final Base base;
        @Nullable
        private final BlockPos firstStake;
        private final int residents;
        private final int workers;

        public SyncPacket(@Nullable Base base, @Nullable BlockPos firstStake, int residents, int workers) {
            this.base = base;
            this.firstStake = firstStake;
            this.residents = residents;
            this.workers = workers;
        }

        public static void encode(SyncPacket msg, FriendlyByteBuf buf) {
            buf.writeBoolean(msg.base != null);
            if (msg.base != null) {
                buf.writeInt(msg.base.minX());
                buf.writeInt(msg.base.minZ());
                buf.writeInt(msg.base.maxX());
                buf.writeInt(msg.base.maxZ());
                buf.writeInt(msg.base.baseY());
                buf.writeVarInt(msg.base.below());
                buf.writeVarInt(msg.base.above());
            }
            buf.writeBoolean(msg.firstStake != null);
            if (msg.firstStake != null) {
                buf.writeBlockPos(msg.firstStake);
            }
            buf.writeVarInt(msg.residents);
            buf.writeVarInt(msg.workers);
        }

        public static SyncPacket decode(FriendlyByteBuf buf) {
            Base base = buf.readBoolean() ? new Base(buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readVarInt(), buf.readVarInt()) : null;
            BlockPos first = buf.readBoolean() ? buf.readBlockPos() : null;
            return new SyncPacket(base, first, buf.readVarInt(), buf.readVarInt());
        }

        public static void handle(SyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> HomeClientData.set(msg.base, msg.firstStake, msg.residents, msg.workers));
            ctx.get().setPacketHandled(true);
        }
    }

    // 画面 → サーバー: 拠点の設定タブのボタン(住人 +1 / +10 / 全員解除・拠点を消す)
    public enum Action { ADD_ONE, ADD_MANY, RELEASE_ALL, REMOVE, REFRESH, RELEASE_ONE, RELEASE_MANY,
        BELOW_DOWN, BELOW_UP, ABOVE_DOWN, ABOVE_UP }

    // 拠点の高さを変える(下・上を HEIGHT_STEP ずつ)
    private static void changeHeight(ServerPlayer player, int belowDelta, int aboveDelta) {
        HomeBase data = get(player.serverLevel());
        Base base = data.getBase(player.getUUID());
        if (base == null) {
            return;
        }
        data.bases.put(player.getUUID(), base.withHeights(base.below() + belowDelta, base.above() + aboveDelta));
        data.setDirty();
        AreaHeight.refreshOwner(player.serverLevel(), player.getUUID());   // 自動の高さの畑・牧場・木こりも合わせる
    }

    public static class ActionPacket {
        private final Action action;

        public ActionPacket(Action action) {
            this.action = action;
        }

        public static void encode(ActionPacket msg, FriendlyByteBuf buf) {
            buf.writeEnum(msg.action);
        }

        public static ActionPacket decode(FriendlyByteBuf buf) {
            return new ActionPacket(buf.readEnum(Action.class));
        }

        public static void handle(ActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                switch (msg.action) {
                    case ADD_ONE -> ResidentAssign.bulkAdd(player, 1);
                    case ADD_MANY -> ResidentAssign.bulkAdd(player, WorkerAssign.ADD_MANY_COUNT);
                    case RELEASE_ALL -> ResidentAssign.releaseAll(player);
                    case RELEASE_ONE -> ResidentAssign.releaseSome(player, 1);
                    case RELEASE_MANY -> ResidentAssign.releaseSome(player, WorkerAssign.ADD_MANY_COUNT);
                    case REMOVE -> ResidentAssign.removeBase(player);
                    case BELOW_DOWN -> changeHeight(player, -HEIGHT_STEP, 0);
                    case BELOW_UP -> changeHeight(player, HEIGHT_STEP, 0);
                    case ABOVE_DOWN -> changeHeight(player, 0, -HEIGHT_STEP);
                    case ABOVE_UP -> changeHeight(player, 0, HEIGHT_STEP);
                    case REFRESH -> { }   // 画面を開いたとき: 住人・係の数を数え直して送る
                }
                sync(player);
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
