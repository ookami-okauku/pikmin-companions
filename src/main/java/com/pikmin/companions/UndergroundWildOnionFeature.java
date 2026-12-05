package com.pikmin.companions;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;

// 地下の野生のオニヨン(紫・白)を、1つのチャンクに多くて1つ置く(ユーザーの指定: 近くに固まって出ないように)。
// どのチャンクに置くかは OnionGridPlacement(ます目に1つ)。チャンクの中で tries 回、洞窟の床を探し、
// 見つかったら1つだけ置いて終わる。
// JSON(configured_feature)では { "state": {...}, "min_y": -60, "max_y": -5, "tries": 16 }
public class UndergroundWildOnionFeature extends Feature<UndergroundWildOnionFeature.Config> {

    // ★床を探すとき、下へ何ブロックまで見るか
    private static final int SCAN_DOWN = 24;

    public record Config(BlockState state, int minY, int maxY, int tries) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(i -> i.group(
                        BlockState.CODEC.fieldOf("state").forGetter(Config::state),
                        Codec.INT.fieldOf("min_y").forGetter(Config::minY),
                        Codec.INT.fieldOf("max_y").forGetter(Config::maxY),
                        Codec.intRange(1, 256).fieldOf("tries").forGetter(Config::tries))
                .apply(i, Config::new));
    }

    public UndergroundWildOnionFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        Config c = context.config();
        int baseX = context.origin().getX() & ~15;   // そのチャンクの中だけで探す
        int baseZ = context.origin().getZ() & ~15;
        int minY = Math.max(c.minY(), level.getMinBuildHeight() + 1);
        int maxY = Math.min(c.maxY(), level.getMaxBuildHeight() - 2);
        if (maxY < minY) {
            return false;
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int t = 0; t < c.tries(); t++) {
            int x = baseX + random.nextInt(16);
            int z = baseZ + random.nextInt(16);
            int y = minY + random.nextInt(maxY - minY + 1);
            m.set(x, y, z);
            if (!isAir(level.getBlockState(m))) {
                continue;   // 岩・水・溶岩の中は失敗
            }
            // 空気の中を下へ、床まで
            int steps = 0;
            while (steps < SCAN_DOWN && m.getY() > minY - SCAN_DOWN && isAir(level.getBlockState(m.below()))) {
                m.move(0, -1, 0);
                steps++;
            }
            if (isGround(level.getBlockState(m.below())) && isAir(level.getBlockState(m))) {
                level.setBlock(m, c.state(), 2);
                return true;   // 1つ置いたら終わり
            }
        }
        return false;
    }

    private static boolean isAir(BlockState s) {
        return s.is(Blocks.AIR) || s.is(Blocks.CAVE_AIR);
    }

    // 下の地面(地上の野生のオニヨンと同じ: 土・砂・石・砂利・雪ブロック)
    private static boolean isGround(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.BASE_STONE_OVERWORLD)
                || s.is(Blocks.GRAVEL) || s.is(Blocks.SNOW_BLOCK);
    }
}
