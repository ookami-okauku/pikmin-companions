package com.pikmin.companions;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

// 保管庫の杭(ユーザーの指定)。地面を2か所右クリックで倉庫の範囲を作る(StorageData)。
// 倉庫の中のチェストを全部まとめて1つの保管庫として使う。
// 倉庫の中を右クリック: その倉庫を選ぶ(杭に覚える SELECTED_KEY)。選んだあと、畑・牧場・木こりの範囲の中を右クリック:
// その範囲(重なっていれば全部)を選んだ倉庫につなぐ(もうつながっていれば外す)。ピクミンは、とれたものをその倉庫へ運び、
// 種・エサ・苗木もその倉庫から取ってくる。1本目の杭を打っている間は、右クリックはいつも2本目の杭。
// しゃがんで倉庫の中を右クリック: その倉庫を消す。しゃがんでそれ以外・空を右クリック: 1本目の杭を取り消す・倉庫の選択をやめる。
// どうくつの世界では使えない
public class StorageStakeItem extends Item {

    // 杭の NBT: 選んでいる倉庫の id
    public static final String SELECTED_KEY = "SelectedWarehouse";

    public StorageStakeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (context.getLevel() instanceof ServerLevel level) {
            BlockPos pos = context.getClickedPos();
            ItemStack stack = context.getItemInHand();
            if (player.isShiftKeyDown()) {
                removeWarehouse(level, player, pos);
            } else if (StorageData.get(level).getFirstStake(player.getUUID()) != null) {
                placeStake(level, player, pos);
            } else if (!selectWarehouse(level, player, stack, pos) && !linkAreas(level, player, stack, pos)) {
                placeStake(level, player, pos);
            }
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown() && level instanceof ServerLevel serverLevel) {
            if (!cancelStake(serverLevel, player) && stack.hasTag() && stack.getTag().contains(SELECTED_KEY)) {
                stack.getTag().remove(SELECTED_KEY);
                player.displayClientMessage(PikminText.msg("storage_unselected"), true);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static void placeStake(ServerLevel level, Player player, BlockPos pos) {
        if (CaveTravel.isCave(level)) {
            player.displayClientMessage(PikminText.msg("storage_no_cave"), true);
            return;
        }
        StorageData data = StorageData.get(level);
        BlockPos first = data.getFirstStake(player.getUUID());
        level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.PLAYERS, 1.0F, 1.2F);
        if (first == null) {
            data.setFirstStake(player.getUUID(), pos);
            player.displayClientMessage(PikminText.msg("storage_first"), true);
            StorageData.syncTo(player);
            return;
        }
        int minX = Math.min(pos.getX(), first.getX());
        int minZ = Math.min(pos.getZ(), first.getZ());
        int maxX = Math.max(pos.getX(), first.getX());
        int maxZ = Math.max(pos.getZ(), first.getZ());
        int sizeX = maxX - minX + 1;
        int sizeZ = maxZ - minZ + 1;
        if (sizeX > StorageData.MAX_SIZE || sizeZ > StorageData.MAX_SIZE) {
            player.displayClientMessage(PikminText.msg("storage_too_big", StorageData.MAX_SIZE, StorageData.MAX_SIZE), true);
            return;
        }
        // 拠点の中(範囲全体)にしか作れない(ユーザーの指定。整地はのぞく)
        if (!HomeBase.isActive(level, player.getUUID(), Math.min(pos.getX(), first.getX()), Math.min(pos.getZ(), first.getZ()),
                Math.max(pos.getX(), first.getX()), Math.max(pos.getZ(), first.getZ()))) {
            player.displayClientMessage(PikminText.msg("area_outside_home"), true);
            return;
        }
        if (data.overlapsAny(player.getUUID(), minX, minZ, maxX, maxZ)) {
            player.displayClientMessage(PikminText.msg("storage_overlap"), true);
            return;
        }
        StorageData.Warehouse warehouse = new StorageData.Warehouse(level.getRandom().nextLong(),
                minX, minZ, maxX, maxZ, Math.min(pos.getY(), first.getY()), StorageData.DEFAULT_HEIGHT);
        if (!data.addWarehouse(player.getUUID(), warehouse)) {
            player.displayClientMessage(PikminText.msg("storage_full", StorageData.MAX_WAREHOUSES), true);
            return;
        }
        player.displayClientMessage(PikminText.msg("storage_set", data.getWarehouses(player.getUUID()).size(), sizeX, sizeZ,
                StorageData.chestsIn(level, warehouse).size()), true);
        StorageData.syncTo(player);
    }

    private static void removeWarehouse(ServerLevel level, Player player, BlockPos pos) {
        int number = StorageData.get(level).removeWarehouseAt(player.getUUID(), pos);
        if (number == 0) {
            cancelStake(level, player);
            return;
        }
        player.displayClientMessage(PikminText.msg("storage_removed", number), true);
        StorageData.syncTo(player);
    }

    private static boolean cancelStake(ServerLevel level, Player player) {
        if (StorageData.get(level).cancelFirstStake(player.getUUID())) {
            player.displayClientMessage(PikminText.msg("storage_stake_cancel"), true);
            StorageData.syncTo(player);
            return true;
        }
        return false;
    }

    // 倉庫の中を右クリック: その倉庫を選ぶ。選んだら true
    private static boolean selectWarehouse(ServerLevel level, Player player, ItemStack stack, BlockPos pos) {
        List<StorageData.Warehouse> list = StorageData.get(level).getWarehouses(player.getUUID());
        for (int i = 0; i < list.size(); i++) {
            StorageData.Warehouse w = list.get(i);
            if (inColumn(pos, w.minX(), w.minZ(), w.maxX(), w.maxZ(), w.yMin() - 1, w.yMax())) {
                stack.getOrCreateTag().putLong(SELECTED_KEY, w.id());
                level.playSound(null, pos, SoundEvents.CHEST_LOCKED, SoundSource.PLAYERS, 0.8F, 1.4F);
                player.displayClientMessage(PikminText.msg("storage_selected", i + 1), true);
                return true;
            }
        }
        return false;
    }

    // 倉庫を選んでいるとき、畑・牧場・木こりの範囲の中を右クリック: その範囲を倉庫につなぐ(つながっていれば外す)。何かしたら true
    private static boolean linkAreas(ServerLevel level, Player player, ItemStack stack, BlockPos pos) {
        if (!stack.hasTag() || !stack.getTag().contains(SELECTED_KEY)) {
            return false;
        }
        StorageData data = StorageData.get(level);
        java.util.UUID owner = player.getUUID();
        long wid = stack.getTag().getLong(SELECTED_KEY);
        StorageData.Warehouse w = data.getWarehouse(owner, wid);
        if (w == null) {
            stack.getTag().remove(SELECTED_KEY);   // 選んでいた倉庫は、もう消えた
            return false;
        }
        int warehouseNumber = data.getWarehouses(owner).indexOf(w) + 1;
        List<Component> linked = new java.util.ArrayList<>();
        List<Component> unlinked = new java.util.ArrayList<>();
        List<Component> tooFar = new java.util.ArrayList<>();   // 倉庫から遠くて、つなげなかった範囲
        List<FarmArea.Farm> farms = FarmArea.get(level).getFarms(owner);
        for (int i = 0; i < farms.size(); i++) {
            FarmArea.Farm f = farms.get(i);
            if (inColumn(pos, f.minX(), f.minZ(), f.maxX(), f.maxZ(), f.yMin() - 1, f.yMax())) {
                toggle(data, owner, PikminEntity.WORK_FARM, f.id(), wid, PikminText.msg("storage_area_farm", i + 1), linked, unlinked,
                        w.canLink(f.minX(), f.minZ(), f.maxX(), f.maxZ()), tooFar);
            }
        }
        List<PastureArea.Pasture> pastures = PastureArea.get(level).getPastures(owner);
        for (int i = 0; i < pastures.size(); i++) {
            PastureArea.Pasture p = pastures.get(i);
            if (inColumn(pos, p.minX(), p.minZ(), p.maxX(), p.maxZ(), p.yMin() - 1, p.yMax())) {
                toggle(data, owner, PikminEntity.WORK_PASTURE, p.id(), wid, PikminText.msg("storage_area_pasture", i + 1), linked, unlinked,
                        w.canLink(p.minX(), p.minZ(), p.maxX(), p.maxZ()), tooFar);
            }
        }
        List<LumberData.Forest> forests = LumberData.get(level).getForests(owner);
        for (int i = 0; i < forests.size(); i++) {
            LumberData.Forest f = forests.get(i);
            if (inColumn(pos, f.minX(), f.minZ(), f.maxX(), f.maxZ(), f.yMin() - 1, f.yMax())) {
                toggle(data, owner, PikminEntity.WORK_LUMBER, f.id(), wid, PikminText.msg("storage_area_lumber", i + 1), linked, unlinked,
                        w.canLink(f.minX(), f.minZ(), f.maxX(), f.maxZ()), tooFar);
            }
        }
        if (linked.isEmpty() && unlinked.isEmpty()) {
            if (tooFar.isEmpty()) {
                return false;
            }
            level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.6F, 1.2F);
            player.displayClientMessage(PikminText.msg("storage_too_far", join(tooFar), warehouseNumber,
                    (int) StorageData.LINK_RANGE), true);
            return true;
        }
        level.playSound(null, pos, linked.isEmpty() ? SoundEvents.ITEM_PICKUP : SoundEvents.NOTE_BLOCK_CHIME.value(),
                SoundSource.PLAYERS, 0.7F, linked.isEmpty() ? 0.8F : 1.4F);
        if (!linked.isEmpty()) {
            player.displayClientMessage(PikminText.msg("storage_linked", join(linked), warehouseNumber), true);
        } else {
            player.displayClientMessage(PikminText.msg("storage_unlinked", join(unlinked), warehouseNumber), true);
        }
        StorageData.syncTo(player);
        return true;
    }

