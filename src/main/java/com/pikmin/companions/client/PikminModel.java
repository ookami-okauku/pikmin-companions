package com.pikmin.companions.client;

import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.PikminEntity;

import net.minecraft.resources.ResourceLocation;

import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.model.GeoModel;

// 全色共通のモデル。色ごとに、テクスチャ(必須)と、形・アニメーション(任意)を選べる
// 育ち具合(葉・つぼみ・花)で、テクスチャを切り替える
public class PikminModel<T extends PikminEntity> extends GeoModel<T> {

    private final ResourceLocation texture;
    private final ResourceLocation budTexture;
    private final ResourceLocation flowerTexture;
    // 寝ているときの、目を閉じた絵(<色>_pikmin(_bud|_flower)_sleep.png。生活リズム)
    private static final java.util.Set<String> OPEN_EYES_WHEN_SLEEPING = java.util.Set.of("wing", "white", "glow");
    private final ResourceLocation sleepTexture;
    private final ResourceLocation sleepBudTexture;
    private final ResourceLocation sleepFlowerTexture;
    private final ResourceLocation model;
    private final ResourceLocation animation;

    // 赤・青・黄: 形とアニメーションは赤のものを共有し、テクスチャだけ色ごとに変える
    public PikminModel(String color) {
        this(color, "red", "red");
    }

    // color: テクスチャの色名 / shape: 形の名前(geo/○○_pikmin.geo.json) / anim: アニメーションの名前
    public PikminModel(String color, String shape, String anim) {
        this.texture = new ResourceLocation(
                PikminCompanionsMod.MODID, "textures/entity/" + color + "_pikmin.png");
        this.budTexture = new ResourceLocation(
                PikminCompanionsMod.MODID, "textures/entity/" + color + "_pikmin_bud.png");
        this.flowerTexture = new ResourceLocation(
                PikminCompanionsMod.MODID, "textures/entity/" + color + "_pikmin_flower.png");
        // 羽・白・ヒカリは、寝ても起きているときの目のまま(ユーザーの指定。寝る用の絵はない)
        boolean sleepEyes = !OPEN_EYES_WHEN_SLEEPING.contains(color);
        this.sleepTexture = sleepEyes ? new ResourceLocation(
                PikminCompanionsMod.MODID, "textures/entity/" + color + "_pikmin_sleep.png") : this.texture;
        this.sleepBudTexture = sleepEyes ? new ResourceLocation(
                PikminCompanionsMod.MODID, "textures/entity/" + color + "_pikmin_bud_sleep.png") : this.budTexture;
        this.sleepFlowerTexture = sleepEyes ? new ResourceLocation(
                PikminCompanionsMod.MODID, "textures/entity/" + color + "_pikmin_flower_sleep.png") : this.flowerTexture;
        this.model = new ResourceLocation(
                PikminCompanionsMod.MODID, "geo/" + shape + "_pikmin.geo.json");
        this.animation = new ResourceLocation(
                PikminCompanionsMod.MODID, "animations/" + anim + "_pikmin.animation.json");
    }

    @Override
    public ResourceLocation getModelResource(T entity) {
        return this.model;
    }

    @Override
    public ResourceLocation getTextureResource(T entity) {
        if (entity.isEyesClosed()) {
            return switch (entity.getGrowthStage()) {   // 寝ている・昼寝・日なたぼっこのときは目を閉じた絵
                case PikminEntity.STAGE_BUD -> this.sleepBudTexture;
                case PikminEntity.STAGE_FLOWER -> this.sleepFlowerTexture;
                default -> this.sleepTexture;
            };
        }
        return switch (entity.getGrowthStage()) {
            case PikminEntity.STAGE_BUD -> this.budTexture;
            case PikminEntity.STAGE_FLOWER -> this.flowerTexture;
            default -> this.texture;
        };
    }

    @Override
    public ResourceLocation getAnimationResource(T entity) {
        return this.animation;
    }

    // ★アイテムを運んでいる間の、腕の上げかた(度)。180 = 真上(両手でアイテムを頭の上に持ち上げる)
    private static final float CARRY_ARM_DEGREES = 180.0F;

    // アニメーションのあとに、プログラムで腕を動かす(Blockbench のアニメはいらない)。
    // アイテムを運んでいる間は、歩きのアニメの腕の振りを上書きして、両腕を上げたままにする
    @Override
    public void setCustomAnimations(T animatable, long instanceId, AnimationState<T> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        if (SleepRender.applyStretch(this.getAnimationProcessor(), animatable, animationState.getPartialTick())) {
            return;   // 朝、起きてのびをしている(両手を上げる)
        }
        if (SleepRender.applyRelaxArms(this.getAnimationProcessor(), animatable)) {
            return;   // 日なたぼっこ(両手を広げる)
        }
        if (animatable.getCarriedDisplay().isEmpty() || animatable.isLyingDown()) {
            return;   // 寝ている間は、持っていても腕を上げない(アイテムも描かない)
        }
        float rad = (float) Math.toRadians(CARRY_ARM_DEGREES);
        CoreGeoBone left = this.getAnimationProcessor().getBone("left_arm");
        CoreGeoBone right = this.getAnimationProcessor().getBone("right_arm");
        if (left != null) {
            left.setRotX(rad);
            left.setRotY(0.0F);
            left.setRotZ(0.0F);
        }
        if (right != null) {
            right.setRotX(rad);
            right.setRotY(0.0F);
            right.setRotZ(0.0F);
        }
    }
}