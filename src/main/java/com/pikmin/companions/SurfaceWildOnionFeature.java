package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

// 地上の野生のオニヨンを1つ置く(全部の色で1つの置き方。近くに2つできないように、場所は OnionGridPlacement で決める)。
// 色は、その場所のバイオームで決まる: タグ tags/worldgen/biome/has_wild_onion_<色>.json に入っている色の中から1つ。
// 2つ以上の色が出るバイオーム(平原・サバンナなど)では、ランダムにどれか
public class SurfaceWildOnionFeature extends Feature<NoneFeatureConfiguration> {

    // 地上に出る色(紫・白は地下なので、別の置き方 placed_feature/wild_onion_purple・white)
    private static final PikminColor[] SURFACE_COLORS = {
            PikminColor.RED, PikminColor.YELLOW, PikminColor.BLUE,
            PikminColor.ROCK, PikminColor.WING, PikminColor.ICE};

    public SurfaceWildOnionFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    private static TagKey<Biome> tagOf(PikminColor color) {
        return TagKey.create(Registries.BIOME,
                new ResourceLocation(PikminCompanionsMod.MODID, "has_wild_onion_" + color.getId()));
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos pos = context.origin();
        Holder<Biome> biome = level.getBiome(pos);
        List<PikminColor> colors = new ArrayList<>();
        for (PikminColor c : SURFACE_COLORS) {
            if (biome.is(tagOf(c))) {
                colors.add(c);
            }
        }
        if (colors.isEmpty()) {
            return false;
        }
        PikminColor color = colors.get(context.random().nextInt(colors.size()));
        return level.setBlock(pos, WildOnions.WILD.get(color).get().defaultBlockState(), 2);
    }
}
