package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;

// 画面側で覚えておく、自分の整地の予約など(サーバーの LevelingArea.SyncPacket で届く)。
// 整地の設定タブ(client/LevelingScreen)が使う。届くたびに version が増えるので、画面は作り直す
public final class LevelingClientData {

    private static List<LevelingArea.Area> areas = new ArrayList<>();
    private static int maxSize = LevelingArea.DEFAULT_MAX_SIZE;
    @Nullable
    private static BlockPos chest = null;
    private static boolean toChest = false;
    @Nullable
    private static net.minecraft.resources.ResourceLocation fillBlock = null;
    // 1本目の杭(打ったあと、2本目を打つまで)
    @Nullable
    private static BlockPos firstStake = null;
    // 新しい範囲の高さ
    private static int defaultHeight = LevelingArea.DEFAULT_HEIGHT;
    // 回収役の人数
    private static int collectors = 0;
    private static int version = 0;

    private LevelingClientData() {
    }

    static void set(List<LevelingArea.Area> newAreas, int newMaxSize, @Nullable BlockPos newChest, boolean newToChest,
            @Nullable net.minecraft.resources.ResourceLocation newFillBlock, @Nullable BlockPos newFirstStake,
            int newDefaultHeight, int newCollectors) {
        defaultHeight = newDefaultHeight;
        collectors = newCollectors;
        fillBlock = newFillBlock;
        firstStake = newFirstStake;
        areas = new ArrayList<>(newAreas);
        maxSize = newMaxSize;
        chest = newChest;
        toChest = newToChest;
        version++;
    }

    public static List<LevelingArea.Area> getAreas() {
        return areas;
    }

    public static int getMaxSize() {
        return maxSize;
    }

    @Nullable
    public static BlockPos getChest() {
        return chest;
    }

    public static boolean isToChest() {
        return toChest && chest != null;
    }

    // 埋め立てに使うブロック(自動なら null)
    @Nullable
    public static net.minecraft.resources.ResourceLocation getFillBlock() {
        return fillBlock;
    }

    @Nullable
    public static BlockPos getFirstStake() {
        return firstStake;
    }

    public static int getDefaultHeight() {
        return defaultHeight;
    }

    public static int getCollectors() {
        return collectors;
    }

    public static int getVersion() {
        return version;
    }
}
