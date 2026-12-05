package com.pikmin.companions;

import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.BlockStateConfiguration;

// 自然の洞窟に、ボスと戦う広場(CaveArena)を掘る(チャンクごとに1回、そのチャンクに入る部分だけ)。
// くぼんだ丸い広場(平らな床・丸い天井)、まわりの平らなふち、ふちから床へおりる階段、まわりの洞窟へつなぐ4本の通路。
// 床のブロックは、洞窟ごとの設定(config の state)
public class CaveArenaFeature extends Feature<BlockStateConfiguration> {

    public CaveArenaFeature(Codec<BlockStateConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<BlockStateConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockState floor = context.config().state;
        int minX = context.origin().getX() & ~15;
        int minZ = context.origin().getZ() & ~15;
        int cellX = CaveArea.center(minX);
        int cellZ = CaveArea.center(minZ);
        BlockPos arena = CaveArena.center(level.getSeed(), cellX, cellZ);
        int outer = CaveArena.RADIUS + CaveArena.RIM_WIDTH;
        int reach = outer + CaveArena.TUNNEL_LENGTH;
        int farthest = reach + MAX_EXTRA_LENGTH + 1;   // 通路がのびても、ここまで
        // このチャンクが、広場と通路から遠ければ、何もしない
        if (minX + 15 < arena.getX() - farthest || minX > arena.getX() + farthest
                || minZ + 15 < arena.getZ() - farthest || minZ > arena.getZ() + farthest) {
            return false;
        }
        Direction stairs = CaveArena.stairDirection(arena, cellX, cellZ);
        CaveType type = CaveType.fromDimension(level.getLevel().dimension());
        BlockState wallBlock = tunnelWallBlock(type);
        // 4本の通路の、長さと、出口の地面の高さ(どのチャンクでも同じ計算になるように、地形の元の形から決める)
        Direction[] dirs = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
        int[] ends = new int[dirs.length];
        int[] targets = new int[dirs.length];
        for (int i = 0; i < dirs.length; i++) {
            int[] plan = planTunnel(level, arena, dirs[i], outer, reach);
            ends[i] = plan[0];
            targets[i] = plan[1];
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        boolean changed = false;
        for (int x = minX; x < minX + 16; x++) {
            for (int z = minZ; z < minZ + 16; z++) {
                if (!CaveArea.isInside(x, z)) {
                    continue;   // どうくつの外(はしの壁)は掘らない
                }
                int dx = x - arena.getX();
                int dz = z - arena.getZ();
                double r = Math.sqrt(dx * dx + dz * dz);
                if (r <= outer) {
                    // 広場とふち: 丸い天井(ふちの外がわは低く、真ん中は高い)
                    double t = r / outer;
                    int ceiling = CaveArena.FLOOR_Y + CaveArena.HEIGHT_EDGE
                            + (int) Math.round((CaveArena.HEIGHT_CENTER - CaveArena.HEIGHT_EDGE) * Math.sqrt(1.0D - t * t));
                    int top = r <= CaveArena.RADIUS ? pitFloor(dx, dz, stairs) : CaveArena.RIM_Y;
                    fillFloor(level, m, x, z, CaveArena.FLOOR_Y - CaveArena.FLOOR_DEPTH, top, floor);
                    for (int y = top + 1; y <= ceiling; y++) {
                        level.setBlock(m.set(x, y, z), air, Block.UPDATE_CLIENTS);
                    }
                    // 丸い天井の上は、SEAL_TOP までふさぐ(上の洞窟から入れないように。空いているところだけ)
                    for (int y = ceiling + 1; y <= SEAL_TOP; y++) {
                        setIfOpen(level, m.set(x, y, z), wallBlock);
                    }
                    changed = true;
                    continue;
                }
                // 広場のまわり(ふちの外がわ RING_THICKNESS): 床の下から天井の高さまで壁でふさぐ(ユーザーの指定。
                // まわりの洞窟から、通路を通らずに入れないように)。通路の中は、このあと通路のところで掘りなおす
                if (r <= outer + RING_THICKNESS) {
                    for (int y = CaveArena.FLOOR_Y - CaveArena.FLOOR_DEPTH; y <= SEAL_TOP; y++) {
                        setIfOpen(level, m.set(x, y, z), wallBlock);
                    }
                    changed = true;
                }
                // 通路(東西南北)。まわりの壁・天井もつける
                for (int i = 0; i < dirs.length; i++) {
                    Direction d = dirs[i];
                    int along = dx * d.getStepX() + dz * d.getStepZ();
                    int across = d.getAxis() == Direction.Axis.X ? dz : dx;
                    if (along <= 0 || Math.abs(across) > CaveArena.TUNNEL_HALF + 1 || along > ends[i]) {
                        continue;
                    }
                    int top = tunnelFloor(along, outer, targets[i]);
                    int ceiling = top + CaveArena.TUNNEL_HEIGHT;
                    if (Math.abs(across) <= CaveArena.TUNNEL_HALF) {
                        // 通路の中: 地面(下が空いていたら埋める)・中の空気・天井
                        fillFloor(level, m, x, z, top - CaveArena.FLOOR_DEPTH, top, floor);
                        for (int y = top + 1; y <= ceiling; y++) {
                            level.setBlock(m.set(x, y, z), air, Block.UPDATE_CLIENTS);
                        }
                        setIfOpen(level, m.set(x, ceiling + 1, z), wallBlock);
                    } else {
                        // 通路の横: 壁(まわりの洞窟から、壊す壁をよけて入れないように。ユーザーの指定)
                        for (int y = top - CaveArena.FLOOR_DEPTH; y <= ceiling + 1; y++) {
                            setIfOpen(level, m.set(x, y, z), wallBlock);
                        }
                    }
                    changed = true;
                }
            }
        }

        // 4本の通路を、壊す壁で全部ふさぐ(ユーザーの指定)。水晶の壁も、洞窟の表のとおり置く(ユーザーの指定 B:
        // 岩ピクミンかバクダン岩がないと入れないことがある)。自然の洞窟には電気の壁は出ない(weights が 0)
        int dist = outer + WALL_DISTANCE_IN_TUNNEL;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int wx = arena.getX() + d.getStepX() * dist;
            int wz = arena.getZ() + d.getStepZ() * dist;
            if (!CaveArea.isInside(wx, wz)) {
                continue;
            }
            long seed = net.minecraft.util.Mth.getSeed(wx, WALL_SALT, wz);
            BreakableWalls.placeWall(level, minX, minZ, BreakableWalls.pickKind(type, seed, true),
                    wx, CaveArena.RIM_Y + 1, wz, d);
            changed = true;
        }
        return changed;
    }

