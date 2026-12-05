package com.pikmin.companions;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;

// 赤ピクミン(炎・溶岩に強い)
public class RedPikminEntity extends PikminEntity {

    public RedPikminEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);

        // ★溶岩や炎のそばを「危険な場所」として避けないようにする(0 = 普通の地面と同じ)
        this.setPathfindingMalus(BlockPathTypes.LAVA, 0.0F);
        this.setPathfindingMalus(BlockPathTypes.DAMAGE_FIRE, 0.0F);
        this.setPathfindingMalus(BlockPathTypes.DANGER_FIRE, 0.0F);
    }

    @Override
    protected String getPikminName() {
        return "赤ピクミン";
    }

    @Override
    public PikminColor getPikminColor() {
        return PikminColor.RED;
    }

    // つぼみ・花の絵があるので、花になれる
    @Override
    public boolean supportsGrowth() {
        return true;
    }

    // ★炎・溶岩に強い: 火がつかず、火系のダメージを受けない
    @Override
    public boolean fireImmune() {
        return true;
    }

    // PikminEntities.java から呼ばれる。今までと同じステータス
    public static AttributeSupplier.Builder createAttributes() {
        return PikminEntity.createBaseAttributes()
                .add(Attributes.ATTACK_DAMAGE, 1.5D);
    }
}