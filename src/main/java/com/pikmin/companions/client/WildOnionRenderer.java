package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pikmin.companions.WildOnionBlockEntity;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

public class WildOnionRenderer extends GeoBlockRenderer<WildOnionBlockEntity> {
    public WildOnionRenderer() {
        super(new WildOnionModel());
    }

    // band_0〜band_7 の骨だけに、色をかける(ほかは、絵のまま)
    @Override
    public void renderRecursively(PoseStack poseStack, WildOnionBlockEntity be, GeoBone bone,
                                  RenderType renderType, MultiBufferSource bufferSource,
                                  VertexConsumer buffer, boolean isReRender, float partialTick,
                                  int packedLight, int packedOverlay,
                                  float red, float green, float blue, float alpha) {
        if (bone.getName().startsWith("band_")) {
            int rgb = be.getColor().getOnionRgb();
            red = ((rgb >> 16) & 0xFF) / 255.0F;
            green = ((rgb >> 8) & 0xFF) / 255.0F;
            blue = (rgb & 0xFF) / 255.0F;
        } else {
            red = 1.0F;
            green = 1.0F;
            blue = 1.0F;
        }
        super.renderRecursively(poseStack, be, bone, renderType, bufferSource, buffer, isReRender,
                partialTick, packedLight, packedOverlay, red, green, blue, alpha);
    }
}