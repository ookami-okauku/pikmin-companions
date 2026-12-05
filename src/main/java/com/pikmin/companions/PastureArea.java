package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

// 牧場(ユーザーの指定: ピクミンに動物の世話をしてもらう。畑とは別に作る)。牧場の杭(PastureStakeItem)で範囲を決めると、
// そのそばで解散しているピクミンが、牧場のチェストのエサを動物にあげて増やす(PastureGoal)。
// ・牧場はプレイヤーごとに MAX_PASTURES 個まで。世界ごとの SavedData "pikmin_pastures"
// ・高さは範囲ごと(AreaHeight): 初めは自動 = 拠点の高さと同じ(拠点がなければ杭の地面の1段下から上4段)。設定タブの「高さ」で変えられる
// ・動物の種類(Kind)ごとに、牧場ごとの上限(limits。インベントリの「家畜の設定」タブ client/LivestockScreen で変える)。
//   上限より少ないときだけエサをあげる。0 ならその種類は増やさない
// ・羊の毛を刈る。牧場の中に落ちているもの(卵・毛・肉)は、ピクミンが拾ってチェストへ(ItemCarrier.areaChest)
// ・増えすぎた分を肉にする(cull。牧場ごとのオン・オフ、初めはオフ。ユーザーの指定)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class PastureArea extends SavedData {

    private static final String FILE_NAME = "pikmin_pastures";

    // ★1人が持てる牧場の数・牧場の大きさの上限(横・奥行き)
    public static final int MAX_PASTURES = 16;
    public static final int MAX_SIZE = 48;
    // ★見る高さ: 杭の地面の、この段数下から、上この段数まで
    public static final int DEPTH_BELOW = 1;
    public static final int HEIGHT_ABOVE = 4;
    // ★種類ごとの上限(初めの数と、変えられるはば)
    public static final int DEFAULT_LIMIT = 8;
    public static final int MAX_LIMIT = 32;

    // 世話する動物の種類(ユーザーの指定: 牛・豚・羊・ニワトリ)
    public enum Kind {
        COW("cow"), PIG("pig"), SHEEP("sheep"), CHICKEN("chicken");

        public final String key;

        Kind(String key) {
            this.key = key;
        }

        public EntityType<?> type() {
            return switch (this) {
                case COW -> EntityType.COW;
                case PIG -> EntityType.PIG;
                case SHEEP -> EntityType.SHEEP;
                case CHICKEN -> EntityType.CHICKEN;
            };
        }

        // その動物の種類(世話しない動物なら null。ムーシュルームは牛ではない)
        @Nullable
        public static Kind of(Animal animal) {
            for (Kind k : values()) {
                if (animal.getType() == k.type()) {
                    return k;
                }
            }
            return null;
        }
    }

    // 牧場(番号・角・杭の地面の高さ・チェスト・種類ごとの上限)
    public record Pasture(long id, int minX, int minZ, int maxX, int maxZ, int baseY, @Nullable BlockPos chest, int[] limits,
                          boolean cull, AreaHeight height) {
        // 前からの作り方(高さは自動。あとで拠点に合わせる)
        public Pasture(long id, int minX, int minZ, int maxX, int maxZ, int baseY, @Nullable BlockPos chest, int[] limits, boolean cull) {
            this(id, minX, minZ, maxX, maxZ, baseY, chest, limits, cull, AreaHeight.DEFAULT);
        }

        public Pasture withHeight(AreaHeight newHeight) {
            return new Pasture(id, minX, minZ, maxX, maxZ, baseY, chest, limits, cull, newHeight);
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

        public int limit(Kind kind) {
            return kind.ordinal() < limits.length ? limits[kind.ordinal()] : DEFAULT_LIMIT;
        }

        public Pasture withChest(@Nullable BlockPos newChest) {
            return new Pasture(id, minX, minZ, maxX, maxZ, baseY, newChest, limits.clone(), cull, height);
        }

        public Pasture withLimit(Kind kind, int value) {
            int[] copy = limits.clone();
            copy[kind.ordinal()] = Math.max(0, Math.min(MAX_LIMIT, value));
            return new Pasture(id, minX, minZ, maxX, maxZ, baseY, chest, copy, cull, height);
        }

        public Pasture withCull(boolean newCull) {
            return new Pasture(id, minX, minZ, maxX, maxZ, baseY, chest, limits.clone(), newCull, height);
        }

        public static int[] defaultLimits() {
            int[] l = new int[Kind.values().length];
            java.util.Arrays.fill(l, DEFAULT_LIMIT);
            return l;
        }
    }

    private final Map<UUID, List<Pasture>> pastures = new HashMap<>();
    private final Map<UUID, BlockPos> firstStakes = new HashMap<>();

    public static PastureArea get(ServerLevel level) {
        PastureArea data = level.getDataStorage().computeIfAbsent(PastureArea::load, PastureArea::new, FILE_NAME);
        if (!data.autoChecked) {
            data.autoChecked = true;   // 読みこんだら1回、自動の高さを拠点に合わせる(前のセーブ・拠点の高さが変わっていたとき)
            HomeBase homes = HomeBase.get(level);
            for (UUID owner : new ArrayList<>(data.pastures.keySet())) {
                data.refreshAuto(owner, homes.getBase(owner));
            }
        }
        return data;
    }

    // 読みこんだあと、自動の高さを合わせたか(保存しない)
    private boolean autoChecked = false;

    // 自動の高さを、拠点に合わせ直す(AreaHeight.refreshOwner)
    public void refreshAuto(UUID owner, @Nullable HomeBase.Base base) {
        List<Pasture> list = this.pastures.get(owner);
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            Pasture a = list.get(i);
            AreaHeight h = a.height().resolved(base, a.baseY());
            if (!h.equals(a.height())) {
                list.set(i, a.withHeight(h));
                this.setDirty();
            }
        }
    }

    // 番号(0から)の範囲の高さを変える(設定タブの「高さ」。AreaHeight.SetPacket)
    public void changeHeight(UUID owner, int index, java.util.function.BiFunction<AreaHeight, Integer, AreaHeight> change) {
        List<Pasture> list = this.pastures.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        Pasture a = list.get(index);
        list.set(index, a.withHeight(change.apply(a.height(), a.baseY())));
        this.setDirty();
    }

    private static PastureArea load(CompoundTag tag) {
        PastureArea data = new PastureArea();
        ListTag list = tag.getList("Pastures", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag one = list.getCompound(i);
            BlockPos chest = one.contains("Chest") ? BlockPos.of(one.getLong("Chest")) : null;
            int[] limits = Pasture.defaultLimits();
            int[] saved = one.getIntArray("Limits");
            System.arraycopy(saved, 0, limits, 0, Math.min(saved.length, limits.length));
            data.pastures.computeIfAbsent(one.getUUID("Owner"), k -> new ArrayList<>())
                    .add(new Pasture(one.getLong("Id"), one.getInt("MinX"), one.getInt("MinZ"), one.getInt("MaxX"),
                            one.getInt("MaxZ"), one.getInt("BaseY"), chest, limits, one.getBoolean("Cull"))
                            .withHeight(AreaHeight.load(one)));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, List<Pasture>> e : this.pastures.entrySet()) {
            for (Pasture p : e.getValue()) {
                CompoundTag one = new CompoundTag();
                one.putUUID("Owner", e.getKey());
                one.putLong("Id", p.id());
                one.putInt("MinX", p.minX());
                one.putInt("MinZ", p.minZ());
                one.putInt("MaxX", p.maxX());
                one.putInt("MaxZ", p.maxZ());
                one.putInt("BaseY", p.baseY());
                p.height().save(one);
                if (p.chest() != null) {
                    one.putLong("Chest", p.chest().asLong());
                }
                one.putIntArray("Limits", p.limits());
                one.putBoolean("Cull", p.cull());
                list.add(one);
            }
        }
        tag.put("Pastures", list);
        return tag;
    }

    // ---- 牧場 ----

    public List<Pasture> getPastures(UUID owner) {
        List<Pasture> list = this.pastures.get(owner);
        return list == null ? List.of() : Collections.unmodifiableList(list);
    }

    public boolean addPasture(UUID owner, Pasture pasture) {
        List<Pasture> list = this.pastures.computeIfAbsent(owner, k -> new ArrayList<>());
        if (list.size() >= MAX_PASTURES) {
            return false;
        }
        this.firstStakes.remove(owner);
        list.add(pasture);
        this.setDirty();
        return true;
    }

    // その場所をふくむ牧場を消す。消したら番号(1から)、なければ 0
    public int removePastureAt(UUID owner, BlockPos pos) {
        List<Pasture> list = this.pastures.get(owner);
        if (list == null) {
            return 0;
        }
        for (int i = 0; i < list.size(); i++) {
            Pasture p = list.get(i);
            if (pos.getX() >= p.minX() && pos.getX() <= p.maxX() && pos.getZ() >= p.minZ() && pos.getZ() <= p.maxZ()
                    && pos.getY() >= p.yMin() - 1 && pos.getY() <= p.yMax()) {
                list.remove(i);
                this.setDirty();
                return i + 1;
            }
        }
        return 0;
    }

    public boolean removePasture(UUID owner, int index) {
        List<Pasture> list = this.pastures.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return false;
        }
        list.remove(index);
        this.setDirty();
        return true;
    }

    public void changeLimit(UUID owner, int index, Kind kind, int delta) {
        List<Pasture> list = this.pastures.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        Pasture p = list.get(index);
        list.set(index, p.withLimit(kind, p.limit(kind) + delta));
        this.setDirty();
    }

    public void toggleCull(UUID owner, int index) {
        List<Pasture> list = this.pastures.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        Pasture p = list.get(index);
        list.set(index, p.withCull(!p.cull()));
        this.setDirty();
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

    // ---- 画面へ知らせる ----

    // 係のピクミンの数(読みこまれている、その人の、その場所の係)
    static int countWorkers(ServerLevel level, UUID owner, byte kind, long site) {
        return level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(PikminEntity.class),
                p -> p.isAlive() && owner.equals(p.getOwnerUUID()) && p.getWorkKind() == kind && p.getWorkSite() == site).size();
    }

    public static void sync(ServerPlayer player) {
        PastureArea data = get(player.serverLevel());
        UUID id = player.getUUID();
        PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new SyncPacket(new ArrayList<>(data.getPastures(id)), data.getFirstStake(id),
                        data.getPastures(id).stream().mapToInt(x -> countWorkers(player.serverLevel(), id, PikminEntity.WORK_PASTURE, x.id())).toArray()));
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
        private final List<Pasture> pastures;
        @Nullable
        private final BlockPos firstStake;
        // 係のピクミンの数(畑・牧場と同じ順)
        private final int[] workers;

        public SyncPacket(List<Pasture> pastures, @Nullable BlockPos firstStake, int[] workers) {
            this.workers = workers;
            this.pastures = pastures;
            this.firstStake = firstStake;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(this.pastures.size());
            for (Pasture p : this.pastures) {
                buf.writeLong(p.id());
                buf.writeInt(p.minX());
                buf.writeInt(p.minZ());
                buf.writeInt(p.maxX());
                buf.writeInt(p.maxZ());
                buf.writeInt(p.baseY());
                buf.writeBoolean(p.chest() != null);
                if (p.chest() != null) {
                    buf.writeBlockPos(p.chest());
                }
                buf.writeVarIntArray(p.limits());
                buf.writeBoolean(p.cull());
                p.height().write(buf);
            }
            buf.writeBoolean(this.firstStake != null);
            if (this.firstStake != null) {
                buf.writeBlockPos(this.firstStake);
            }
            buf.writeVarIntArray(this.workers);
        }

        public static SyncPacket decode(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            List<Pasture> list = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                long id = buf.readLong();
                int minX = buf.readInt();
                int minZ = buf.readInt();
                int maxX = buf.readInt();
                int maxZ = buf.readInt();
                int baseY = buf.readInt();
                BlockPos chest = buf.readBoolean() ? buf.readBlockPos() : null;
                int[] limits = Pasture.defaultLimits();
                int[] got = buf.readVarIntArray();
                System.arraycopy(got, 0, limits, 0, Math.min(got.length, limits.length));
                list.add(new Pasture(id, minX, minZ, maxX, maxZ, baseY, chest, limits, buf.readBoolean()).withHeight(AreaHeight.read(buf)));
            }
            BlockPos first = buf.readBoolean() ? buf.readBlockPos() : null;
            return new SyncPacket(list, first, buf.readVarIntArray());
        }

        public static void handle(SyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> PastureClientData.set(msg.pastures, msg.firstStake, msg.workers));
            ctx.get().setPacketHandled(true);
        }
    }

    // 画面 → サーバー: 家畜の設定タブのボタン(上限を変える・牧場を消す)
    public enum Action { LIMIT_UP, LIMIT_DOWN, REMOVE, CULL }

    public static class ActionPacket {
        private final Action action;
        private final int index;
        private final int kind;

        public ActionPacket(Action action, int index, int kind) {
            this.action = action;
            this.index = index;
            this.kind = kind;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeEnum(this.action);
            buf.writeVarInt(this.index);
            buf.writeVarInt(this.kind);
        }

        public static ActionPacket decode(FriendlyByteBuf buf) {
            return new ActionPacket(buf.readEnum(Action.class), buf.readVarInt(), buf.readVarInt());
        }

        public static void handle(ActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null || msg.kind < 0 || msg.kind >= Kind.values().length) {
                    return;
                }
                PastureArea data = get(player.serverLevel());
                Kind kind = Kind.values()[msg.kind];
                switch (msg.action) {
                    case LIMIT_UP -> data.changeLimit(player.getUUID(), msg.index, kind, 1);
                    case LIMIT_DOWN -> data.changeLimit(player.getUUID(), msg.index, kind, -1);
                    case REMOVE -> data.removePasture(player.getUUID(), msg.index);
                    case CULL -> data.toggleCull(player.getUUID(), msg.index);
                }
                sync(player);
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
