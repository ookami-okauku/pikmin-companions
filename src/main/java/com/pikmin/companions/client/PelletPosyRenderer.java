package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pikmin.companions.PelletPosies;
import com.pikmin.companions.PelletPosyBlock;
import com.pikmin.companions.PelletPosyBlockEntity;
import com.pikmin.companions.PikminColor;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;

import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

// ペレット草を描く係。育ち具合でボーンを出し入れして、pellet のボーンだけに色を塗る
public class PelletPosyRenderer extends GeoBlockRenderer<PelletPosyBlockEntity> {

    public PelletPosyRenderer() {
        super(new PelletPosyModel());
    }

    @Override
    public void renderRecursively(PoseStack poseStack, PelletPosyBlockEntity animatable, GeoBone bone,
                                  RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                  boolean isReRender, float partialTick, int packedLight, int packedOverlay,
                                  float red, float green, float blue, float alpha) {
        BlockState state = animatable.getBlockState();
        int stage = state.hasProperty(PelletPosyBlock.STAGE) ? state.getValue(PelletPosyBlock.STAGE) : 0;

        switch (bone.getName()) {
            case "root" -> {
                // 向きを、場所から決める(同じ場所は、いつも同じ向き)
                BlockPos pos = animatable.getBlockPos();
                long seed = Mth.getSeed(pos.getX(), 0, pos.getZ());
                bone.setRotY(((seed >> 4) & 0xFF) / 256.0F * (float) (Math.PI * 2.0D));
            }
            case "bud" -> bone.setHidden(stage != 2);                 // つぼみは、段階2だけ
            case "flower", "number" -> bone.setHidden(stage != 3);    // 花・数字は、段階3だけ(pellet は、flower の中)
            case "pellet" -> {
                // ペレットの色(オニヨンと同じ色)を塗る
                int index = state.hasProperty(PelletPosyBlock.COLOR) ? state.getValue(PelletPosyBlock.COLOR) : 0;
                PikminColor color = PelletPosies.COLORS[Math.floorMod(index, PelletPosies.COLORS.length)];
                int rgb = color.getOnionRgb();
                red = ((rgb >> 16) & 255) / 255.0F;
                green = ((rgb >> 8) & 255) / 255.0F;
                blue = (rgb & 255) / 255.0F;
            }
            default -> { }
        }

        super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer,
                isReRender, partialTick, packedLight, packedOverlay, red, green, blue, alpha);
    }
}