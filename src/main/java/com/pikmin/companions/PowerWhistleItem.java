package com.pikmin.companions;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

// ワイド笛。持ち物に入れておくと、ピクミン笛の届く範囲が広がる。
// 手に持って右クリックすると、広げる範囲を 20 → 30 → 40 → 20 … と切りかえる(笛ごとに覚える)
public class PowerWhistleItem extends Item {

    // ★切りかえられる範囲(ブロック)。いちばん左が、はじめの範囲
    private static final int[] RANGES = {20, 30, 40};
    // ★切りかえたときの音の大きさと、範囲ごとの音の高さ(広いほど高い)
    private static final float SWITCH_VOLUME = 0.8F;
    private static final float[] SWITCH_PITCH = {1.0F, 1.2F, 1.4F};
    // ★切りかえの連打を防ぐ時間(tick)
    private static final int SWITCH_COOLDOWN = 5;

    // 笛に覚えさせるときの名前
    private static final String RANGE_KEY = "WhistleRange";

    public PowerWhistleItem(Item.Properties properties) {
        super(properties);
    }

    // この笛に設定されている範囲(ブロック)
    public static int getRange(ItemStack stack) {
        int range = stack.getTag() == null ? 0 : stack.getTag().getInt(RANGE_KEY);
        for (int r : RANGES) {
            if (r == range) {
                return range;
            }
        }
        return RANGES[0];   // まだ設定していない(または、おかしな値)ときは、はじめの範囲
    }

    // ピクミン笛の届く範囲。持ち物(手・オフハンドも)にワイド笛があれば、その範囲(いくつもあれば、いちばん広いもの)
    public static double whistleRange(Player player, double baseRange) {
        double range = baseRange;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.getItem() instanceof PowerWhistleItem) {
                range = Math.max(range, getRange(stack));
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.getItem() instanceof PowerWhistleItem) {
                range = Math.max(range, getRange(stack));
            }
        }
        // インベントリのアクセサリの枠に入れていても効く(AccessorySlots)
        net.minecraft.world.SimpleContainer box = AccessorySlots.get(player);
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack stack = box.getItem(i);
            if (stack.getItem() instanceof PowerWhistleItem) {
                range = Math.max(range, getRange(stack));
            }
        }
        return range;
    }

    // 右クリック: 範囲を切りかえる
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        int index = 0;
        int now = getRange(stack);
        for (int i = 0; i < RANGES.length; i++) {
            if (RANGES[i] == now) {
                index = (i + 1) % RANGES.length;
            }
        }
        if (!level.isClientSide) {
            stack.getOrCreateTag().putInt(RANGE_KEY, RANGES[index]);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, SWITCH_VOLUME, SWITCH_PITCH[index]);
            player.displayClientMessage(PikminText.msg("power_whistle_range", RANGES[index]), true);
        }
        player.getCooldowns().addCooldown(this, SWITCH_COOLDOWN);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    // 説明文に、いまの範囲を出す(ほかの説明文は、言語ファイルの tooltip.… で出る)
    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(PikminText.msg("power_whistle_current", getRange(stack)).copy().withStyle(ChatFormatting.AQUA));
    }
}
