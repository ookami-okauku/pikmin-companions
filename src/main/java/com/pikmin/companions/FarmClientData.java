package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;

// 画面側で覚えておく、自分の畑(サーバーの FarmArea.SyncPacket で届く)。畑の枠を描く client/FarmAreaRenderer が使う
public final class FarmClientData {

    private static List<FarmArea.Farm> farms = new ArrayList<>();
    @Nullable
    private static BlockPos firstStake = null;
    // 係のピクミンの数(畑・牧場と同じ順)
    private static int[] workers = new int[0];
    private static int version = 0;

    private FarmClientData() {
    }

    static void set(List<FarmArea.Farm> newFarms, @Nullable BlockPos newFirstStake, int[] newWorkers) {
        workers = newWorkers;
        farms = new ArrayList<>(newFarms);
        firstStake = newFirstStake;
        version++;
    }

    public static List<FarmArea.Farm> getFarms() {
        return farms;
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