    // ★通路の壁の位置(ふちの外がわから、通路を何ブロック進んだところ。通路の長さは CaveArena.TUNNEL_LENGTH)
    // (ユーザーの指定: 階段に近すぎたので広場がわへ。バクダン岩を投げやすいように、階段から離す。前は 10)
    private static final int WALL_DISTANCE_IN_TUNNEL = 4;
    // ★階段が始まる位置(ふちの外がわから、通路を何ブロック進んだところ。前は壁のすぐ先の 12)
    private static final int RAMP_START_IN_TUNNEL = 12;
    // ★広場のまわりを囲む壁の厚さ(ふちの外がわから)と、囲む高さ(広場の床からの、丸い天井のいちばん高いところ +1 まで)
    private static final int RING_THICKNESS = 2;
    private static final int SEAL_TOP = CaveArena.FLOOR_Y + CaveArena.HEIGHT_CENTER + 1;
    private static final int WALL_SALT = 12;

    // ★通路の出口を、まわりの洞窟の地面にそろえるための数:
    // 通路をのばせる長さ・上り下りできる高さ・出口の地面を見る場所(通路の先から何ブロック)・地面の上にいる空気の高さ・計算のやり直し回数
    private static final int MAX_EXTRA_LENGTH = 24;
    private static final int MAX_RAMP = 24;
    private static final int SAMPLE_GAP = 2;
    private static final int OPEN_ABOVE = 3;
    private static final int PLAN_TRIES = 3;

    // 通路の地面の高さ: 壊す壁のところまでは、ふちと同じ高さ。そこから先は、1ブロック進むごとに1段ずつ、出口の地面の高さへ
    // (ユーザーの指定: 崖にしないで、ブロックを置かなくても登れる階段にする)
    private static int tunnelFloor(int along, int outer, int target) {
        int rampStart = outer + RAMP_START_IN_TUNNEL;
        if (along < rampStart) {
            return CaveArena.RIM_Y;
        }
        int steps = along - rampStart + 1;
        int dy = target - CaveArena.RIM_Y;
        return CaveArena.RIM_Y + Integer.signum(dy) * Math.min(Math.abs(dy), steps);
    }