    // つながっていれば外す。つながっていなければ、近ければ(near)つなぐ・遠ければ tooFar へ
    private static void toggle(StorageData data, java.util.UUID owner, byte kind, long site, long wid, Component name,
                               List<Component> linked, List<Component> unlinked, boolean near, List<Component> tooFar) {
        if (data.linkedWarehouse(owner, kind, site) == wid) {
            data.setLink(owner, kind, site, 0L);
            unlinked.add(name);
        } else if (!near) {
            tooFar.add(name);
        } else {
            data.setLink(owner, kind, site, wid);
            linked.add(name);
        }
    }

    private static Component join(List<Component> names) {
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                out.append(PikminText.msg("storage_area_sep"));
            }
            out.append(names.get(i));
        }
        return out;
    }

    private static boolean inColumn(BlockPos pos, int minX, int minZ, int maxX, int maxZ, int minY, int maxY) {
        return pos.getX() >= minX && pos.getX() <= maxX && pos.getZ() >= minZ && pos.getZ() <= maxZ
                && pos.getY() >= minY && pos.getY() <= maxY;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        for (int i = 1; i <= 4; i++) {
            tooltip.add(PikminText.msg("storage_stake_tip" + i).copy().withStyle(ChatFormatting.GRAY));
        }
    }
}
