package com.pikmin.companions;

import java.util.List;
import java.util.function.IntSupplier;

import javax.annotation.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

// ピクミンに使うと増やせる肉(チャッピーの肉・テンテンチャッピーの肉・ウジンコ♂♀の肉)。
// 説明文に、増やせることと数を出す(ユーザーの指定。数は PikminEntity の *_AMOUNT)
public class MultiplyMeatItem extends Item {

    private final IntSupplier amount;

    public MultiplyMeatItem(Properties properties, IntSupplier amount) {
        super(properties);
        this.amount = amount;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.pikmin_companions_mod.meat_multiply", this.amount.getAsInt())
                .withStyle(ChatFormatting.GRAY));
    }
}
