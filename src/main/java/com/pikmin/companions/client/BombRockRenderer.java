package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pikmin.companions.BombRockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class BombRockRenderer extends GeoEntityRenderer<BombRockEntity> {
    /** BombRockEntity の FUSE_TICKS と同じ値(60) */
    public static final float FUSE = 60.0F;
    /** 爆発の直前の大きさ(倍) */
    private static final float MAX_SCALE = 1.6F;

    public BombRockRenderer(EntityRendererProvider.Context context) {
        super(context, new BombRockModel());
        addRenderLayer(new BombRockGlowLayer(this));
    }

    @Override
    public void preRender(PoseStack poseStack, BombRockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay,
                          float red, float green, float blue, float alpha) {
        if (!isReRender) {
            float t = animatable.tickCount + partialTick;
            float p = Mth.clamp(t / FUSE, 0.0F, 1.0F);
            float scale = 1.0F + (MAX_SCALE - 1.0F) * p;
            // 後半は、ふくらみが小さくふるえる
            if (p > 0.5F) {
                scale += Mth.sin(t * 2.0F) * 0.03F * p;
            }
            poseStack.scale(scale, scale, scale);
        }
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender,
                partialTick, packedLight, packedOverlay, red, green, blue, alpha);
    }
}