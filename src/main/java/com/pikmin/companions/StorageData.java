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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

// 倉庫(ユーザーの指定: 保管庫の杭で範囲を選ぶと、その範囲のチェストに自動で持っていく。C案)。
// 1つ目(このファイル): 保管庫の杭(StorageStakeItem)で地面を2か所右クリックして倉庫の範囲を作る・消す・画面に見せる。
// ・倉庫はプレイヤーごとに MAX_WAREHOUSES 個まで。重なる倉庫は作れない。世界ごとの SavedData "pikmin_storages"
// ・高さは、杭の地面(2本のうち低いほう)の DEPTH_BELOW 段下から、上 height 段まで(倉庫ごと。初め DEFAULT_HEIGHT。
//   インベントリの「保管庫の設定」タブ client/StorageScreen で MIN_HEIGHT〜MAX_HEIGHT に変えられる。ユーザーの指定)
// ・倉庫の中の、中身を入れられるブロック(チェスト・たる・ほかの MOD の入れ物も、Forge の ITEM_HANDLER)を全部まとめて
//   1つの大きな保管庫として使う(chestsIn)。畑・牧場・木こりの範囲をつなぐのは、このあとのステップ
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class StorageData extends SavedData {

    private static final String FILE_NAME = "pikmin_storages";

    // ★1人が持てる倉庫の数・倉庫の大きさの上限(横・奥行き)
    public static final int MAX_WAREHOUSES = 16;
    public static final int MAX_SIZE = 32;
    // ★倉庫の高さ: 杭の地面の、この段数下から、上 height 段まで(初めの高さ・変えられる範囲)
    public static final int DEPTH_BELOW = 1;
    public static final int DEFAULT_HEIGHT = 6;
    public static final int MIN_HEIGHT = 1;
    public static final int MAX_HEIGHT = 16;
    // ★畑・牧場・木こりの範囲をつなげる倉庫の近さ(範囲と倉庫の四角どうしの横の距離、ブロック)。
    //   ユーザーの指定: 遠くの倉庫にはつなげない。前につないだ遠い倉庫は、そのまま使う
    public static final double LINK_RANGE = 64.0D;

    // 倉庫(番号・角・杭の地面の高さ・上の段数)
    public record Warehouse(long id, int minX, int minZ, int maxX, int maxZ, int baseY, int height) {
        public int yMin() {
            return baseY - DEPTH_BELOW;
        }

        public int yMax() {
            return baseY + height;
        }

        // 範囲の横の四角(minX, minZ, maxX, maxZ)までの横の距離(重なっていれば0)
        public double gapTo(int oMinX, int oMinZ, int oMaxX, int oMaxZ) {
            double dx = Math.max(0, Math.max(oMinX - (maxX + 1), minX - (oMaxX + 1)));
            double dz = Math.max(0, Math.max(oMinZ - (maxZ + 1), minZ - (oMaxZ + 1)));
            return Math.sqrt(dx * dx + dz * dz);
        }

        // その範囲をつなげるほど近いか(LINK_RANGE 以内)
        public boolean canLink(int oMinX, int oMinZ, int oMaxX, int oMaxZ) {
            return this.gapTo(oMinX, oMinZ, oMaxX, oMaxZ) <= LINK_RANGE;
        }

        public Warehouse withHeight(int newHeight) {
            return new Warehouse(id, minX, minZ, maxX, maxZ, baseY, newHeight);
        }

        public boolean contains(BlockPos pos) {
            return pos.getX() >= minX && pos.getX() <= maxX && pos.getZ() >= minZ && pos.getZ() <= maxZ
                    && pos.getY() >= yMin() && pos.getY() <= yMax();
        }

        // 横の四角が重なるか(高さは見ない)
        public boolean overlaps(int oMinX, int oMinZ, int oMaxX, int oMaxZ) {
            return minX <= oMaxX && oMinX <= maxX && minZ <= oMaxZ && oMinZ <= maxZ;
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
    }

    private final Map<UUID, List<Warehouse>> warehouses = new HashMap<>();
    // 1本目の杭(保存しない)
    private final Map<UUID, BlockPos> firstStakes = new HashMap<>();

    public static StorageData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(StorageData::load, StorageData::new, FILE_NAME);
    }

    private static StorageData load(CompoundTag tag) {
        StorageData data = new StorageData();
        ListTag list = tag.getList("Warehouses", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag one = list.getCompound(i);
            data.warehouses.computeIfAbsent(one.getUUID("Owner"), k -> new ArrayList<>())
                    .add(new Warehouse(one.getLong("Id"), one.getInt("MinX"), one.getInt("MinZ"), one.getInt("MaxX"),
                            one.getInt("MaxZ"), one.getInt("BaseY"),
                            one.contains("Height") ? one.getInt("Height") : DEFAULT_HEIGHT));
        }
        CompoundTag links = tag.getCompound("Links");
        for (String k : links.getAllKeys()) {
            data.links.put(k, links.getLong(k));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, List<Warehouse>> e : this.warehouses.entrySet()) {
            for (Warehouse w : e.getValue()) {
                CompoundTag one = new CompoundTag();
                one.putUUID("Owner", e.getKey());
                one.putLong("Id", w.id());
                one.putInt("MinX", w.minX());
                one.putInt("MinZ", w.minZ());
                one.putInt("MaxX", w.maxX());
                one.putInt("MaxZ", w.maxZ());
                one.putInt("BaseY", w.baseY());
                one.putInt("Height", w.height());
                list.add(one);
            }
        }
        tag.put("Warehouses", list);
        CompoundTag links = new CompoundTag();
        this.links.forEach(links::putLong);
        tag.put("Links", links);
        return tag;
    }

    // ---- 倉庫 ----

    public List<Warehouse> getWarehouses(UUID owner) {
        List<Warehouse> list = this.warehouses.get(owner);
        return list == null ? List.of() : Collections.unmodifiableList(list);
    }

    @Nullable
    public Warehouse getWarehouse(UUID owner, long id) {
        for (Warehouse w : this.getWarehouses(owner)) {
            if (w.id() == id) {
                return w;
            }
        }
        return null;
    }

    // その横の四角に重なる倉庫があるか
    public boolean overlapsAny(UUID owner, int minX, int minZ, int maxX, int maxZ) {
        for (Warehouse w : this.getWarehouses(owner)) {
            if (w.overlaps(minX, minZ, maxX, maxZ)) {
                return true;
            }
        }
        return false;
    }

    // 倉庫を足す。いっぱいなら false
    public boolean addWarehouse(UUID owner, Warehouse warehouse) {
        List<Warehouse> list = this.warehouses.computeIfAbsent(owner, k -> new ArrayList<>());
        if (list.size() >= MAX_WAREHOUSES) {
            return false;
        }
        this.firstStakes.remove(owner);
        list.add(warehouse);
        this.setDirty();
        return true;
    }

    // その場所をふくむ倉庫を消す。消したら、その倉庫の番号(1から)。なければ 0
    public int removeWarehouseAt(UUID owner, BlockPos pos) {
        List<Warehouse> list = this.warehouses.get(owner);
        if (list == null) {
            return 0;
        }
        for (int i = 0; i < list.size(); i++) {
            Warehouse w = list.get(i);
            if (pos.getX() >= w.minX() && pos.getX() <= w.maxX() && pos.getZ() >= w.minZ() && pos.getZ() <= w.maxZ()
                    && pos.getY() >= w.yMin() - 1 && pos.getY() <= w.yMax()) {
                list.remove(i);
                this.links.values().removeIf(id -> id == w.id());
                this.setDirty();
                return i + 1;
            }
        }
        return 0;
    }

    // 番号(0から)で倉庫を消す(設定タブ用)。つながっていた範囲も外れる
    public boolean removeWarehouse(UUID owner, int index) {
        List<Warehouse> list = this.warehouses.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return false;
        }
        long id = list.remove(index).id();
        this.links.values().removeIf(v -> v == id);
        this.setDirty();
        return true;
    }

    // 番号(0から)の倉庫の高さを変える(MIN_HEIGHT〜MAX_HEIGHT)
    public void changeHeight(UUID owner, int index, int delta) {
        List<Warehouse> list = this.warehouses.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        Warehouse w = list.get(index);
        int h = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, w.height() + delta));
        if (h != w.height()) {
            list.set(index, w.withHeight(h));
            this.setDirty();
        }
    }

    // 倉庫の中の入れ物の数(倉庫のチャンクが全部読みこまれていなければ -1 = わからない)
    static int countChests(ServerLevel level, Warehouse w) {
        for (int cx = w.minX() >> 4; cx <= w.maxX() >> 4; cx++) {
            for (int cz = w.minZ() >> 4; cz <= w.maxZ() >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    return -1;
                }
            }
        }
        return chestsIn(level, w).size();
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

    // ---- 倉庫の中の入れ物 ----

    // 倉庫の中の、中身を入れられるブロックの場所(読みこまれているチャンクだけ。チャンクのブロックエンティティから探すので軽い)。
    // 画面側(client/StorageAreaRenderer)でも使う
    public static List<BlockPos> chestsIn(Level level, Warehouse w) {
        List<BlockPos> found = new ArrayList<>();
        for (int cx = w.minX() >> 4; cx <= w.maxX() >> 4; cx++) {
            for (int cz = w.minZ() >> 4; cz <= w.maxZ() >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                LevelChunk chunk = level.getChunk(cx, cz);
                for (Map.Entry<BlockPos, BlockEntity> e : chunk.getBlockEntities().entrySet()) {
                    if (w.contains(e.getKey()) && e.getValue().getCapability(ForgeCapabilities.ITEM_HANDLER, null).isPresent()) {
                        found.add(e.getKey());
                    }
                }
            }
        }
        found.sort((a, b) -> a.getY() != b.getY() ? Integer.compare(a.getY(), b.getY())
                : a.getX() != b.getX() ? Integer.compare(a.getX(), b.getX()) : Integer.compare(a.getZ(), b.getZ()));
        return found;
    }


    // ---- 範囲(畑・牧場・木こり)と倉庫のつながり(ステップ2) ----

    // つながり: "持ち主|種類|範囲の id" → 倉庫の id(種類 = PikminEntity.WORK_FARM / WORK_PASTURE / WORK_LUMBER)
    private final Map<String, Long> links = new HashMap<>();

    private static String linkKey(UUID owner, byte kind, long site) {
        return owner + "|" + kind + "|" + site;
    }

    // その範囲がつながっている倉庫の id(つながっていなければ 0)
    public long linkedWarehouse(UUID owner, byte kind, long site) {
        Long id = this.links.get(linkKey(owner, kind, site));
        return id == null || this.getWarehouse(owner, id) == null ? 0L : id;
    }

    // つなぐ(warehouse = 0 なら外す)
    public void setLink(UUID owner, byte kind, long site, long warehouse) {
        if (warehouse == 0L) {
            this.links.remove(linkKey(owner, kind, site));
        } else {
            this.links.put(linkKey(owner, kind, site), warehouse);
        }
        this.setDirty();
    }

    // 設定タブの「届け先」ボタン(ステップ3): なし → 倉庫1 → 倉庫2 → … → なし の順に切りかえる。
    // 範囲から LINK_RANGE より遠い倉庫は飛ばす(box = 範囲の {minX, minZ, maxX, maxZ})
    public void cycleLink(UUID owner, byte kind, long site, int[] box) {
        List<Warehouse> list = this.getWarehouses(owner);
        long now = this.linkedWarehouse(owner, kind, site);
        int index = -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id() == now) {
                index = i;
            }
        }
        for (int next = index + 1; next < list.size(); next++) {
            if (list.get(next).canLink(box[0], box[1], box[2], box[3])) {
                this.setLink(owner, kind, site, list.get(next).id());
                return;
            }
        }
        this.setLink(owner, kind, site, 0L);
    }

    // 画面 → サーバー: 畑・家畜・木こりの設定タブの「届け先」ボタン(kind = PikminEntity.WORK_*、index = 一覧の番号)
    public static class CyclePacket {
        private final byte kind;
        private final int index;

        public CyclePacket(byte kind, int index) {
            this.kind = kind;
            this.index = index;
        }

        public static void encode(CyclePacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.kind);
            buf.writeVarInt(msg.index);
        }

        public static CyclePacket decode(FriendlyByteBuf buf) {
            return new CyclePacket(buf.readByte(), buf.readVarInt());
        }

        public static void handle(CyclePacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null || (msg.kind != PikminEntity.WORK_FARM && msg.kind != PikminEntity.WORK_PASTURE
                        && msg.kind != PikminEntity.WORK_LUMBER)) {
                    return;
                }
                WorkerAssign.Site site = WorkerAssign.siteAt(player.serverLevel(), player, msg.kind, msg.index);
                if (site != null) {
                    get(player.serverLevel()).cycleLink(player.getUUID(), msg.kind, site.id(), site.box());
                    sync(player);
                }
            });
            ctx.get().setPacketHandled(true);
        }
    }

    // 画面 → サーバー: 保管庫の設定タブのボタン(高さ −/+・削除・入れ物の数を数え直す)
    public enum Action { HEIGHT_DOWN, HEIGHT_UP, REMOVE, REFRESH }

    public static class ActionPacket {
        private final Action action;
        private final int index;

        public ActionPacket(Action action, int index) {
            this.action = action;
            this.index = index;
        }

        public static void encode(ActionPacket msg, FriendlyByteBuf buf) {
            buf.writeEnum(msg.action);
            buf.writeVarInt(msg.index);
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
                StorageData data = get(player.serverLevel());
                switch (msg.action) {
                    case HEIGHT_DOWN -> data.changeHeight(player.getUUID(), msg.index, -1);
                    case HEIGHT_UP -> data.changeHeight(player.getUUID(), msg.index, 1);
                    case REMOVE -> data.removeWarehouse(player.getUUID(), msg.index);
                    case REFRESH -> { }
                }
                sync(player);
            });
            ctx.get().setPacketHandled(true);
        }
    }

    // その持ち主のつながり(画面へ送る): [種類, 範囲の id, 倉庫の id] の並び
    private List<long[]> linksOf(UUID owner) {
        List<long[]> out = new ArrayList<>();
        String prefix = owner + "|";
        for (Map.Entry<String, Long> e : this.links.entrySet()) {
            if (!e.getKey().startsWith(prefix) || this.getWarehouse(owner, e.getValue()) == null) {
                continue;
            }
            String[] parts = e.getKey().split("\\|");
            out.add(new long[]{Byte.parseByte(parts[1]), Long.parseLong(parts[2]), e.getValue()});
        }
        return out;
    }

    // 運ぶ先・取りに行く先(倉庫か、前のしくみで決めたチェスト1つ)。
    // warehouse != 0 なら倉庫の中の入れ物を全部まとめて1つの保管庫として使う。0 なら chest(前のセーブのつながり)
    public record Target(long warehouse, @Nullable BlockPos chest) {

        // 使える入れ物の場所(読みこまれていて、中身を入れられるものだけ)
        public List<BlockPos> chests(ServerLevel level, @Nullable UUID owner) {
            if (this.warehouse != 0L) {
                Warehouse w = owner == null ? null : get(level).getWarehouse(owner, this.warehouse);
                if (w == null || !HomeBase.isActive(level, owner, w.minX(), w.minZ(), w.maxX(), w.maxZ())) {
                    return List.of();   // 拠点の外の倉庫は止まる(ユーザーの指定)
                }
                return chestsIn(level, w);
            }
            if (this.chest != null && level.isLoaded(this.chest) && LevelingArea.isContainer(level, this.chest)) {
                return List.of(this.chest);
            }
            return List.of();
        }

        // いちばん近い入れ物(歩いて行く先。倉庫ならどれに行っても、倉庫全部から出し入れできる)。なければ null
        @Nullable
        public BlockPos nearest(ServerLevel level, @Nullable UUID owner, net.minecraft.world.phys.Vec3 from) {
            BlockPos best = null;
            double bestDist = Double.MAX_VALUE;
            for (BlockPos p : this.chests(level, owner)) {
                double d = p.distToCenterSqr(from);
                if (d < bestDist) {
                    best = p;
                    bestDist = d;
                }
            }
            return best;
        }

        // 倉庫全部の中身を、1つの入れ物のように出し入れする(なければ null)
        @Nullable
        public net.minecraftforge.items.IItemHandler handler(ServerLevel level, @Nullable UUID owner) {
            List<net.minecraftforge.items.IItemHandler> handlers = new ArrayList<>();
            List<BlockPos> all = this.chests(level, owner);
            for (BlockPos p : all) {
                net.minecraft.world.level.block.state.BlockState state = level.getBlockState(p);
                if (state.getBlock() instanceof net.minecraft.world.level.block.ChestBlock
                        && state.getValue(net.minecraft.world.level.block.ChestBlock.TYPE)
                        == net.minecraft.world.level.block.state.properties.ChestType.RIGHT
                        && all.contains(p.relative(net.minecraft.world.level.block.ChestBlock.getConnectedDirection(state)))) {
                    continue;
                }
                BlockEntity be = level.getBlockEntity(p);
                net.minecraftforge.items.IItemHandler h = be == null ? null
                        : be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
                if (h != null) {
                    handlers.add(h);
                }
            }
            return handlers.isEmpty() ? null : new MultiHandler(handlers);
        }

        public boolean usable(ServerLevel level, @Nullable UUID owner) {
            return !this.chests(level, owner).isEmpty();
        }

        public void save(CompoundTag tag, String key) {
            tag.putLong(key + "Warehouse", this.warehouse);
            if (this.chest != null) {
                tag.putLong(key + "Chest", this.chest.asLong());
            }
        }

        @Nullable
        public static Target load(CompoundTag tag, String key) {
            long w = tag.getLong(key + "Warehouse");
            BlockPos c = tag.contains(key + "Chest") ? BlockPos.of(tag.getLong(key + "Chest")) : null;
            return w == 0L && c == null ? null : new Target(w, c);
        }
    }

    // その範囲の運ぶ先(倉庫につながっていれば倉庫、なければ前のしくみのチェスト、どちらもなければ null)
    @Nullable
    public static Target targetFor(ServerLevel level, @Nullable UUID owner, byte kind, long site, @Nullable BlockPos legacyChest) {
        long w = owner == null ? 0L : get(level).linkedWarehouse(owner, kind, site);
        if (w != 0L) {
            return new Target(w, null);
        }
        return legacyChest == null ? null : new Target(0L, legacyChest);
    }

    @Nullable
    public static Target forFarm(ServerLevel level, @Nullable UUID owner, FarmArea.Farm f) {
        return targetFor(level, owner, PikminEntity.WORK_FARM, f.id(), f.chest());
    }

    @Nullable
    public static Target forPasture(ServerLevel level, @Nullable UUID owner, PastureArea.Pasture p) {
        return targetFor(level, owner, PikminEntity.WORK_PASTURE, p.id(), p.chest());
    }

    @Nullable
    public static Target forForest(ServerLevel level, @Nullable UUID owner, LumberData.Forest f) {
        return targetFor(level, owner, PikminEntity.WORK_LUMBER, f.id(), f.chest());
    }

    // 運ぶ先が使えるか(倉庫に入れ物がある・前のチェストがある)
    public static boolean usable(ServerLevel level, @Nullable UUID owner, @Nullable Target target) {
        return target != null && target.usable(level, owner);
    }

    // いくつもの入れ物を、1つの入れ物のように見せる(倉庫の中のチェスト全部)。入れるときは前の入れ物から順に入る
    private static final class MultiHandler implements net.minecraftforge.items.IItemHandler {
        private final List<net.minecraftforge.items.IItemHandler> handlers;
        private final int[] starts;
        private final int total;

        MultiHandler(List<net.minecraftforge.items.IItemHandler> handlers) {
            this.handlers = handlers;
            this.starts = new int[handlers.size()];
            int n = 0;
            for (int i = 0; i < handlers.size(); i++) {
                this.starts[i] = n;
                n += handlers.get(i).getSlots();
            }
            this.total = n;
        }

        private int which(int slot) {
            for (int i = this.handlers.size() - 1; i >= 0; i--) {
                if (slot >= this.starts[i]) {
                    return i;
                }
            }
            return 0;
        }

        @Override
        public int getSlots() {
            return this.total;
        }

        @Override
        public net.minecraft.world.item.ItemStack getStackInSlot(int slot) {
            int i = this.which(slot);
            return this.handlers.get(i).getStackInSlot(slot - this.starts[i]);
        }

        @Override
        public net.minecraft.world.item.ItemStack insertItem(int slot, net.minecraft.world.item.ItemStack stack, boolean simulate) {
            int i = this.which(slot);
            return this.handlers.get(i).insertItem(slot - this.starts[i], stack, simulate);
        }

        @Override
        public net.minecraft.world.item.ItemStack extractItem(int slot, int amount, boolean simulate) {
            int i = this.which(slot);
            return this.handlers.get(i).extractItem(slot - this.starts[i], amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            int i = this.which(slot);
            return this.handlers.get(i).getSlotLimit(slot - this.starts[i]);
        }

        @Override
        public boolean isItemValid(int slot, net.minecraft.world.item.ItemStack stack) {
            int i = this.which(slot);
            return this.handlers.get(i).isItemValid(slot - this.starts[i], stack);
        }
    }

    // ---- 画面へ知らせる(倉庫の枠を描く client/StorageAreaRenderer) ----

    public static void sync(ServerPlayer player) {
        StorageData data = get(player.serverLevel());
        UUID id = player.getUUID();
        PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new SyncPacket(new ArrayList<>(data.getWarehouses(id)), data.getFirstStake(id), data.linksOf(id),
                        data.getWarehouses(id).stream().mapToInt(w -> countChests(player.serverLevel(), w)).toArray()));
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
        private final List<Warehouse> warehouses;
        @Nullable
        private final BlockPos firstStake;
        // つながり: [種類, 範囲の id, 倉庫の id]
        private final List<long[]> links;
        // 倉庫ごとの入れ物の数(-1 = 読みこまれていなくて、わからない)
        private final int[] chestCounts;

        public SyncPacket(List<Warehouse> warehouses, @Nullable BlockPos firstStake, List<long[]> links, int[] chestCounts) {
            this.warehouses = warehouses;
            this.firstStake = firstStake;
            this.links = links;
            this.chestCounts = chestCounts;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(this.warehouses.size());
            for (Warehouse w : this.warehouses) {
                buf.writeLong(w.id());
                buf.writeInt(w.minX());
                buf.writeInt(w.minZ());
                buf.writeInt(w.maxX());
                buf.writeInt(w.maxZ());
                buf.writeInt(w.baseY());
                buf.writeVarInt(w.height());
            }
            buf.writeBoolean(this.firstStake != null);
            if (this.firstStake != null) {
                buf.writeBlockPos(this.firstStake);
            }
            buf.writeVarInt(this.links.size());
            for (long[] l : this.links) {
                buf.writeByte((int) l[0]);
                buf.writeLong(l[1]);
                buf.writeLong(l[2]);
            }
            buf.writeVarIntArray(this.chestCounts);
        }

        public static SyncPacket decode(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            List<Warehouse> list = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                list.add(new Warehouse(buf.readLong(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(),
                        buf.readVarInt()));
            }
            BlockPos first = buf.readBoolean() ? buf.readBlockPos() : null;
            int m = buf.readVarInt();
            List<long[]> links = new ArrayList<>();
            for (int i = 0; i < m; i++) {
                links.add(new long[]{buf.readByte(), buf.readLong(), buf.readLong()});
            }
            return new SyncPacket(list, first, links, buf.readVarIntArray());
        }

        public static void handle(SyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> StorageClientData.set(msg.warehouses, msg.firstStake, msg.links, msg.chestCounts));
            ctx.get().setPacketHandled(true);
        }
    }
}
