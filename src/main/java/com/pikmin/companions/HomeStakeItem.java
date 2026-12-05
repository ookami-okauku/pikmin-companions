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

// 拠点の杭(ユーザーの指定)。地面を2か所右クリックで拠点を作る(HomeBase、1人1つ)。
// 自分のピクミンを右クリック: 住人にする / 住人(係も)なら外して連れ歩きに(PikminEntity.mobInteract → ResidentAssign)。
// しゃがんで拠点の中を右クリック: 拠点を消す。しゃがんでそれ以外・空を右クリック: 1本目の杭を取り消す。どうくつの世界では使えない
public class HomeStakeItem extends Item {

    public HomeStakeItem(Properties properties) {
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
                HomeBase.Base base = HomeBase.get(level).getBase(player.getUUID());
                if (base != null && base.isInside(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.0D)) {
                    HomeBase.get(level).removeBase(player.getUUID());
                    AreaHeight.refreshOwner(level, player.getUUID());   // 自動の高さの範囲を合わせ直す
                    player.displayClientMessage(PikminText.msg("home_removed"), true);
                    ResidentAssign.syncAll(player);
                } else {
                    cancelStake(level, player);
                }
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
            player.displayClientMessage(PikminText.msg("home_no_cave"), true);
            return;
        }
        HomeBase data = HomeBase.get(level);
        HomeBase.Base current = data.getBase(player.getUUID());
        boolean resetting = data.isResetting(player.getUUID());
        if (current != null && !resetting) {
            // 拠点の中を右クリック: 範囲を作り直す(ユーザーの指定)。もう2か所右クリックすると、新しい範囲になる
            if (current.isInside(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.0D)) {
                data.startReset(player.getUUID());
                level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.PLAYERS, 1.0F, 1.0F);
                player.displayClientMessage(PikminText.msg("home_reset_start"), true);
                HomeBase.syncTo(player);
            } else {
                player.displayClientMessage(PikminText.msg("home_already"), true);   // 1人1つ(ユーザーの指定)
            }
            return;
        }
        BlockPos first = data.getFirstStake(player.getUUID());
        level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.PLAYERS, 1.0F, 1.2F);
        if (first == null) {
            data.setFirstStake(player.getUUID(), pos);
            player.displayClientMessage(PikminText.msg("home_first"), true);
            HomeBase.syncTo(player);
            return;
        }
        int minX = Math.min(pos.getX(), first.getX());
        int minZ = Math.min(pos.getZ(), first.getZ());
        int maxX = Math.max(pos.getX(), first.getX());
        int maxZ = Math.max(pos.getZ(), first.getZ());
        int sizeX = maxX - minX + 1;
        int sizeZ = maxZ - minZ + 1;
        if (sizeX > HomeBase.MAX_SIZE || sizeZ > HomeBase.MAX_SIZE) {
            player.displayClientMessage(PikminText.msg("home_too_big", HomeBase.MAX_SIZE, HomeBase.MAX_SIZE), true);
            return;
        }
        data.setBase(player.getUUID(), new HomeBase.Base(minX, minZ, maxX, maxZ, Math.min(pos.getY(), first.getY())));
        AreaHeight.refreshOwner(level, player.getUUID());   // 畑・牧場・木こりの自動の高さを、新しい拠点に合わせる
        level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6F, 1.4F);
        player.displayClientMessage(PikminText.msg(resetting ? "home_reset_done" : "home_set", sizeX, sizeZ), true);
        ResidentAssign.syncAll(player);
    }

    private static void cancelStake(ServerLevel level, Player player) {
        if (HomeBase.get(level).cancelFirstStake(player.getUUID())) {   // 作り直しの途中なら、作り直しもやめる(範囲は前のまま)
            player.displayClientMessage(PikminText.msg("home_stake_cancel"), true);
            HomeBase.syncTo(player);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        for (int i = 1; i <= 5; i++) {
            tooltip.add(PikminText.msg("home_stake_tip" + i).copy().withStyle(ChatFormatting.GRAY));
        }
    }
}
