package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pikmin.companions.BreakableWallEntity;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

// 電気の壁(電気柵)の見た目。ユーザー作の geo/electric_fence・animations/electric_fence・textures/entity/electric_fence*.png。
// 体力がへるほど傷の絵(damage1 → damage2 → damage3)に変わる。ランプは electric_fence_glow.png で光る(壊れたら光らない)。
// 当たったときの赤い色・倒れるときの回転は使わない(damage・destroy のアニメがあるため)
public class ElectricFenceRenderer extends GeoEntityRenderer<BreakableWallEntity> {

    private static final String MOD = PikminCompanionsMod.MODID;
    private static final ResourceLocation GEO = new ResourceLocation(MOD, "geo/electric_fence.geo.json");
    private static final ResourceLocation ANIM = new ResourceLocation(MOD, "animations/electric_fence.animation.json");
    // 体力が多い順の絵: ふつう・傷1・傷2・傷3
    private static final ResourceLocation[] TEXTURES = {
            new ResourceLocation(MOD, "textures/entity/electric_fence.png"),
            new ResourceLocation(MOD, "textures/entity/electric_fence_damage1.png"),
            new ResourceLocation(MOD, "textures/entity/electric_fence_damage2.png"),
            new ResourceLocation(MOD, "textures/entity/electric_fence_damage3.png")};
    private static final ResourceLocation GLOW = new ResourceLocation(MOD, "textures/entity/electric_fence_glow.png");
    // ★傷の絵に変わる体力の割合(これより少ないと、次の絵): 75%・50%・25%
    private static final float[] DAMAGE_STEPS = {0.75F, 0.5F, 0.25F};

    public ElectricFenceRenderer(EntityRendererProvider.Context context) {
        super(context, new Model());
        this.shadowRadius = 0.0F;
        this.addRenderLayer(new GlowLayer(this));
    }

    // 体力の割合から、絵を選ぶ
    static ResourceLocation textureFor(BreakableWallEntity wall) {
        float ratio = wall.getMaxHealth() <= 0.0F ? 0.0F : wall.getHealth() / wall.getMaxHealth();
        int i = 0;
        while (i < DAMAGE_STEPS.length && ratio < DAMAGE_STEPS[i]) {
            i++;
        }
        return TEXTURES[i];
    }

    // 倒れるときに回さない(destroy のアニメで壊れる)
    @Override
    protected float getDeathMaxRotation(BreakableWallEntity animatable) {
        return 0.0F;
    }

    // 当たったときに赤くしない(damage のアニメと傷の絵で見せる)
    @Override
    public int getPackedOverlay(BreakableWallEntity animatable, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }

    @Override
    public int getPackedOverlay(BreakableWallEntity animatable, float u) {
        return OverlayTexture.NO_OVERLAY;
    }

    private static class Model extends GeoModel<BreakableWallEntity> {
        @Override
        public ResourceLocation getModelResource(BreakableWallEntity animatable) {
            return GEO;
        }

        @Override
        public ResourceLocation getTextureResource(BreakableWallEntity animatable) {
            return textureFor(animatable);
        }

        @Override
        public ResourceLocation getAnimationResource(BreakableWallEntity animatable) {
            return ANIM;
        }
    }

    // ランプが光る(暗い洞窟でも見える)。壊れたら(電気が止まって)光らない
    private static class GlowLayer extends GeoRenderLayer<BreakableWallEntity> {
        GlowLayer(GeoRenderer<BreakableWallEntity> renderer) {
            super(renderer);
        }

        @Override
        public void render(PoseStack poseStack, BreakableWallEntity animatable, BakedGeoModel bakedModel,
                           RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                           float partialTick, int packedLight, int packedOverlay) {
            if (animatable.isDeadOrDying()) {
                return;
            }
            RenderType glow = RenderType.eyes(GLOW);
            getRenderer().reRender(bakedModel, poseStack, bufferSource, animatable, glow,
                    bufferSource.getBuffer(glow), partialTick, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                    1.0F, 1.0F, 1.0F, 1.0F);
        }
    }
}
