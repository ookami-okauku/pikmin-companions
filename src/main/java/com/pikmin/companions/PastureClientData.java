package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;

// 画面側で覚えておく、自分の牧場(サーバーの PastureArea.SyncPacket で届く)。牧場の枠を描く client/PastureAreaRenderer・家畜の設定タブが使う
public final class PastureClientData {

    private static List<PastureArea.Pasture> pastures = new ArrayList<>();
    @Nullable
    private static BlockPos firstStake = null;
    // 係のピクミンの数(畑・牧場と同じ順)
    private static int[] workers = new int[0];
    private static int version = 0;

    private PastureClientData() {
    }

    static void set(List<PastureArea.Pasture> newPastures, @Nullable BlockPos newFirstStake, int[] newWorkers) {
        workers = newWorkers;
        pastures = new ArrayList<>(newPastures);
        firstStake = newFirstStake;
        version++;
    }

    public static List<PastureArea.Pasture> getPastures() {
        return pastures;
    }

    @Nullable
    public static BlockPos getFirstStake() {
        return firstStake;
    }

    public static int getWorkers(int index) {
        return index >= 0 && index < workers.length ? workers[index] : 0;
    }

    public static int getVersion() {
        return version;
    }
}
