package com.pikmin.companions;

import java.util.stream.Stream;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

// 地上の野生のオニヨンの置き場所(ユーザーの指定: 近くに2つ以上できないように)。
// 世界を spacing×spacing チャンクのます目に分けて、1つのますに1チャンクだけ選ぶ(村などの建物と同じ考え方)。
// 選ぶチャンクは、ますの中の 0〜(spacing - separation - 1) の場所だけなので、
// となりのますのオニヨンとは、いつも separation チャンク(16×separation ブロック)より離れる。
// JSON では { "type": "pikmin_companions_mod:onion_grid", "spacing": 5, "separation": 3 }
public class OnionGridPlacement extends PlacementModifier {

    // ★ます目の乱数の種(ほかのものと選ぶチャンクがそろわないように、決まった数)
    private static final int SALT = 20461;
    // ★spacing に書ける最大の数
    private static final int MAX_SPACING = 64;

    // 注意: RecordCodecBuilder.create のまま使う(xmap などで包むと、JSON の項目を読めなくなり
    // 「Not a JSON object: null」でワールドが作れなくなった)。separation が大きすぎるときは getPositions で直す
    // salt: ます目の乱数の種(書かなければ SALT)。地上・紫・白でちがう数にすると、選ぶチャンクがそろわない
    public static final Codec<OnionGridPlacement> CODEC = RecordCodecBuilder.create(i -> i.group(
                    Codec.intRange(1, MAX_SPACING).fieldOf("spacing").forGetter(p -> p.spacing),
                    Codec.intRange(0, MAX_SPACING - 1).fieldOf("separation").forGetter(p -> p.separation),
                    Codec.INT.optionalFieldOf("salt", SALT).forGetter(p -> p.salt))
            .apply(i, OnionGridPlacement::new));

    private final int spacing;
    private final int separation;
    private final int salt;

    public OnionGridPlacement(int spacing, int separation, int salt) {
        this.spacing = spacing;
        this.separation = separation;
        this.salt = salt;
    }

    @Override
    public Stream<BlockPos> getPositions(PlacementContext context, RandomSource random, BlockPos pos) {
        int chunkX = pos.getX() >> 4;
        int chunkZ = pos.getZ() >> 4;
        int cellX = Math.floorDiv(chunkX, this.spacing);
        int cellZ = Math.floorDiv(chunkZ, this.spacing);
        WorldgenRandom r = new WorldgenRandom(new LegacyRandomSource(0L));
        r.setLargeFeatureWithSalt(context.getLevel().getSeed(), cellX, cellZ, this.salt);
        int range = Math.max(1, this.spacing - this.separation);   // separation が spacing 以上でも壊れないように
        int pickX = cellX * this.spacing + r.nextInt(range);
        int pickZ = cellZ * this.spacing + r.nextInt(range);
        if (pickX != chunkX || pickZ != chunkZ) {
            return Stream.empty();   // このますで選ばれたチャンクではない
        }
        // チャンクの中の場所も、ます目の乱数で決める
        return Stream.of(new BlockPos((chunkX << 4) + r.nextInt(16), pos.getY(), (chunkZ << 4) + r.nextInt(16)));
    }

    @Override
    public PlacementModifierType<?> type() {
        return ValveBoxes.ONION_GRID.get();
    }
}
