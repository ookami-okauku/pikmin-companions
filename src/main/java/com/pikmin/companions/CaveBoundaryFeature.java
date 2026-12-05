package com.pikmin.companions;

import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

// どうくつの端: CaveArea の範囲の外は、壁の厚さぶんを石で埋めて、その外は全部岩盤にする(チャンクごとに1回)
public class CaveBoundaryFeature extends Feature<NoneFeatureConfiguration> {

    public CaveBoundaryFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        int startX = context.origin().getX() & ~15;
        int startZ = context.origin().getZ() & ~15;
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState bedrock = Blocks.BEDROCK.defaultBlockState();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        boolean changed = false;
        for (int x = startX; x < startX + 16; x++) {
            for (int z = startZ; z < startZ + 16; z++) {
                double edge = CaveArea.edgeDistance(x, z);
                if (edge <= 0.0D) {
                    continue;   // どうくつの中
                }
                boolean wall = edge <= CaveArea.WALL_THICKNESS;   // 石の壁(この外は岩盤)
                for (int y = minY; y < maxY; y++) {
                    m.set(x, y, z);
                    BlockState now = level.getBlockState(m);
                    // 壁: 空気と水などの液体を、石にする(水の洞窟で、壁の中に水が残らないように)
                    boolean open = now.isAir() || !now.getFluidState().isEmpty();
                    if (wall ? !open : now.is(Blocks.BEDROCK)) {
                        continue;
                    }
                    level.setBlock(m, wall ? stone : bedrock, Block.UPDATE_CLIENTS);
                    changed = true;
                }
            }
        }
        return changed;
    }
}
