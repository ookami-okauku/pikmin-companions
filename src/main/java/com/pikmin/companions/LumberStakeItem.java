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

// 木こりの杭(ユーザーの指定)。地面を2か所右クリックで木こりの範囲(森)を作る(LumberData)。木を切るのは木こりの係だけ。
// しゃがんでチェストを右クリック: いちばん近い範囲のチェストにする。しゃがんで範囲の中を右クリック: その範囲を消す。ピクミンを右クリック: 木こりの係(PikminEntity.mobInteract)。
// しゃがんでそれ以外・空を右クリック: 1本目の杭を取り消す。どうくつの世界では使えない
public class LumberStakeItem extends Item {

    public LumberStakeItem(Properties properties) {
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
            if (player.isShiftKeyDown()) {
                removeForest(level, player, pos);   // チェストにつなぐのは、保管庫の杭になった(ユーザーの指定)
            } else {
                placeStake(level, player, pos);
            }
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown() && level instanceof ServerLevel serverLevel) {
            cancelStake(serverLevel, player);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static void placeStake(ServerLevel level, Player player, BlockPos pos) {
        if (CaveTravel.isCave(level)) {
            player.displayClientMessage(PikminText.msg("lumber_no_cave"), true);
            return;
        }
        LumberData data = LumberData.get(level);
        BlockPos first = data.getFirstStake(player.getUUID());
        level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.PLAYERS, 1.0F, 1.2F);
        if (first == null) {
            data.setFirstStake(player.getUUID(), pos);
            player.displayClientMessage(PikminText.msg("lumber_first"), true);
            LumberData.syncTo(player);
            return;
        }
        int sizeX = Math.abs(pos.getX() - first.getX()) + 1;
        int sizeZ = Math.abs(pos.getZ() - first.getZ()) + 1;
        if (sizeX > LumberData.MAX_SIZE || sizeZ > LumberData.MAX_SIZE) {
            player.displayClientMessage(PikminText.msg("lumber_too_big", LumberData.MAX_SIZE, LumberData.MAX_SIZE), true);
            return;
        }
        // 拠点の中(範囲全体)にしか作れない(ユーザーの指定。整地はのぞく)
        if (!HomeBase.isActive(level, player.getUUID(), Math.min(pos.getX(), first.getX()), Math.min(pos.getZ(), first.getZ()),
                Math.max(pos.getX(), first.getX()), Math.max(pos.getZ(), first.getZ()))) {
            player.displayClientMessage(PikminText.msg("area_outside_home"), true);
            return;
        }
        LumberData.Forest forest = new LumberData.Forest(level.getRandom().nextLong(),
                Math.min(pos.getX(), first.getX()), Math.min(pos.getZ(), first.getZ()),
                Math.max(pos.getX(), first.getX()), Math.max(pos.getZ(), first.getZ()),
                Math.min(pos.getY(), first.getY()), null, false, java.util.List.of())
                .withHeight(AreaHeight.autoFor(level, player.getUUID(), Math.min(pos.getY(), first.getY())));   // 高さは自動(拠点と同じ)
        if (!data.addForest(player.getUUID(), forest)) {
            player.displayClientMessage(PikminText.msg("lumber_full", LumberData.MAX_FORESTS), true);
            return;
        }
        player.displayClientMessage(PikminText.msg("lumber_set", data.getForests(player.getUUID()).size(), sizeX, sizeZ), true);
        LumberData.syncTo(player);
    }


    private static void removeForest(ServerLevel level, Player player, BlockPos pos) {
        int number = LumberData.get(level).removeForestAt(player.getUUID(), pos);
        if (number == 0) {
            cancelStake(level, player);
            return;
        }
        player.displayClientMessage(PikminText.msg("lumber_removed", number), true);
        LumberData.syncTo(player);
    }

    private static void cancelStake(ServerLevel level, Player player) {
        if (LumberData.get(level).cancelFirstStake(player.getUUID())) {
            player.displayClientMessage(PikminText.msg("lumber_stake_cancel"), true);
            LumberData.syncTo(player);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        for (int i = 1; i <= 4; i++) {
            tooltip.add(PikminText.msg("lumber_stake_tip" + i).copy().withStyle(ChatFormatting.GRAY));
        }
    }
}
