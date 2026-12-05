package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pikmin.companions.BombRockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

/** オレンジの部分だけが、爆発に近づくほど強く光る */
public class BombRockGlowLayer extends GeoRenderLayer<BombRockEntity> {
    private static final ResourceLocation GLOW =
            new ResourceLocation("pikmin_companions_mod", "textures/entity/bomb_rock_glowmask.png");

    public BombRockGlowLayer(GeoRenderer<BombRockEntity> renderer) {
        super(renderer);
    }

    @Override
    public void render(PoseStack poseStack, BombRockEntity animatable, BakedGeoModel bakedModel,
                       RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                       float partialTick, int packedLight, int packedOverlay) {
        float t = animatable.tickCount + partialTick;
        float p = Mth.clamp(t / BombRockRenderer.FUSE, 0.0F, 1.0F);
        // 弱い光から始まって、だんだん強く。後半は点滅
        float blink = p < 0.5F ? 0.0F : Mth.sin(t * (0.6F + p * 1.4F)) * 0.2F;
        float alpha = Mth.clamp(0.3F + 0.7F * p + blink, 0.0F, 1.0F);

        RenderType glow = RenderType.eyes(GLOW);
        getRenderer().reRender(getDefaultBakedModel(animatable), poseStack, bufferSource, animatable,
                glow, bufferSource.getBuffer(glow), partialTick,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, alpha);
    }
}