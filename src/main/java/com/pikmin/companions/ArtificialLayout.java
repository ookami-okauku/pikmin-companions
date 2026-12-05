package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.util.RandomSource;

// 人工の洞窟(部屋と廊下)の、配置の決め方。
// 洞窟の真ん中のまわりを、SLOT_SPACING ごとのマス目(SLOT_RANGE*2+1 マス四方)に分けて、マスごとに部屋を1つ作り、
// 部屋どうしを廊下でつなぐ(迷路のように、全部の部屋に行けるようにする)。
// 1か所だけ、3×3マスぶんを1つにまとめた大部屋(ボス部屋)にする。
// 同じ洞窟(世界のシードと、洞窟の真ん中の位置)からは、いつも同じ配置になる
public final class ArtificialLayout {

    // ★部屋と廊下の床の高さ
    public static final int FLOOR_Y = 20;
    // ★マス目の間かく(ブロック)と、真ん中から何マスまでか(4 = 9×9マス)
    private static final int SLOT_SPACING = 18;
    private static final int SLOT_RANGE = 4;
    // ★部屋の大きさ: 真ん中からの半分の幅(3〜6 = 幅7〜13)と、中の高さ(4〜6)
    private static final int ROOM_HALF_MIN = 3;
    private static final int ROOM_HALF_MAX = 6;
    private static final int CENTER_ROOM_HALF_MIN = 4;   // 着く部屋は、少し広め
    private static final int ROOM_HEIGHT_MIN = 4;
    private static final int ROOM_HEIGHT_MAX = 6;
    // ★大部屋(ボス部屋): 真ん中からの半分の幅(20 = 幅41)と、中の高さ。
    // 3×3マスぶん(真ん中のマスから、上下左右に1マス)を使う。まわりの部屋とくっつかないように、半分の幅は 27 まで
    private static final int BOSS_ROOM_HALF = 20;
    private static final int BOSS_ROOM_HEIGHT = 9;
    // ★大部屋を置く場所: 着く部屋(真ん中のマス)から、少なくともこれだけ離れたマス
    private static final int BOSS_ROOM_MIN_SLOT_DISTANCE = 2;
    // ★廊下: 中の高さ、ふつうの半分の幅(1 = 幅3)、せまい廊下(幅1)になる確率
    private static final int CORRIDOR_HEIGHT = 4;   // ★廊下の高さ(ユーザーの指定で3→4。壊す壁(高さ3)の上があいて、壊せるものだと分かる)
    private static final int CORRIDOR_HALF = 1;
    private static final float NARROW_CORRIDOR_CHANCE = 0.25F;
    // ★迷路の道のほかに、ぐるっと回れる道を足す確率(となりの部屋ごと)
    private static final float EXTRA_LINK_CHANCE = 0.2F;
    // 大部屋の場所を決めるランダムを、ほかのランダムと分けるための数(ほかの部屋の配置を変えないように)
    private static final long BOSS_ROOM_SALT = 0x2545F4914F6CDD1DL;

    // 箱の種類: ふつうの部屋・大部屋(ボス部屋)・廊下・回り道の廊下(ここを通らなくても、全部の部屋に行ける)
    public enum Kind {
        ROOM, BOSS_ROOM, CORRIDOR, EXTRA_CORRIDOR
    }

    // 中が空いている箱(x1〜x2, y1〜y2, z1〜z2 は空気になる範囲。まわり1マスが、壁・床・天井)
    public record Box(int x1, int y1, int z1, int x2, int y2, int z2, Kind kind) {
        // 部屋か(大部屋も入る)
        public boolean room() {
            return kind == Kind.ROOM || kind == Kind.BOSS_ROOM;
        }

        // 大部屋(ボス部屋)か
        public boolean boss() {
            return kind == Kind.BOSS_ROOM;
        }

        // 回り道の廊下か
        public boolean extra() {
            return kind == Kind.EXTRA_CORRIDOR;
        }

        public boolean contains(int x, int y, int z) {
            return x >= x1 && x <= x2 && y >= y1 && y <= y2 && z >= z1 && z <= z2;
        }

        // 壁・床・天井まで入れた範囲に、入っているか
        public boolean shellContains(int x, int y, int z) {
            return x >= x1 - 1 && x <= x2 + 1 && y >= y1 - 1 && y <= y2 + 1 && z >= z1 - 1 && z <= z2 + 1;
        }

        public int centerX() {
            return (x1 + x2) / 2;
        }

        public int centerZ() {
            return (z1 + z2) / 2;
        }
    }

    private ArtificialLayout() {
    }

