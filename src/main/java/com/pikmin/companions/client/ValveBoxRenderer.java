package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pikmin.companions.CaveArea;
import com.pikmin.companions.ValveBoxBlock;
import com.pikmin.companions.ValveBoxBlockEntity;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

// 仕切弁ボックス・地下への穴を描く係。モデルの中心(2×2の真ん中)が、北西のすみのブロックから見て +1, +1 に来るようにずらす。
// 地下への穴は、ふた(灰色の絵)に、つながっている階(行き先の階)ごとにちがう色をつける
public class ValveBoxRenderer extends GeoBlockRenderer<ValveBoxBlockEntity> {

    // ★GeckoLib がもともと、ブロックの真ん中(+0.5)にずらしているので、残りの +0.5 をずらす
    private static final double CENTER_SHIFT = 0.5D;

    // 色をつける骨(ボーン)の名前(モデルの中の名前)
    private static final String TINT_BONE = "lid";
    // ★地下への穴の色: 地下2階へ行く穴の色相(0〜1。0.14 = 黄色)と、1階深くなるごとに色相をずらす量
    // (黄 → だいだい → 赤 → 赤むらさき と、深いほど「熱い」色になる)、あざやかさ、明るさ
    private static final float HUE_FIRST = 0.14F;
    private static final float HUE_STEP = -0.06F;
    private static final float SATURATION = 0.85F;
    private static final float BRIGHTNESS = 1.0F;

    public ValveBoxRenderer() {
        super(new ValveBoxModel());
    }

    @Override
    public void preRender(PoseStack poseStack, ValveBoxBlockEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay,
                          float red, float green, float blue, float alpha) {
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender,
                partialTick, packedLight, packedOverlay, red, green, blue, alpha);
        if (!isReRender) {
            poseStack.translate(CENTER_SHIFT, 0.0D, CENTER_SHIFT);
        }
    }

    // 地下への穴のふただけ、行き先の階の色をかける
    @Override
    public void renderRecursively(PoseStack poseStack, ValveBoxBlockEntity animatable, GeoBone bone, RenderType renderType,
                                  MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                                  float partialTick, int packedLight, int packedOverlay,
                                  float red, float green, float blue, float alpha) {
        if (TINT_BONE.equals(bone.getName()) && ValveBoxBlockEntity.isCaveHole(animatable.getBlockState())) {
            // つながっている2つの階のうち、深いほうの階で色が決まる(下りの穴と、その先の上りの穴は、同じ色)
            int layer = CaveArea.layerOf(animatable.getBlockPos().getZ());
            boolean up = animatable.getBlockState().getValue(ValveBoxBlock.UP);
            int rgb = layerColor(up ? layer : layer + 1);
            red *= ((rgb >> 16) & 0xFF) / 255.0F;
            green *= ((rgb >> 8) & 0xFF) / 255.0F;
            blue *= (rgb & 0xFF) / 255.0F;
        }
        super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer, isReRender,
                partialTick, packedLight, packedOverlay, red, green, blue, alpha);
    }

    // 地下 (layer - 1) 階と地下 layer 階をつなぐ穴の色(RGB)
    private static int layerColor(int layer) {
        float hue = HUE_FIRST + HUE_STEP * (layer - 2);
        return Mth.hsvToRgb(hue - (float) Math.floor(hue), SATURATION, BRIGHTNESS);
    }

    // 2×2の大きさなので、MAIN のブロックが画面の外でも描く
    @Override
    public boolean shouldRenderOffScreen(ValveBoxBlockEntity blockEntity) {
        return true;
    }
}
