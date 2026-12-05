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

// 整地の杭(ユーザーの指定)。地面を右クリックで1本目 → もう1か所で2本目を打つと、その四角が整地の範囲(LevelingArea)。
// 範囲の中に解散させたピクミンが、杭を刺した地面(低いほう)より上のブロックを壊して、持ち主に運ぶ(LevelingDigGoal)。
// 範囲は MAX_AREAS 個まで予約できる(いちばん前から順に整地する)。しゃがんで右クリックで、1本目の杭を取り消す
// (1本目がなければ、作業中の範囲を消す)。一覧・削除・順番・高さはインベントリの整地の設定タブで。どうくつの世界では使えない。
// 届け先(ユーザーの指定): しゃがんでチェスト(中身を入れられるブロック)を右クリックすると、そこが届け先。
// 何もない所を右クリックすると、届け先を 持ち主 ↔ チェスト で切りかえる
public class LevelingStakeItem extends Item {

    public LevelingStakeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (player.isShiftKeyDown()) {
            if (context.getLevel() instanceof ServerLevel level && LevelingArea.isContainer(level, context.getClickedPos())) {
                setChest(level, player, context.getClickedPos());   // チェストなら、届け先にする
            } else {
                clearArea(context.getLevel(), player);
            }
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        if (context.getLevel() instanceof ServerLevel level) {
            placeStake(level, player, context.getClickedPos());
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            clearArea(level, player);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (level instanceof ServerLevel serverLevel) {
            toggleDelivery(serverLevel, player);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static void setChest(ServerLevel level, Player player, BlockPos pos) {
        LevelingArea.get(level).setChest(player.getUUID(), pos);
        syncTo(player);
        level.playSound(null, pos, SoundEvents.CHEST_LOCKED, SoundSource.PLAYERS, 0.8F, 1.4F);
        player.displayClientMessage(PikminText.msg("leveling_chest_set", pos.getX(), pos.getY(), pos.getZ()), true);
    }

    // 届け先を 持ち主 ↔ チェスト で切りかえる
    private static void toggleDelivery(ServerLevel level, Player player) {
        LevelingArea data = LevelingArea.get(level);
        BlockPos chest = data.getChest(player.getUUID());
        if (chest == null) {
            player.displayClientMessage(PikminText.msg("leveling_chest_none"), true);
            return;
        }
        boolean toChest = data.toggleMode(player.getUUID());
        syncTo(player);
        level.playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4F, toChest ? 1.4F : 1.0F);
        player.displayClientMessage(toChest
                ? PikminText.msg("leveling_to_chest", chest.getX(), chest.getY(), chest.getZ())
                : PikminText.msg("leveling_to_owner"), true);
    }

    private static void placeStake(ServerLevel level, Player player, BlockPos pos) {
        if (CaveTravel.isCave(level)) {
            player.displayClientMessage(PikminText.msg("leveling_no_cave"), true);
            return;
        }
        LevelingArea data = LevelingArea.get(level);
        BlockPos first = data.getFirstStake(player.getUUID());
        level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.PLAYERS, 1.0F, 1.0F);
        if (first == null) {
            data.setFirstStake(player.getUUID(), pos);
            player.displayClientMessage(PikminText.msg("leveling_first"), true);
            syncTo(player);
            return;
        }
        int sizeX = Math.abs(pos.getX() - first.getX()) + 1;
        int sizeZ = Math.abs(pos.getZ() - first.getZ()) + 1;
        int max = data.getMaxSize(player.getUUID());
        if (sizeX > max || sizeZ > max) {
            // 大きすぎる: 1本目はそのまま、2本目を打ち直してもらう
            player.displayClientMessage(PikminText.msg("leveling_too_big", max, max), true);
            return;
        }
        LevelingArea.Area area = new LevelingArea.Area(level.getRandom().nextLong(),
                Math.min(pos.getX(), first.getX()), Math.min(pos.getZ(), first.getZ()),
                Math.max(pos.getX(), first.getX()), Math.max(pos.getZ(), first.getZ()),
                Math.min(pos.getY(), first.getY()), data.getDefaultHeight(player.getUUID()), LevelingArea.Mode.CUT);
        if (!data.addArea(player.getUUID(), area)) {
            // 予約がいっぱい: 1本目はそのまま
            player.displayClientMessage(PikminText.msg("leveling_full", LevelingArea.MAX_AREAS), true);
            return;
        }
        int count = data.getAreas(player.getUUID()).size();
        player.displayClientMessage(count > 1
                ? PikminText.msg("leveling_queued", count, sizeX, sizeZ)
                : PikminText.msg("leveling_set", sizeX, sizeZ), true);
        syncTo(player);
    }

    // しゃがんで右クリック: 1本目の杭があれば取り消す。なければ、作業中の範囲を消す
    private static void clearArea(Level level, Player player) {
        if (level instanceof ServerLevel serverLevel) {
            LevelingArea data = LevelingArea.get(serverLevel);
            if (data.cancelFirstStake(player.getUUID())) {
                player.displayClientMessage(PikminText.msg("leveling_stake_cancel"), true);
                syncTo(player);
                return;
            }
            boolean had = data.removeArea(player.getUUID(), 0);
            player.displayClientMessage(PikminText.msg(had ? "leveling_cleared" : "leveling_none"), true);
            syncTo(player);
        }
    }

    // 整地の設定タブに知らせる
    private static void syncTo(Player player) {
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            LevelingArea.sync(serverPlayer);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(PikminText.msg("leveling_stake_tip1").copy().withStyle(ChatFormatting.GRAY));
        tooltip.add(PikminText.msg("leveling_stake_tip2").copy().withStyle(ChatFormatting.GRAY));
        tooltip.add(PikminText.msg("leveling_stake_tip3").copy().withStyle(ChatFormatting.GRAY));
        tooltip.add(PikminText.msg("leveling_stake_tip4").copy().withStyle(ChatFormatting.GRAY));
        tooltip.add(PikminText.msg("leveling_stake_tip5").copy().withStyle(ChatFormatting.GRAY));
    }
}