    // 洞窟の真ん中(centerX, centerZ)の、部屋と廊下の一覧
    public static List<Box> build(long worldSeed, int centerX, int centerZ) {
        long seed = worldSeed ^ (centerX * 341873128712L) ^ (centerZ * 132897987541L);
        RandomSource random = RandomSource.create(seed);
        int size = SLOT_RANGE * 2 + 1;
        List<Box> boxes = new ArrayList<>();

        // 大部屋の真ん中のマス(3×3マスが、マス目からはみ出さず、着く部屋のマスを含まない場所)
        RandomSource bossRandom = RandomSource.create(seed ^ BOSS_ROOM_SALT);
        List<int[]> bossSlots = new ArrayList<>();
        for (int i = 1; i < size - 1; i++) {
            for (int j = 1; j < size - 1; j++) {
                if (Math.max(Math.abs(i - SLOT_RANGE), Math.abs(j - SLOT_RANGE)) >= BOSS_ROOM_MIN_SLOT_DISTANCE) {
                    bossSlots.add(new int[]{i, j});
                }
            }
        }
        int[] boss = bossSlots.get(bossRandom.nextInt(bossSlots.size()));

        // 部屋(大部屋の3×3マスのところは、ふつうの部屋を作らない。ランダムの順番は変えないように、大きさは決めておく)
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                boolean center = i == SLOT_RANGE && j == SLOT_RANGE;
                int min = center ? CENTER_ROOM_HALF_MIN : ROOM_HALF_MIN;
                int hw = min + random.nextInt(ROOM_HALF_MAX - min + 1);
                int hd = min + random.nextInt(ROOM_HALF_MAX - min + 1);
                int h = ROOM_HEIGHT_MIN + random.nextInt(ROOM_HEIGHT_MAX - ROOM_HEIGHT_MIN + 1);
                if (inBossArea(boss, i, j)) {
                    continue;
                }
                int x = slotX(centerX, i);
                int z = slotX(centerZ, j);
                boxes.add(new Box(x - hw, FLOOR_Y + 1, z - hd, x + hw, FLOOR_Y + h, z + hd, Kind.ROOM));
            }
        }
        int bx = slotX(centerX, boss[0]);
        int bz = slotX(centerZ, boss[1]);
        boxes.add(new Box(bx - BOSS_ROOM_HALF, FLOOR_Y + 1, bz - BOSS_ROOM_HALF,
                bx + BOSS_ROOM_HALF, FLOOR_Y + BOSS_ROOM_HEIGHT, bz + BOSS_ROOM_HALF, Kind.BOSS_ROOM));

        // 廊下: 真ん中のマスから、迷路のように(深さ優先で)つないでいく
        boolean[][] visited = new boolean[size][size];
        List<int[]> stack = new ArrayList<>();
        stack.add(new int[]{SLOT_RANGE, SLOT_RANGE});
        visited[SLOT_RANGE][SLOT_RANGE] = true;
        boolean[][] linkedEast = new boolean[size][size];
        boolean[][] linkedSouth = new boolean[size][size];
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!stack.isEmpty()) {
            int[] cur = stack.get(stack.size() - 1);
            List<int[]> next = new ArrayList<>();
            for (int[] d : dirs) {
                int ni = cur[0] + d[0];
                int nj = cur[1] + d[1];
                if (ni >= 0 && ni < size && nj >= 0 && nj < size && !visited[ni][nj]) {
                    next.add(new int[]{ni, nj});
                }
            }
            if (next.isEmpty()) {
                stack.remove(stack.size() - 1);
                continue;
            }
            int[] n = next.get(random.nextInt(next.size()));
            markLink(linkedEast, linkedSouth, cur[0], cur[1], n[0], n[1]);
            visited[n[0]][n[1]] = true;
            stack.add(n);
        }
        // ぐるっと回れる道を、少し足す
        boolean[][] extraEast = new boolean[size][size];
        boolean[][] extraSouth = new boolean[size][size];
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                if (i + 1 < size && !linkedEast[i][j] && random.nextFloat() < EXTRA_LINK_CHANCE) {
                    linkedEast[i][j] = true;
                    extraEast[i][j] = true;
                }
                if (j + 1 < size && !linkedSouth[i][j] && random.nextFloat() < EXTRA_LINK_CHANCE) {
                    linkedSouth[i][j] = true;
                    extraSouth[i][j] = true;
                }
            }
        }
        // 廊下の箱(両はしが大部屋の中の廊下は、作らない。大部屋の中は、もともとつながっている)
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                if (linkedEast[i][j]) {
                    Box c = corridor(random, slotX(centerX, i), slotX(centerZ, j), slotX(centerX, i + 1), slotX(centerZ, j), extraEast[i][j]);
                    if (!(inBossArea(boss, i, j) && inBossArea(boss, i + 1, j))) {
                        boxes.add(c);
                    }
                }
                if (linkedSouth[i][j]) {
                    Box c = corridor(random, slotX(centerX, i), slotX(centerZ, j), slotX(centerX, i), slotX(centerZ, j + 1), extraSouth[i][j]);
                    if (!(inBossArea(boss, i, j) && inBossArea(boss, i, j + 1))) {
                        boxes.add(c);
                    }
                }
            }
        }
        return boxes;
    }

    // そのマスが、大部屋の3×3マスに入っているか
    private static boolean inBossArea(int[] boss, int i, int j) {
        return Math.abs(i - boss[0]) <= 1 && Math.abs(j - boss[1]) <= 1;
    }

    private static int slotX(int center, int index) {
        return center + (index - SLOT_RANGE) * SLOT_SPACING;
    }

    private static void markLink(boolean[][] east, boolean[][] south, int i1, int j1, int i2, int j2) {
        if (i1 == i2) {
            south[i1][Math.min(j1, j2)] = true;
        } else {
            east[Math.min(i1, i2)][j1] = true;
        }
    }

    // 2つの部屋の真ん中を結ぶ、まっすぐな廊下
    private static Box corridor(RandomSource random, int ax, int az, int bx, int bz, boolean extra) {
        int half = random.nextFloat() < NARROW_CORRIDOR_CHANCE ? 0 : CORRIDOR_HALF;
        int y1 = FLOOR_Y + 1;
        int y2 = FLOOR_Y + CORRIDOR_HEIGHT;
        Kind kind = extra ? Kind.EXTRA_CORRIDOR : Kind.CORRIDOR;
        if (az == bz) {
            return new Box(Math.min(ax, bx), y1, az - half, Math.max(ax, bx), y2, az + half, kind);
        }
        return new Box(ax - half, y1, Math.min(az, bz), ax + half, y2, Math.max(az, bz), kind);
    }
}
