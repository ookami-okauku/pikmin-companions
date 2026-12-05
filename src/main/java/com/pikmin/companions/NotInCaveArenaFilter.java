package com.pikmin.companions;

import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

// 自然の洞窟の飾り(placed_feature/deco/)に付ける、置き方の条件。
// ボスと戦う広場(CaveArena。ふちと、まわり margin ブロックまで)の中には、飾りを置かない(戦いやすくするため)。
// JSON では { "type": "pikmin_companions_mod:not_in_cave_arena", "margin": 12 }
// margin は、飾りの大きさ(広場の外に置いた飾りが、広場の中まではみ出さない距離)
public class NotInCaveArenaFilter extends PlacementFilter {

    // ★margin に書ける最大の数
    private static final int MAX_MARGIN = 64;

    public static final Codec<NotInCaveArenaFilter> CODEC = Codec.intRange(0, MAX_MARGIN)
            .fieldOf("margin").xmap(NotInCaveArenaFilter::new, f -> f.margin).codec();

    private final int margin;

    public NotInCaveArenaFilter(int margin) {
        this.margin = margin;
    }

    @Override
    protected boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos pos) {
        return !CaveArena.isNear(context.getLevel().getSeed(), pos.getX(), pos.getZ(), margin);
    }

    @Override
    public PlacementModifierType<?> type() {
        return ValveBoxes.NOT_IN_CAVE_ARENA.get();
    }
}
