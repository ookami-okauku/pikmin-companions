package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;

// 画面側で覚えておく、自分の倉庫(サーバーの StorageData.SyncPacket で届く)。倉庫の枠を描く client/StorageAreaRenderer が使う
public final class StorageClientData {

    private static List<StorageData.Warehouse> warehouses = new ArrayList<>();
    @Nullable
    private static BlockPos firstStake = null;
    private static int version = 0;
    // つながり: [種類, 範囲の id, 倉庫の id]
    private static List<long[]> links = new ArrayList<>();
    // 倉庫ごとの入れ物の数(サーバーで数えたもの。-1 = 読みこまれていなくて、わからない)
    private static int[] chestCounts = new int[0];

    private StorageClientData() {
    }

    static void set(List<StorageData.Warehouse> newWarehouses, @Nullable BlockPos newFirstStake, List<long[]> newLinks,
                    int[] newChestCounts) {
        warehouses = new ArrayList<>(newWarehouses);
        chestCounts = newChestCounts;
        links = new ArrayList<>(newLinks);
        firstStake = newFirstStake;
        version++;
    }

    public static List<StorageData.Warehouse> getWarehouses() {
        return warehouses;
    }

    @Nullable
    public static BlockPos getFirstStake() {
        return firstStake;
    }

    // その範囲がつながっている倉庫の番号(1から。つながっていなければ 0)。kind = PikminEntity.WORK_*
    public static int warehouseNumber(byte kind, long site) {
        for (long[] l : links) {
            if (l[0] == kind && l[1] == site) {
                for (int i = 0; i < warehouses.size(); i++) {
                    if (warehouses.get(i).id() == l[2]) {
                        return i + 1;
                    }
                }
            }
        }
        return 0;
    }

    // 設定タブの一覧に出す、運ぶ先(「倉庫 2」・前のしくみのチェストなら「チェスト: あり」・なければ「倉庫: なし」)
    public static net.minecraft.network.chat.Component destination(byte kind, long site, boolean legacyChest) {
        int n = warehouseNumber(kind, site);
        if (n > 0) {
            return net.minecraft.network.chat.Component.translatable("gui.pikmin_companions_mod.storage.dest", n);
        }
        return net.minecraft.network.chat.Component.translatable(legacyChest
                ? "gui.pikmin_companions_mod.farm.has_chest" : "gui.pikmin_companions_mod.farm.no_chest");
    }

    public static int getChestCount(int index) {
        return index >= 0 && index < chestCounts.length ? chestCounts[index] : -1;
    }

    // その倉庫につながっている範囲の数
    public static int linkCount(long warehouseId) {
        int n = 0;
        for (long[] l : links) {
            if (l[2] == warehouseId) {
                n++;
            }
        }
        return n;
    }

    public static int getVersion() {
        return version;
    }
}
