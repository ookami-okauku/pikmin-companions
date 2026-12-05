package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pikmin.companions.BulborbEntity;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

import org.joml.Matrix3f;
import org.joml.Matrix4f;

import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

// チャッピーの表示。夜は目が光る。寝ているときは、はなちょうちんが出る
public class BulborbRenderer extends GeoEntityRenderer<BulborbEntity> {

    // ---- はなちょうちんの設定(位置は、Blockbench の座標(ピクセル)で、上あご(upper_jaw)の中) ----
    private static final String BUBBLE_BONE = "upper_jaw";
    private static final float NOSE_X = 0.0F;        // 左右。左右が逆なら、符号を変える
    private static final float NOSE_Y = 27.0F;       // 高さ
    private static final float NOSE_Z = -30.5F;      // 前後(小さいほど前)
    private static final float MAX_RADIUS = 6.0F;    // いちばん大きいときの半径(ピクセル)
    private static final float BUBBLE_ALPHA = 0.6F;  // 透け具合(1.0 で、透けない)

    private static final ResourceLocation BUBBLE_TEXTURE = new ResourceLocation(
            PikminCompanionsMod.MODID, "textures/entity/snot_bubble.png");

    // name は、モデル・アニメ・絵のファイルの名前(BulborbModel を参照。赤 "bulborb"、オレンジ "orange_bulborb")
    public BulborbRenderer(EntityRendererProvider.Context context, String name) {
        super(context, new BulborbModel(name));
        this.shadowRadius = 1.2F;
        // 「テクスチャ名_glowmask.png」の、塗られた部分だけが光る(夜だけ)
        this.addRenderLayer(new NightGlowLayer(this, name));
        this.addRenderLayer(new SnotBubbleLayer(this));
    }

    // 夜のテクスチャのときだけ、目を光らせる層(昼のテクスチャには、光る画像がないため)。
    // 光る画像(<name>_night_glowmask.png)が置かれていなければ、何もしない
    private static class NightGlowLayer extends AutoGlowingGeoLayer<BulborbEntity> {
        private final ResourceLocation glowmask;
        private Boolean hasGlowmask = null;   // 光る画像があるか(はじめて描くときにしらべる)

        NightGlowLayer(GeoRenderer<BulborbEntity> renderer, String name) {
            super(renderer);
            this.glowmask = new ResourceLocation(PikminCompanionsMod.MODID,
                    "textures/entity/" + name + "_night_glowmask.png");
        }

        @Override
        public void render(PoseStack poseStack, BulborbEntity animatable, BakedGeoModel bakedModel,
                           RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                           float partialTick, int packedLight, int packedOverlay) {
            if (this.hasGlowmask == null) {
                this.hasGlowmask = Minecraft.getInstance().getResourceManager().getResource(this.glowmask).isPresent();
            }
            if (this.hasGlowmask && animatable.isNightLook()) {
                super.render(poseStack, animatable, bakedModel, renderType, bufferSource, buffer,
                        partialTick, packedLight, packedOverlay);
            }
        }
    }

    // 寝ているとき、鼻にふくらむ玉(はなちょうちん)を描く層
    private static class SnotBubbleLayer extends GeoRenderLayer<BulborbEntity> {
        // 骨を描いているときに、骨の位置を記録しておく(玉は、チャッピー全体を描き終わってから描く)
        private Matrix4f bonePose = null;
        private Matrix3f boneNormal = null;

        SnotBubbleLayer(GeoRenderer<BulborbEntity> renderer) {
            super(renderer);
        }

        @Override
        public void renderForBone(PoseStack poseStack, BulborbEntity animatable, GeoBone bone,
                                  RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                  float partialTick, int packedLight, int packedOverlay) {
            if (BUBBLE_BONE.equals(bone.getName())) {
                this.bonePose = new Matrix4f(poseStack.last().pose());
                this.boneNormal = new Matrix3f(poseStack.last().normal());
            }
        }

        @Override
        public void render(PoseStack poseStack, BulborbEntity animatable, BakedGeoModel bakedModel,
                           RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                           float partialTick, int packedLight, int packedOverlay) {
            Matrix4f pose = this.bonePose;
            Matrix3f normal = this.boneNormal;
            this.bonePose = null;
            this.boneNormal = null;
            if (pose == null || normal == null) {
                return;
            }
            float size = animatable.getSnotBubbleSize(partialTick);
            if (size <= 0.01F) {
                return;
            }

            float radius = MAX_RADIUS * size;
            // 記録しておいた、上あごの位置から始める
            PoseStack bubbleStack = new PoseStack();
            bubbleStack.last().pose().set(pose);
            bubbleStack.last().normal().set(normal);
            // 骨の中の、鼻の位置へ(X は、モデルの向きが逆なので、符号を変える)。ふくらむほど、前へ出る
            bubbleStack.translate(-NOSE_X / 16.0F, NOSE_Y / 16.0F, (NOSE_Z - radius * 0.7F) / 16.0F);

            VertexConsumer vc = bufferSource.getBuffer(RenderType.entityTranslucent(BUBBLE_TEXTURE));
            drawSphere(bubbleStack, vc, radius / 16.0F, packedLight);
        }
    }

    // 玉(球)を描く。半径 r はブロックの単位
    // (クイーンチャッピーのはなちょうちんでも使う)
    static void drawSphere(PoseStack poseStack, VertexConsumer vc, float r, int light) {
        PoseStack.Pose pose = poseStack.last();
        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();
        int slices = 12;
        int stacks = 8;
        for (int i = 0; i < stacks; i++) {
            float lat0 = (float) Math.PI * ((float) i / stacks - 0.5F);
            float lat1 = (float) Math.PI * ((float) (i + 1) / stacks - 0.5F);
            float y0 = (float) Math.sin(lat0);
            float y1 = (float) Math.sin(lat1);
            float r0 = (float) Math.cos(lat0);
            float r1 = (float) Math.cos(lat1);
            float v0 = (float) i / stacks;
            float v1 = (float) (i + 1) / stacks;
            for (int j = 0; j < slices; j++) {
                float lon0 = (float) (2.0D * Math.PI * j / slices);
                float lon1 = (float) (2.0D * Math.PI * (j + 1) / slices);
                float u0 = (float) j / slices;
                float u1 = (float) (j + 1) / slices;
                vertex(vc, m, n, r, r0 * (float) Math.cos(lon0), y0, r0 * (float) Math.sin(lon0), u0, v0, light);
                vertex(vc, m, n, r, r1 * (float) Math.cos(lon0), y1, r1 * (float) Math.sin(lon0), u0, v1, light);
                vertex(vc, m, n, r, r1 * (float) Math.cos(lon1), y1, r1 * (float) Math.sin(lon1), u1, v1, light);
                vertex(vc, m, n, r, r0 * (float) Math.cos(lon1), y0, r0 * (float) Math.sin(lon1), u1, v0, light);
            }
        }
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float r,
                               float x, float y, float z, float u, float v, int light) {
        vc.vertex(m, x * r, y * r, z * r)
                .color(1.0F, 1.0F, 1.0F, BUBBLE_ALPHA)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(n, x, y, z)
                .endVertex();
    }
}