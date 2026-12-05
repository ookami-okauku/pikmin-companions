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
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

// 世界に、仕切弁ボックスを自然に作る(地面の上に置く)。
// どれくらい出るかは data/pikmin_companions_mod/worldgen/placed_feature/valve_box.json の chance
public class ValveBoxFeature extends Feature<NoneFeatureConfiguration> {

    // ★粉雪を雪ブロックに変える範囲: ボックスのまわり何マスまでか(横)と、地面から何マス下までか
    private static final int POWDER_SNOW_RING = 1;
    private static final int POWDER_SNOW_DEPTH = 8;

    public ValveBoxFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos main = context.origin();   // 地面のすぐ上(ここにボックスを置く)

        // 2×2の地面が平らで、上が空いているところだけに作る(水の上・坂・木の根元には作らない)。
        // 粉雪の地面にも作る(あとで、雪ブロックに変える)
        for (ValveBoxPart part : ValveBoxPart.values()) {
            BlockPos ground = main.offset(part.dx, -1, part.dz);   // ボックスの下の地面
            BlockState state = level.getBlockState(ground);
            boolean solidGround = state.is(Blocks.POWDER_SNOW)
                    || state.isFaceSturdy(level, ground, Direction.UP);
            if (!solidGround
                    || !state.getFluidState().isEmpty()
                    || state.hasBlockEntity()
                    || !level.getBlockState(ground.above()).isAir()
                    || !level.getBlockState(ground.above(2)).isAir()
                    || !level.getBlockState(ground.above(3)).isAir()) {   // ボックスの上にも、立てる空き
                return false;
            }
        }
        ValveBoxBlock.placeWhole(level, main, false);
        clearPartBlockEntityMarks(level, main);
        replacePowderSnow(level, main);
        return true;
    }

    // 世界を作るとき、マイクラは「中身(ブロックエンティティ)を持つブロック」のマスすべてに、仮の中身の印(DUMMY)をつける。
    // 中身を持つのは MAIN だけなので、のこりの3マスの印を消す
    // (消さないと、チャンクを読みこむときに「Tried to load a block entity ... but failed」の注意が出ていた)
    private static void clearPartBlockEntityMarks(WorldGenLevel level, BlockPos main) {
        for (ValveBoxPart part : ValveBoxPart.values()) {
            if (part != ValveBoxPart.MAIN) {
                BlockPos p = main.offset(part.dx, 0, part.dz);
                level.getChunk(p).removeBlockEntity(p);
            }
        }
    }

    // ボックスの下と、まわりの粉雪を、雪ブロックにする(プレイヤー・ピクミン・オッチンが、はまらないように)
    private static void replacePowderSnow(WorldGenLevel level, BlockPos main) {
        BlockState snow = Blocks.SNOW_BLOCK.defaultBlockState();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -POWDER_SNOW_RING; dx <= 1 + POWDER_SNOW_RING; dx++) {
            for (int dz = -POWDER_SNOW_RING; dz <= 1 + POWDER_SNOW_RING; dz++) {
                for (int dy = 0; dy >= -POWDER_SNOW_DEPTH; dy--) {
                    m.set(main.getX() + dx, main.getY() + dy, main.getZ() + dz);
                    if (level.getBlockState(m).is(Blocks.POWDER_SNOW)) {
                        level.setBlock(m, snow, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }
}