    // 通路の長さ(広場の真ん中から)と、出口の地面の高さを決める。
    // 出口の先の地面を、地形の元の形(getBaseColumn。どのチャンクから計算しても同じ)で探し、
    // 階段がそこまで届くように、必要なら通路をのばす
    private static int[] planTunnel(WorldGenLevel level, BlockPos arena, Direction d, int outer, int reach) {
        int end = reach;
        int target = CaveArena.RIM_Y;
        int rampStart = outer + RAMP_START_IN_TUNNEL;
        for (int t = 0; t < PLAN_TRIES; t++) {
            int sx = arena.getX() + d.getStepX() * (end + SAMPLE_GAP);
            int sz = arena.getZ() + d.getStepZ() * (end + SAMPLE_GAP);
            if (!CaveArea.isInside(sx, sz)) {
                break;
            }
            Integer ground = findGround(level, sx, sz);
            target = ground == null ? CaveArena.RIM_Y
                    : Math.max(CaveArena.RIM_Y - MAX_RAMP, Math.min(CaveArena.RIM_Y + MAX_RAMP, ground));
            int need = rampStart + Math.abs(target - CaveArena.RIM_Y);
            int newEnd = Math.min(reach + MAX_EXTRA_LENGTH, Math.max(reach, need + 1));
            if (newEnd == end) {
                break;
            }
            end = newEnd;
        }
        return new int[]{end, target};
    }

    // その列の、元の地形での地面(上に OPEN_ABOVE ぶんの空気か水がある、かたいブロック)のうち、ふちの高さにいちばん近いもの
    @javax.annotation.Nullable
    private static Integer findGround(WorldGenLevel level, int x, int z) {
        net.minecraft.server.level.ServerChunkCache chunks = level.getLevel().getChunkSource();
        net.minecraft.world.level.NoiseColumn column =
                chunks.getGenerator().getBaseColumn(x, z, level, chunks.randomState());
        Integer best = null;
        for (int y = level.getMinBuildHeight() + 1; y < level.getMaxBuildHeight() - OPEN_ABOVE; y++) {
            if (!isSolid(column.getBlock(y))) {
                continue;
            }
            boolean open = true;
            for (int k = 1; k <= OPEN_ABOVE && open; k++) {
                BlockState above = column.getBlock(y + k);
                open = above.isAir() || above.is(Blocks.WATER);
            }
            if (open && (best == null || Math.abs(y - CaveArena.RIM_Y) < Math.abs(best - CaveArena.RIM_Y))) {
                best = y;
            }
        }
        return best;
    }

    private static boolean isSolid(BlockState state) {
        return !state.isAir() && state.getFluidState().isEmpty();
    }

    // 地面と、その下(空いていたり、水や溶岩があったりしても、地面が抜けないように埋める)
    private static void fillFloor(WorldGenLevel level, BlockPos.MutableBlockPos m, int x, int z, int from, int top,
                                  BlockState floor) {
        for (int y = from; y <= top; y++) {
            m.set(x, y, z);
            BlockState now = level.getBlockState(m);
            if (y == top || now.isAir() || !now.getFluidState().isEmpty()) {
                level.setBlock(m, floor, Block.UPDATE_CLIENTS);
            }
        }
    }

    // 空いている(空気・水・溶岩)ところだけ、ブロックを置く(もとの岩はそのまま)
    private static void setIfOpen(WorldGenLevel level, BlockPos.MutableBlockPos m, BlockState state) {
        if (!isSolid(level.getBlockState(m))) {
            level.setBlock(m, state, Block.UPDATE_CLIENTS);
        }
    }

    // ★通路のまわりの壁・天井のブロック(洞窟の種類ごと。洞窟の壁に合わせる)
    private static BlockState tunnelWallBlock(@javax.annotation.Nullable CaveType type) {
        if (type == null) {
            return Blocks.STONE.defaultBlockState();
        }
        switch (type) {
            case SOIL:  return Blocks.DIRT.defaultBlockState();
            case MUD:   return Blocks.MUD_BRICKS.defaultBlockState();
            case WATER: return Blocks.PRISMARINE.defaultBlockState();
            case ICE:   return Blocks.PACKED_ICE.defaultBlockState();
            case LAVA:  return Blocks.BASALT.defaultBlockState();
            default:    return Blocks.STONE.defaultBlockState();
        }
    }

    // くぼみの中の地面の高さ(ふつうは広場の床。階段のところは、ふちから1段ずつ下がる)
    private static int pitFloor(int dx, int dz, Direction stairs) {
        int along = dx * stairs.getStepX() + dz * stairs.getStepZ();   // 階段の向きへの距離
        int across = stairs.getAxis() == Direction.Axis.X ? dz : dx;   // 階段の幅の向きの位置
        int stairStart = CaveArena.RADIUS - CaveArena.PIT_DEPTH * CaveArena.STAIR_STEP;
        if (Math.abs(across) <= CaveArena.STAIR_HALF && along > stairStart) {
            int step = (CaveArena.RADIUS - along) / CaveArena.STAIR_STEP + 1;   // 何段目か(ふちに近いほうが1段目)
            return Math.max(CaveArena.RIM_Y - step, CaveArena.FLOOR_Y);
        }
        return CaveArena.FLOOR_Y;
    }
}
