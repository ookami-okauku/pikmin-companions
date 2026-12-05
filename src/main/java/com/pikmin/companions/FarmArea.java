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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

// 畑(ユーザーの指定: ピクミンに畑の管理をしてもらう)。畑の杭(FarmStakeItem)で範囲を決めると、
// そのそばで解散しているピクミンが、実った作物を収穫して植え直し、畑ごとのチェストへ運ぶ(FarmGoal)。
// ・畑はプレイヤーごとに MAX_FARMS 個まで。整地とちがって終わらない(ずっと見張る)。世界ごとの SavedData "pikmin_farms"
// ・高さは範囲ごと(AreaHeight): 初めは自動 = 拠点の高さと同じ(拠点がなければ杭の地面の1段下から上4段)。設定タブの「高さ」で変えられる
// ・運ぶ先は畑ごとのチェスト(なければ持ち主)
// ・植える作物は畑ごとに決められる(crop。null = 自動。インベントリの「畑の設定」タブ client/FarmScreen。ユーザーの指定)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class FarmArea extends SavedData {

    private static final String FILE_NAME = "pikmin_farms";

    // ★1人が持てる畑の数・畑の大きさの上限(横・奥行き)
    public static final int MAX_FARMS = 16;
    public static final int MAX_SIZE = 48;
    // ★見る高さ: 杭の地面の、この段数下から(耕地)、上この段数まで(作物・サトウキビ・スイカ)
    public static final int DEPTH_BELOW = 1;
    public static final int HEIGHT_ABOVE = 4;
    // 植える作物に選べるもの(アイテムのタグ farm_seeds の順)
    public static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> FARM_SEEDS =
            net.minecraft.tags.ItemTags.create(new net.minecraft.resources.ResourceLocation(PikminCompanionsMod.MODID, "farm_seeds"));

    // 畑(番号・角・杭の地面の高さ・運ぶ先のチェスト・植える作物(null = 自動))
    public record Farm(long id, int minX, int minZ, int maxX, int maxZ, int baseY, @Nullable BlockPos chest,
                       @Nullable net.minecraft.resources.ResourceLocation crop, AreaHeight height) {
        // 前からの作り方(高さは自動。あとで拠点に合わせる)
        public Farm(long id, int minX, int minZ, int maxX, int maxZ, int baseY, @Nullable BlockPos chest, @Nullable net.minecraft.resources.ResourceLocation crop) {
            this(id, minX, minZ, maxX, maxZ, baseY, chest, crop, AreaHeight.DEFAULT);
        }

        public Farm withHeight(AreaHeight newHeight) {
            return new Farm(id, minX, minZ, maxX, maxZ, baseY, chest, crop, newHeight);
        }

        // 高さは範囲ごと(AreaHeight。初めは自動 = 拠点の高さと同じ。ユーザーの指定)
        public int yMin() {
            return height.yMin(baseY);
        }

        public int yMax() {
            return height.yMax(baseY);
        }

        public boolean contains(BlockPos pos) {
            return pos.getX() >= minX && pos.getX() <= maxX && pos.getZ() >= minZ && pos.getZ() <= maxZ
                    && pos.getY() >= yMin() && pos.getY() <= yMax();
        }

        // 畑のまわり(横に margin、上下にも少し)にいるか
        public boolean isNear(double x, double y, double z, double margin) {
            return x >= minX - margin && x <= maxX + 1 + margin && z >= minZ - margin && z <= maxZ + 1 + margin
                    && y >= yMin() - margin && y <= yMax() + 1 + margin;
        }

        // 畑の箱から、その点までの横の距離(中なら0)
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

        public Farm withChest(@Nullable BlockPos newChest) {
            return new Farm(id, minX, minZ, maxX, maxZ, baseY, newChest, crop, height);
        }

        public Farm withCrop(@Nullable net.minecraft.resources.ResourceLocation newCrop) {
            return new Farm(id, minX, minZ, maxX, maxZ, baseY, chest, newCrop, height);
        }

        // 植える作物のアイテム(自動なら null)
        @Nullable
        public net.minecraft.world.item.Item cropItem() {
            return crop == null ? null : net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(crop);
        }
    }

    private final Map<UUID, List<Farm>> farms = new HashMap<>();
    // 1本目の杭(保存しない)
    private final Map<UUID, BlockPos> firstStakes = new HashMap<>();

    public static FarmArea get(ServerLevel level) {
        FarmArea data = level.getDataStorage().computeIfAbsent(FarmArea::load, FarmArea::new, FILE_NAME);
        if (!data.autoChecked) {
            data.autoChecked = true;   // 読みこんだら1回、自動の高さを拠点に合わせる(前のセーブ・拠点の高さが変わっていたとき)
            HomeBase homes = HomeBase.get(level);
            for (UUID owner : new ArrayList<>(data.farms.keySet())) {
                data.refreshAuto(owner, homes.getBase(owner));
            }
        }
        return data;
    }

    // 読みこんだあと、自動の高さを合わせたか(保存しない)
    private boolean autoChecked = false;

    // 自動の高さを、拠点に合わせ直す(AreaHeight.refreshOwner)
    public void refreshAuto(UUID owner, @Nullable HomeBase.Base base) {
        List<Farm> list = this.farms.get(owner);
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            Farm a = list.get(i);
            AreaHeight h = a.height().resolved(base, a.baseY());
            if (!h.equals(a.height())) {
                list.set(i, a.withHeight(h));
                this.setDirty();
            }
        }
    }

    // 番号(0から)の範囲の高さを変える(設定タブの「高さ」。AreaHeight.SetPacket)
    public void changeHeight(UUID owner, int index, java.util.function.BiFunction<AreaHeight, Integer, AreaHeight> change) {
        List<Farm> list = this.farms.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        Farm a = list.get(index);
        list.set(index, a.withHeight(change.apply(a.height(), a.baseY())));
        this.setDirty();
    }

    private static FarmArea load(CompoundTag tag) {
        FarmArea data = new FarmArea();
        ListTag list = tag.getList("Farms", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag one = list.getCompound(i);
            BlockPos chest = one.contains("Chest") ? BlockPos.of(one.getLong("Chest")) : null;
            net.minecraft.resources.ResourceLocation crop = one.contains("Crop")
                    ? net.minecraft.resources.ResourceLocation.tryParse(one.getString("Crop")) : null;
            data.farms.computeIfAbsent(one.getUUID("Owner"), k -> new ArrayList<>())
                    .add(new Farm(one.getLong("Id"), one.getInt("MinX"), one.getInt("MinZ"), one.getInt("MaxX"),
                            one.getInt("MaxZ"), one.getInt("BaseY"), chest, crop).withHeight(AreaHeight.load(one)));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, List<Farm>> e : this.farms.entrySet()) {
            for (Farm f : e.getValue()) {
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
                if (f.crop() != null) {
                    one.putString("Crop", f.crop().toString());
                }
                list.add(one);
            }
        }
        tag.put("Farms", list);
        return tag;
    }

    // ---- 畑 ----

    public List<Farm> getFarms(UUID owner) {
        List<Farm> list = this.farms.get(owner);
        return list == null ? List.of() : Collections.unmodifiableList(list);
    }

    // 畑を足す。いっぱいなら false
    public boolean addFarm(UUID owner, Farm farm) {
        List<Farm> list = this.farms.computeIfAbsent(owner, k -> new ArrayList<>());
        if (list.size() >= MAX_FARMS) {
            return false;
        }
        this.firstStakes.remove(owner);
        list.add(farm);
        this.setDirty();
        return true;
    }

    // その場所をふくむ畑を消す。消したら、その畑の番号(1から)。なければ 0
    public int removeFarmAt(UUID owner, BlockPos pos) {
        List<Farm> list = this.farms.get(owner);
        if (list == null) {
            return 0;
        }
        for (int i = 0; i < list.size(); i++) {
            Farm f = list.get(i);
            if (pos.getX() >= f.minX() && pos.getX() <= f.maxX() && pos.getZ() >= f.minZ() && pos.getZ() <= f.maxZ()
                    && pos.getY() >= f.yMin() - 1 && pos.getY() <= f.yMax()) {
                list.remove(i);
                this.setDirty();
                return i + 1;
            }
        }
        return 0;
    }

    // 番号(0から)で畑を消す(設定タブ用)
    public boolean removeFarm(UUID owner, int index) {
        List<Farm> list = this.farms.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return false;
        }
        list.remove(index);
        this.setDirty();
        return true;
    }

    // 植える作物を次へ(自動 → タグ farm_seeds の順 → 自動)
    public void cycleCrop(UUID owner, int index) {
        List<Farm> list = this.farms.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        List<net.minecraft.world.item.Item> choices = new ArrayList<>();
        for (net.minecraft.core.Holder<net.minecraft.world.item.Item> h
                : net.minecraft.core.registries.BuiltInRegistries.ITEM.getTagOrEmpty(FARM_SEEDS)) {
            choices.add(h.value());
        }
        Farm f = list.get(index);
        net.minecraft.world.item.Item now = f.cropItem();
        int next = (now == null ? -1 : choices.indexOf(now)) + 1;
        list.set(index, f.withCrop(next >= choices.size() ? null
                : net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(choices.get(next))));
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

    // ---- ピクミンが耕地を踏み荒らさない(畑の仕事のじゃまにならないように) ----

    @SubscribeEvent
    public static void onTrample(BlockEvent.FarmlandTrampleEvent event) {
        if (event.getEntity() instanceof PikminEntity) {
            event.setCanceled(true);
        }
    }

    // ---- 画面へ知らせる(畑の枠を描く client/FarmAreaRenderer) ----

    // 係のピクミンの数(読みこまれている、その人の、その場所の係)
    static int countWorkers(ServerLevel level, UUID owner, byte kind, long site) {
        return level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(PikminEntity.class),
                p -> p.isAlive() && owner.equals(p.getOwnerUUID()) && p.getWorkKind() == kind && p.getWorkSite() == site).size();
    }

    public static void sync(ServerPlayer player) {
        FarmArea data = get(player.serverLevel());
        UUID id = player.getUUID();
        PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new SyncPacket(new ArrayList<>(data.getFarms(id)), data.getFirstStake(id),
                        data.getFarms(id).stream().mapToInt(x -> countWorkers(player.serverLevel(), id, PikminEntity.WORK_FARM, x.id())).toArray()));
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
        private final List<Farm> farms;
        @Nullable
        private final BlockPos firstStake;
        // 係のピクミンの数(畑・牧場と同じ順)
        private final int[] workers;

        public SyncPacket(List<Farm> farms, @Nullable BlockPos firstStake, int[] workers) {
            this.workers = workers;
            this.farms = farms;
            this.firstStake = firstStake;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(this.farms.size());
            for (Farm f : this.farms) {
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
                buf.writeUtf(f.crop() == null ? "" : f.crop().toString());
                f.height().write(buf);
            }
            buf.writeBoolean(this.firstStake != null);
            if (this.firstStake != null) {
                buf.writeBlockPos(this.firstStake);
            }
            buf.writeVarIntArray(this.workers);
        }

        public static SyncPacket decode(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            List<Farm> farms = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                long id = buf.readLong();
                int minX = buf.readInt();
                int minZ = buf.readInt();
                int maxX = buf.readInt();
                int maxZ = buf.readInt();
                int baseY = buf.readInt();
                BlockPos chest = buf.readBoolean() ? buf.readBlockPos() : null;
                String crop = buf.readUtf();
                farms.add(new Farm(id, minX, minZ, maxX, maxZ, baseY, chest,
                        crop.isEmpty() ? null : net.minecraft.resources.ResourceLocation.tryParse(crop)).withHeight(AreaHeight.read(buf)));
            }
            BlockPos first = buf.readBoolean() ? buf.readBlockPos() : null;
            return new SyncPacket(farms, first, buf.readVarIntArray());
        }

        public static void handle(SyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> FarmClientData.set(msg.farms, msg.firstStake, msg.workers));
            ctx.get().setPacketHandled(true);
        }
    }

    // 画面 → サーバー: 畑の設定タブのボタン(作物を変える・畑を消す)
    public enum Action { CROP, REMOVE }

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
                FarmArea data = get(player.serverLevel());
                switch (msg.action) {
                    case CROP -> data.cycleCrop(player.getUUID(), msg.index);
                    case REMOVE -> data.removeFarm(player.getUUID(), msg.index);
                }
                sync(player);
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
