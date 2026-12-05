package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pikmin.companions.OnionBlockEntity;
import com.pikmin.companions.PikminColor;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

// オニヨンを描く係。band_0〜band_7 の帯に、混ざっている色を塗り分ける
public class OnionRenderer extends GeoBlockRenderer<OnionBlockEntity> {

    private static final String BAND_PREFIX = "band_";

    public OnionRenderer() {
        super(new OnionModel());
    }

    @Override
    public void renderRecursively(PoseStack poseStack, OnionBlockEntity animatable, GeoBone bone,
                                  RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                  boolean isReRender, float partialTick, int packedLight, int packedOverlay,
                                  float red, float green, float blue, float alpha) {
        String name = bone.getName();
        if (name.startsWith(BAND_PREFIX)) {
            try {
                int band = Integer.parseInt(name.substring(BAND_PREFIX.length()));
                PikminColor color = animatable.getBandColor(band);
                if (color != null) {
                    int rgb = color.getOnionRgb();
                    red = ((rgb >> 16) & 255) / 255.0F;
                    green = ((rgb >> 8) & 255) / 255.0F;
                    blue = (rgb & 255) / 255.0F;
                }
            } catch (NumberFormatException ignored) {
                // 番号でない名前のボーンは、そのまま描く
            }
        }
        super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer,
                isReRender, partialTick, packedLight, packedOverlay, red, green, blue, alpha);
    }
}