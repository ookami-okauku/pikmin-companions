package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;

// 画面側で覚えておく、自分の木こりの範囲(サーバーの LumberData.SyncPacket で届く)。client/LumberRenderer・木こりの設定タブが使う
public final class LumberClientData {

    private static List<LumberData.Forest> forests = new ArrayList<>();
    @Nullable
    private static BlockPos firstStake = null;
    // 係のピクミンの数(畑・牧場と同じ順)
    private static int[] workers = new int[0];
    // 回収役の人数(範囲と同じ順)
    private static int[] collectors = new int[0];
    private static int version = 0;

    private LumberClientData() {
    }

    static void set(List<LumberData.Forest> newForests, @Nullable BlockPos newFirstStake, int[] newWorkers, int[] newCollectors) {
        workers = newWorkers;
        collectors = newCollectors;
        forests = new ArrayList<>(newForests);
        firstStake = newFirstStake;
        version++;
    }

    public static List<LumberData.Forest> getForests() {
        return forests;
    }

    @Nullable
    public static BlockPos getFirstStake() {
        return firstStake;
    }

    public static int getWorkers(int index) {
        return index >= 0 && index < workers.length ? workers[index] : 0;
    }

    public static int getCollectors(int index) {
        return index >= 0 && index < collectors.length ? collectors[index] : 0;
    }

    public static int getVersion() {
        return version;
    }
}
