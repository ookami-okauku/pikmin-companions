package com.pikmin.companions.client;

import net.minecraft.Util;

// 画面側で覚えている、フラッシュバーストのクールタイム
public class ClientFlashCooldown {

    private static long endMillis = 0L;
    private static long totalMillis = 1L;

    // クールタイムを始める(1tick = 50ミリ秒)
    public static void start(int ticks) {
        totalMillis = Math.max(1L, ticks * 50L);
        endMillis = Util.getMillis() + totalMillis;
    }

    // 残りの割合(1.0 = 始まったばかり、0.0 = 使える)
    public static float remainingRatio() {
        long left = endMillis - Util.getMillis();
        return left <= 0L ? 0.0F : Math.min(1.0F, left / (float) totalMillis);
    }

    // 残りの秒数(切り上げ)
    public static int remainingSeconds() {
        long left = endMillis - Util.getMillis();
        return left <= 0L ? 0 : (int) ((left + 999L) / 1000L);
    }
}