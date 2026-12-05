package com.pikmin.companions;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

// 画面側で覚えておく、自分の拠点(サーバーの HomeBase.SyncPacket で届く)。client/HomeAreaRenderer・拠点の設定タブが使う
public final class HomeClientData {

    @Nullable
    private static HomeBase.Base base = null;
    @Nullable
    private static BlockPos firstStake = null;
    private static int residents = 0;
    private static int workers = 0;
    private static int version = 0;

    private HomeClientData() {
    }

    static void set(@Nullable HomeBase.Base newBase, @Nullable BlockPos newFirstStake, int newResidents, int newWorkers) {
        base = newBase;
        firstStake = newFirstStake;
        residents = newResidents;
        workers = newWorkers;
        version++;
    }

    @Nullable
    public static HomeBase.Base getBase() {
        return base;
    }

    @Nullable
    public static BlockPos getFirstStake() {
        return firstStake;
    }

    public static int getResidents() {
        return residents;
    }

    public static int getWorkers() {
        return workers;
    }

    public static int getVersion() {
        return version;
    }

    // 範囲が拠点の外で止まっているときに、名前のうしろにつける文字(動いていれば空)
    public static Component stoppedSuffix(int minX, int minZ, int maxX, int maxZ) {
        return base != null && base.containsArea(minX, minZ, maxX, maxZ) ? Component.empty()
                : Component.translatable("gui.pikmin_companions_mod.home.stopped");
    }
}
