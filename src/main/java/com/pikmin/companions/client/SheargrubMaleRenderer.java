package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pikmin.companions.SheargrubMaleEntity;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

import software.bernie.geckolib.renderer.GeoEntityRenderer;

// ウジンコ♂の表示
public class SheargrubMaleRenderer extends GeoEntityRenderer<SheargrubMaleEntity> {

    private static final float SHADOW = 0.4F;

    public SheargrubMaleRenderer(EntityRendererProvider.Context context) {
        super(context, new SheargrubMaleModel());
        this.shadowRadius = SHADOW;
    }

    @Override
    public void render(SheargrubMaleEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        // 地面の下・揺れている間は、影を出さない
        this.shadowRadius = entity.isUntouchable() ? 0.0F : SHADOW;
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }
}