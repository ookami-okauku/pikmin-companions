package com.pikmin.companions.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.pikmin.companions.OnionBlockItem;
import com.pikmin.companions.PikminColor;

import net.minecraft.Util;
import net.minecraft.client.color.item.ItemColor;
import net.minecraft.world.item.ItemStack;

// オニヨンのアイテムの色付け。入っている色が、決まった順番で、光りながら流れる
public class OnionItemColor implements ItemColor {

    private static final int WHITE = 0xFFFFFF;

    // 1つの色が、次の色に進むまでの時間(ミリ秒)
    private static final double MS_PER_COLOR = 900.0D;

    // 色が変わるときの、なめらかに混ざる部分の長さ(0.3 = 各色の最後の30%)
    private static final double FADE = 0.3D;

    // 色の順番(黄、白、氷、青、岩、紫、ピンク(羽)、赤)
    private static final List<String> ORDER =
            List.of("yellow", "white", "ice", "blue", "rock", "purple", "wing", "red");

    // 色の付く層: tintIndex 1 = onion_bulb_0、2 = onion_bulb_1、3 = onion_bulb_2
    @Override
    public int getColor(ItemStack stack, int tintIndex) {
        if (tintIndex < 1 || tintIndex > 3) {
            return WHITE;   // 土台などは、色を付けない
        }

        List<PikminColor> colors = new ArrayList<>(OnionBlockItem.readColors(stack));
        if (colors.isEmpty()) {
            return WHITE;
        }
        colors.sort(Comparator.comparingInt(OnionItemColor::orderOf));

        int n = colors.size();
        if (n == 1) {
            return colors.get(0).getOnionRgb();
        }

        // 先頭は bulb_2。bulb_1 は1つ後ろ、bulb_0 は2つ後ろの色(同じ色が、2 → 1 → 0 と流れる)
        int lag = 3 - tintIndex;
        double pos = Util.getMillis() / MS_PER_COLOR - lag;
        pos = ((pos % n) + n) % n;

        int index = (int) pos;
        double frac = pos - index;
        int current = colors.get(index).getOnionRgb();
        int next = colors.get((index + 1) % n).getOnionRgb();

        // 色の最後の部分だけ、次の色になめらかに変わる
        double t = (frac - (1.0D - FADE)) / FADE;
        if (t <= 0.0D) {
            return current;
        }
        return blend(current, next, (float) Math.min(t, 1.0D));
    }

    private static int orderOf(PikminColor color) {
        int i = ORDER.indexOf(color.getId());
        return i < 0 ? ORDER.size() : i;
    }

    // 2つの色を、ratio(0.0〜1.0)の割合で混ぜる
    private static int blend(int from, int to, float ratio) {
        int r = (int) (((from >> 16) & 0xFF) * (1.0F - ratio) + ((to >> 16) & 0xFF) * ratio);
        int g = (int) (((from >> 8) & 0xFF) * (1.0F - ratio) + ((to >> 8) & 0xFF) * ratio);
        int b = (int) ((from & 0xFF) * (1.0F - ratio) + (to & 0xFF) * ratio);
        return (r << 16) | (g << 8) | b;
    }
}