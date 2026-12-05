package com.pikmin.companions;

import java.util.List;

import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

// 人工の洞窟の、部屋と廊下を作る(チャンクごとに1回、そのチャンクに入る部分だけ)。
// 配置は ArtificialLayout、見た目は ArtificialTheme
public class ArtificialCaveFeature extends Feature<NoneFeatureConfiguration> {

    // ★ふつうの部屋に、宝箱がある確率(0.1 = 10部屋に1つくらい)
    private static final float ROOM_CHEST_CHANCE = 0.1F;
    // 宝箱のランダムを、ほかの飾りのランダムと分けるための数
    private static final int CHEST_SALT = 10;

    private final ArtificialTheme theme;

    public ArtificialCaveFeature(Codec<NoneFeatureConfiguration> codec, ArtificialTheme theme) {
        super(codec);
        this.theme = theme;
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        int minX = context.origin().getX() & ~15;
        int minZ = context.origin().getZ() & ~15;
        int centerX = CaveArea.center(minX);
        int centerZ = CaveArea.center(minZ);
        List<ArtificialLayout.Box> boxes = ArtificialLayout.build(level.getSeed(), centerX, centerZ);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        boolean changed = false;

        // 1. 壁・床・天井(ほかの箱の、中の空間になるところは、あとで空気にする)
        for (ArtificialLayout.Box box : boxes) {
            int x1 = Math.max(box.x1() - 1, minX);
            int x2 = Math.min(box.x2() + 1, minX + 15);
            int z1 = Math.max(box.z1() - 1, minZ);
            int z2 = Math.min(box.z2() + 1, minZ + 15);
            for (int x = x1; x <= x2; x++) {
                for (int z = z1; z <= z2; z++) {
                    for (int y = box.y1() - 1; y <= box.y2() + 1; y++) {
                        BlockState state;
                        if (y == box.y1() - 1) {
                            state = this.theme.floor(x, y, z, box);
                        } else if (y == box.y2() + 1) {
                            state = this.theme.ceiling(x, y, z, box);
                        } else if (box.contains(x, y, z)) {
                            continue;
                        } else {
                            state = this.theme.wall(x, y, z, box);
                        }
                        level.setBlock(m.set(x, y, z), state, Block.UPDATE_CLIENTS);
                        changed = true;
                    }
                }
            }
        }

        // 2. 中の空間を、空気にする(部屋と廊下がつながる)
        for (ArtificialLayout.Box box : boxes) {
            int x1 = Math.max(box.x1(), minX);
            int x2 = Math.min(box.x2(), minX + 15);
            int z1 = Math.max(box.z1(), minZ);
            int z2 = Math.min(box.z2(), minZ + 15);
            for (int x = x1; x <= x2; x++) {
                for (int z = z1; z <= z2; z++) {
                    for (int y = box.y1(); y <= box.y2(); y++) {
                        level.setBlock(m.set(x, y, z), air, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }

        // 3. 部屋と廊下の飾り
        for (ArtificialLayout.Box box : boxes) {
            if (box.x1() - 1 < minX + 16 && box.x2() + 1 >= minX
                    && box.z1() - 1 < minZ + 16 && box.z2() + 1 >= minZ) {
                if (box.room()) {
                    this.theme.decorateRoom(level, box, minX, minZ);
                    // ふつうの部屋(着く部屋・大部屋はのぞく)に、ときどき宝箱。南東のすみの1つ西(どの洞窟の飾りとも、ぶつからない)
                    if (!box.boss() && !ArtificialTheme.isCenterRoom(box)
                            && ArtificialTheme.chance(box.centerX(), CHEST_SALT, box.centerZ(), ROOM_CHEST_CHANCE)) {
                        ArtificialTheme.placeChest(level, minX, minZ, box.x2() - 1, box.y1(), box.z2(),
                                Direction.NORTH, this.theme.lootTable());
                    }
                } else {
                    this.theme.decorateCorridor(level, box, boxes, minX, minZ);
                }
            }
        }

        // 4. 壊す壁(どの廊下にも、WALL_CHANCE で1枚。必ず通る廊下には水晶・電気の壁を置かない)
        CaveType type = CaveType.fromDimension(level.getLevel().dimension());
        for (ArtificialLayout.Box box : boxes) {
            if (!box.room()) {
                this.placeCorridorWall(level, box, boxes, type, minX, minZ);
            }
        }
        return changed;
    }

    // ★廊下に壊す壁がある確率(ユーザーの指定: 少し = 4本に1本くらい)と、廊下の真ん中から壁までの距離
    private static final float WALL_CHANCE = 0.25F;
    private static final int WALL_OFFSET = 3;
    private static final int WALL_SALT = 11;

    // 廊下に壁を1枚(幅3の廊下だけ。幅1のせまい廊下には入らない)。部屋の壁・床にかからない場所を選ぶ
    private void placeCorridorWall(WorldGenLevel level, ArtificialLayout.Box box, List<ArtificialLayout.Box> boxes,
                                   CaveType type, int minX, int minZ) {
        boolean xAxis = box.x2() - box.x1() >= box.z2() - box.z1();
        int width = xAxis ? box.z2() - box.z1() + 1 : box.x2() - box.x1() + 1;
        if (width != (int) BreakableWallEntity.WALL_WIDTH
                || !ArtificialTheme.chance(box.centerX(), WALL_SALT, box.centerZ(), WALL_CHANCE)) {
            return;
        }
        int mid = xAxis ? (box.x1() + box.x2()) / 2 : (box.z1() + box.z2()) / 2;
        int across = xAxis ? box.centerZ() : box.centerX();
        for (int offset : new int[]{WALL_OFFSET, -WALL_OFFSET, 0}) {
            int a = mid + offset;
            boolean free = true;
            for (int w = -1; w <= 1 && free; w++) {
                int x = xAxis ? a : across + w;
                int z = xAxis ? across + w : a;
                free = !ArtificialTheme.inAnyRoomShell(boxes, x, z);
            }
            if (!free) {
                continue;
            }
            long seed = net.minecraft.util.Mth.getSeed(box.centerX(), WALL_SALT, box.centerZ());
            BreakableWallEntity.Kind kind = BreakableWalls.pickKind(type, seed, box.extra());
            Direction facing = xAxis ? Direction.EAST : Direction.SOUTH;   // 廊下の向きに表を向ける(道をふさぐ)
            BreakableWalls.placeWall(level, minX, minZ, kind,
                    xAxis ? a : across, box.y1(), xAxis ? across : a, facing);
            return;
        }
    }
}
