package com.pikmin.companions;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.level.Level;

// 黄ピクミン(ジャンプ力が高い・電気ダメージを受けない)
public class YellowPikminEntity extends PikminEntity {

    // ジャンプの強さ(普通のMobは0.42。大きいほど高く跳ぶ)
    private static final float JUMP_POWER = 0.6F;

    public YellowPikminEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.setMaxUpStep(2.0F);   // ★黄だけ、2ブロックの段差を登れる
    }

    @Override
    protected String getPikminName() {
        return "黄ピクミン";
    }

    @Override
    public PikminColor getPikminColor() {
        return PikminColor.YELLOW;
    }

    // つぼみ・花の絵があるので、花になれる
    @Override
    public boolean supportsGrowth() {
        return true;
    }

    // ★ジャンプ力が高い
    @Override
    protected float getJumpPower() {
        return JUMP_POWER;
    }

    // ★投げられたとき、赤・青より高く飛ぶ
    @Override
    public double getThrowHeightMultiplier() {
        return 2.0D;
    }

    // ★雷のダメージを受けない
    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        if (source.is(DamageTypeTags.IS_LIGHTNING)) {
            return true;
        }
        return super.isInvulnerableTo(source);
    }

    // ★雷に打たれても、火がつかず、何も起きない
    @Override
    public void thunderHit(ServerLevel level, LightningBolt lightning) {
        // 何もしない(普通は発火+ダメージ)
    }

    // PikminEntities.java から呼ばれる。今は赤・青と同じステータス
    public static AttributeSupplier.Builder createAttributes() {
        return PikminEntity.createBaseAttributes();
    }
}