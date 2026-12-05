package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

// どうくつの広さの決まり。どうくつの世界を CELL_SIZE ごとの区画に分けて、
// 区画の真ん中から RADIUS までだけが、どうくつ(その外は、石で埋まって行き止まり)
public final class CaveArea {

    // ★区画の大きさ(ふつうの世界の、この大きさの範囲にある入口は、同じどうくつに行く)
    public static final int CELL_SIZE = 384;
    // ★どうくつの半径(真ん中から、この距離まで歩ける)
    public static final int RADIUS = 128;
    // ★端の壁を、まっすぐな円ではなく、でこぼこにする大きさ(ブロック)
    private static final double WALL_WOBBLE = 4.0D;
    // ★端の壁の厚さ(ここより外は岩盤。壁を掘ると、このくらいで岩盤に当たる)
    public static final int WALL_THICKNESS = 10;

    private CaveArea() {
    }

    // その位置がある区画の、真ん中の座標(x でも z でも同じ)
    public static int center(int coord) {
        return Math.floorDiv(coord, CELL_SIZE) * CELL_SIZE + CELL_SIZE / 2;
    }

    // ふつうの世界の入口の位置から、行き先のどうくつ(地下1階)の真ん中(y は使わない)
    public static BlockPos centerOf(int x, int z) {
        return layerCenter(x, z, 1);
    }

    // ---- 階層(地下1階・2階…) ----
    // どうくつの世界の区画を、南北(z)の向きに MAX_LAYERS 個ずつまとめて、1つの入口の、地下1階〜MAX_LAYERS階にする。
    // ふつうの世界の区画 (i, j) の地下 n 階 = どうくつの世界の区画 (i, j * MAX_LAYERS + n - 1)

    // ★1つの入口の、いちばん深い階の数(CaveType.Difficulty の階の数は、これ以下にする)
    public static final int MAX_LAYERS = 5;

    // ふつうの世界の入口の位置(x, z)から、地下 layer 階の真ん中
    public static BlockPos layerCenter(int x, int z, int layer) {
        int cellX = Math.floorDiv(x, CELL_SIZE);
        int cellZ = Math.floorDiv(z, CELL_SIZE) * MAX_LAYERS + (layer - 1);
        return new BlockPos(cellX * CELL_SIZE + CELL_SIZE / 2, 0, cellZ * CELL_SIZE + CELL_SIZE / 2);
    }

    // どうくつの世界の位置が、地下何階か(1〜MAX_LAYERS)
    public static int layerOf(int caveZ) {
        return Math.floorMod(Math.floorDiv(caveZ, CELL_SIZE), MAX_LAYERS) + 1;
    }

    // どうくつの世界の位置から、1つ下の階の真ん中
    public static BlockPos nextLayerCenter(int caveX, int caveZ) {
        return new BlockPos(center(caveX), 0, center(caveZ) + CELL_SIZE);
    }

    // どうくつの世界の位置から、1つ上の階の真ん中
    public static BlockPos prevLayerCenter(int caveX, int caveZ) {
        return new BlockPos(center(caveX), 0, center(caveZ) - CELL_SIZE);
    }

    // どうくつの中(歩ける範囲)か
    public static boolean isInside(int x, int z) {
        return edgeDistance(x, z) <= 0.0D;
    }

    // どうくつの端から、外へどれだけ離れているか(中なら 0 以下)
    public static double edgeDistance(int x, int z) {
        double dx = x - center(x);
        double dz = z - center(z);
        double angle = Math.atan2(dz, dx);
        // 区画ごとに、でこぼこの形を少し変える
        long seed = Mth.getSeed(center(x), 0, center(z));
        double phase = (seed & 1023) / 1023.0D * Math.PI * 2.0D;
        double limit = RADIUS + WALL_WOBBLE * Math.sin(angle * 5.0D + phase)
                + WALL_WOBBLE * 0.5D * Math.sin(angle * 9.0D - phase);
        return Math.sqrt(dx * dx + dz * dz) - limit;
    }
}
