package com.pikmin.companions.client;

import com.pikmin.companions.PikminPelletItem;

import net.minecraft.client.color.item.ItemColor;
import net.minecraft.world.item.ItemStack;

// ペレットの色付け。灰色の絵に、ピクミンの色を掛ける
public class PelletItemColor implements ItemColor {

    private static final int DEFAULT = 0xFFFFFF;

    @Override
    public int getColor(ItemStack stack, int tintIndex) {
        if (tintIndex != 0 || !(stack.getItem() instanceof PikminPelletItem pellet)) {
            return 0xFFFFFF;
        }
        return switch (pellet.getColor().name()) {
            case "RED" -> 0xE53935;
            case "BLUE" -> 0x1E88E5;
            case "YELLOW" -> 0xFDD835;
            case "ROCK" -> 0x424242;
            case "ICE" -> 0x80DEEA;
            case "WHITE" -> 0xF5F5F5;
            case "PURPLE" -> 0xAB47BC;
            case "WING" -> 0xEC407A;
            default -> DEFAULT;
        };
    }
}