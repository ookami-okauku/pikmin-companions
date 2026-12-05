package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;

// 自然の洞窟の「ボスと戦う広場」(人工の洞窟の大部屋にあたる)。どうくつの区画(=1つの階)ごとに1つ。
// まわりの地面(ふち)より PIT_DEPTH ブロック低い、くぼんだ丸い広場。落ちたら、ブロックを置かないと登れない。
// どうくつの真ん中(着く場所)がわに、ふちから広場の床へおりる階段がある。
// 場所は、世界のシードと区画の真ん中で決まる(地形を作る CaveArenaFeature と、ボックスを置く CaveTravel の両方で使う)
public final class CaveArena {

    // ★広場の半径(20 = 直径およそ40ブロック)と、まわりの平らな「ふち」の幅
    public static final int RADIUS = 20;
    public static final int RIM_WIDTH = 4;
    // ★広場の床の高さ(床のブロックの高さ)と、ふちからの深さ(落ちたら登れない高さ。3〜5くらい)
    public static final int FLOOR_Y = 18;
    public static final int PIT_DEPTH = 4;
    // ふちの地面の高さ(水・溶岩・泥の洞窟の水面より上にする。水がくぼみに流れこまないように)
    public static final int RIM_Y = FLOOR_Y + PIT_DEPTH;
    // ★天井の高さ(広場の床から): ふちの外がわと、真ん中(丸い天井になる)
    public static final int HEIGHT_EDGE = PIT_DEPTH + 5;
    public static final int HEIGHT_CENTER = PIT_DEPTH + 11;
    // ★床の下を、この厚さまで埋める(下が空いていても、床が抜けないように)
    public static final int FLOOR_DEPTH = 3;
    // ★広場の真ん中の、どうくつの真ん中からの距離(着く場所と、はしの壁から離す)
    private static final int MIN_DISTANCE = 50;
    private static final int MAX_DISTANCE = 70;
    // ★ふちから外へのびる、4本の通路(まわりの洞窟とつなぐ): 長さ・半分の幅(1 = 幅3)・中の高さ
    public static final int TUNNEL_LENGTH = 20;
    public static final int TUNNEL_HALF = 1;
    // (中の高さはユーザーの指定で 4 → 6: 階段をオッチンに乗って速く降りると、乗った人の頭が、先の低い段の天井に入って窒息した)
    public static final int TUNNEL_HEIGHT = 6;
    // ★階段: 半分の幅(1 = 幅3)と、1段の奥行き
    public static final int STAIR_HALF = 1;
    public static final int STAIR_STEP = 2;
    // ★下への穴・いちばん深い階の帰りのボックスを置く「すみ」: 広場のはしから内がわへの距離
    private static final int CORNER_INSET = 5;
    // 広場の場所のランダムを、ほかのランダムと分けるための数
    private static final long SALT = 0x9E3779B97F4A7C15L;

    private CaveArena() {
    }

    // 区画の真ん中(cellCenterX, cellCenterZ)の階の、広場の真ん中(y は広場の床の高さ)
    public static BlockPos center(long worldSeed, int cellCenterX, int cellCenterZ) {
        RandomSource random = RandomSource.create(worldSeed ^ SALT ^ BlockPos.asLong(cellCenterX, 0, cellCenterZ));
        double angle = random.nextDouble() * Math.PI * 2.0D;
        int dist = MIN_DISTANCE + random.nextInt(MAX_DISTANCE - MIN_DISTANCE + 1);
        return new BlockPos(cellCenterX + (int) Math.round(Math.cos(angle) * dist), FLOOR_Y,
                cellCenterZ + (int) Math.round(Math.sin(angle) * dist));
    }

    // 階段のある向き(広場の真ん中から見て、どうくつの真ん中に近い、東西南北のどれか)
    public static Direction stairDirection(BlockPos arena, int cellCenterX, int cellCenterZ) {
        int dx = cellCenterX - arena.getX();
        int dz = cellCenterZ - arena.getZ();
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0 ? Direction.EAST : Direction.WEST;
        }
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    // 広場の「すみ」(階段の反対がわの、はしの近く)の、ボックスを置く位置(2×2の北西のすみ、広場の床の上)
    public static BlockPos cornerBox(long worldSeed, int cellCenterX, int cellCenterZ) {
        BlockPos arena = center(worldSeed, cellCenterX, cellCenterZ);
        Direction away = stairDirection(arena, cellCenterX, cellCenterZ).getOpposite();
        int dist = RADIUS - CORNER_INSET;
        return new BlockPos(arena.getX() + away.getStepX() * dist, FLOOR_Y + 1, arena.getZ() + away.getStepZ() * dist);
    }

    // (x, z) が、その階の広場(ふちと、まわり margin ブロックまで)の中か
    public static boolean isNear(long worldSeed, int x, int z, int margin) {
        BlockPos c = center(worldSeed, CaveArea.center(x), CaveArea.center(z));
        double dx = x - c.getX();
        double dz = z - c.getZ();
        double r = RADIUS + RIM_WIDTH + margin;
        return dx * dx + dz * dz <= r * r;
    }
}
