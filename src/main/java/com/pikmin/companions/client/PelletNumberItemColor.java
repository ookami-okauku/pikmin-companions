package com.pikmin.companions.client;

import net.minecraft.client.color.item.ItemColor;
import net.minecraft.world.item.ItemStack;

// 5ペレット・10ペレット用の色付け。丸いペレット(層0)だけに色を付け、数字(層1)は白のまま
public class PelletNumberItemColor implements ItemColor {

    private final PelletItemColor base = new PelletItemColor();

    @Override
    public int getColor(ItemStack stack, int tintIndex) {
        if (tintIndex == 0) {
            return this.base.getColor(stack, 0);   // 1ペレットと同じ色
        }
        return -1;   // 色を付けない(数字は、白のまま)
    }
}