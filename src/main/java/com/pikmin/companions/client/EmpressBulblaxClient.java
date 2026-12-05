package com.pikmin.companions.client;

import com.pikmin.companions.EmpressBulblaxEntity;
import com.pikmin.companions.EmpressBulblaxes;
import com.pikmin.companions.FallingRockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;
import com.pikmin.companions.BulborbLarvaEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

// クイーンチャッピーの表示(ユーザー作の geo/animations/textures の empress_bulblax)。眠っている間は _sleep の絵
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class EmpressBulblaxClient {

    // ★影の大きさ(ブロック)
    private static final float SHADOW_RADIUS = 3.0F;

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(EmpressBulblaxes.EMPRESS_BULBLAX.get(), Renderer::new);
        event.registerEntityRenderer(EmpressBulblaxes.FALLING_ROCK.get(), RockRenderer::new);
        event.registerEntityRenderer(EmpressBulblaxes.BULBORB_LARVA.get(), LarvaRenderer::new);
    }

    // ---- チャッピーの幼生(ユーザー作の geo/animations/textures の bulborb_larva)。夜は _night の絵で、目が光る ----

    private static class LarvaModel extends GeoModel<BulborbLarvaEntity> {
        private static final ResourceLocation MODEL =
                new ResourceLocation(PikminCompanionsMod.MODID, "geo/bulborb_larva.geo.json");
        private static final ResourceLocation ANIMATION =
                new ResourceLocation(PikminCompanionsMod.MODID, "animations/bulborb_larva.animation.json");
        private static final ResourceLocation TEXTURE =
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/bulborb_larva.png");
        private static final ResourceLocation TEXTURE_NIGHT =
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/bulborb_larva_night.png");

        @Override
        public ResourceLocation getModelResource(BulborbLarvaEntity entity) {
            return MODEL;
        }

        @Override
        public ResourceLocation getTextureResource(BulborbLarvaEntity entity) {
            return entity.isNightLook() ? TEXTURE_NIGHT : TEXTURE;
        }

        @Override
        public ResourceLocation getAnimationResource(BulborbLarvaEntity entity) {
            return ANIMATION;
        }
    }

    // ★幼生の影の大きさ
    private static final float LARVA_SHADOW_RADIUS = 0.45F;

    private static class LarvaRenderer extends GeoEntityRenderer<BulborbLarvaEntity> {
        LarvaRenderer(EntityRendererProvider.Context context) {
            super(context, new LarvaModel());
            this.shadowRadius = LARVA_SHADOW_RADIUS;
            this.addRenderLayer(new LarvaNightGlowLayer(this));
        }
    }

    // 夜の絵のときだけ、目を光らせる層(bulborb_larva_night_glowmask.png の色のついた所だけ光る。チャッピーと同じ)
    private static class LarvaNightGlowLayer extends AutoGlowingGeoLayer<BulborbLarvaEntity> {
        LarvaNightGlowLayer(GeoRenderer<BulborbLarvaEntity> renderer) {
            super(renderer);
        }

        @Override
        public void render(PoseStack poseStack, BulborbLarvaEntity animatable, BakedGeoModel bakedModel,
                           RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                           float partialTick, int packedLight, int packedOverlay) {
            if (animatable.isNightLook()) {
                super.render(poseStack, animatable, bakedModel, renderType, bufferSource, buffer,
                        partialTick, packedLight, packedOverlay);
            }
        }
    }

    private static class Model extends GeoModel<EmpressBulblaxEntity> {
        private static final ResourceLocation MODEL =
                new ResourceLocation(PikminCompanionsMod.MODID, "geo/empress_bulblax.geo.json");
        private static final ResourceLocation ANIMATION =
                new ResourceLocation(PikminCompanionsMod.MODID, "animations/empress_bulblax.animation.json");
        private static final ResourceLocation TEXTURE =
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/empress_bulblax.png");
        private static final ResourceLocation TEXTURE_SLEEP =
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/empress_bulblax_sleep.png");

        @Override
        public ResourceLocation getModelResource(EmpressBulblaxEntity entity) {
            return MODEL;
        }

        @Override
        public ResourceLocation getTextureResource(EmpressBulblaxEntity entity) {
            return entity.areEyesClosed() ? TEXTURE_SLEEP : TEXTURE;
        }

        @Override
        public ResourceLocation getAnimationResource(EmpressBulblaxEntity entity) {
            return ANIMATION;
        }
    }

    // 落石の表示(ユーザーの依頼で作ったモデル geo/falling_rock・絵 textures/entity/falling_rock)。
    // 予告中は見えない。落ちている間は、落石ごとにちがう向きへ、ゆっくり回る
    private static final float ROCK_SPIN_DEGREES_PER_TICK = 4.0F;   // ★落ちている間に回る速さ(1tick の角度)

    private static class RockModel extends GeoModel<FallingRockEntity> {
        private static final ResourceLocation MODEL =
                new ResourceLocation(PikminCompanionsMod.MODID, "geo/falling_rock.geo.json");
        private static final ResourceLocation TEXTURE =
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/falling_rock.png");
        private static final ResourceLocation ANIMATION =
                new ResourceLocation(PikminCompanionsMod.MODID, "animations/falling_rock.animation.json");

        @Override
        public ResourceLocation getModelResource(FallingRockEntity entity) {
            return MODEL;
        }

        @Override
        public ResourceLocation getTextureResource(FallingRockEntity entity) {
            return TEXTURE;
        }

        @Override
        public ResourceLocation getAnimationResource(FallingRockEntity entity) {
            return ANIMATION;
        }
    }

    private static class RockRenderer extends GeoEntityRenderer<FallingRockEntity> {
        RockRenderer(EntityRendererProvider.Context context) {
            super(context, new RockModel());
            this.shadowRadius = 1.0F;
        }

        @Override
        public void render(FallingRockEntity entity, float yaw, float partialTick, PoseStack poseStack,
                           MultiBufferSource buffer, int packedLight) {
            if (entity.isWarning()) {
                return;   // 予告中は見えない(地面の赤い枠と、天井から降る石の粉だけ)
            }
            super.render(entity, yaw, partialTick, poseStack, buffer, packedLight);
        }

        // 真ん中(高さ1ブロック)を中心に回す。回る向き・はじめの角度は、落石ごとに番号から決める
        @Override
        protected void applyRotations(FallingRockEntity entity, PoseStack poseStack, float ageInTicks,
                                      float rotationYaw, float partialTick) {
            int id = entity.getId();
            float start = (id * 47) % 360;
            float angle = start + ageInTicks * ROCK_SPIN_DEGREES_PER_TICK * ((id & 1) == 0 ? 1.0F : -1.0F);
            poseStack.translate(0.0F, 1.0F, 0.0F);
            poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(start));
            poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(angle));
            poseStack.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(angle * 0.6F));
            poseStack.translate(0.0F, -1.0F, 0.0F);
        }
    }

    private static class Renderer extends GeoEntityRenderer<EmpressBulblaxEntity> {
        Renderer(EntityRendererProvider.Context context) {
            super(context, new Model());
            this.withScale(EmpressBulblaxEntity.SCALE);   // 大きさの倍率(はなちょうちんも、いっしょに大きくなる)
            this.shadowRadius = SHADOW_RADIUS * EmpressBulblaxEntity.SCALE;
            this.addRenderLayer(new SnotBubbleLayer(this));
        }
    }

    // ---- ★はなちょうちんの設定(位置は Blockbench の座標(ピクセル)。上あご(upper_jaw)はチャッピーと同じ形で、
    //      チャッピーより 上に4・前に60 ずれているので、チャッピーの鼻の位置(0, 27, -30.5)から同じだけずらした) ----
    private static final String BUBBLE_BONE = "upper_jaw";
    private static final float NOSE_X = 0.0F;        // 左右
    private static final float NOSE_Y = 31.0F;       // 高さ
    private static final float NOSE_Z = -90.5F;      // 前後(小さいほど前)
    private static final float MAX_RADIUS = 6.0F;    // いちばん大きいときの半径(ピクセル)
    private static final ResourceLocation BUBBLE_TEXTURE = new ResourceLocation(
            PikminCompanionsMod.MODID, "textures/entity/snot_bubble.png");

    // 眠っているとき、鼻にふくらむ玉(はなちょうちん)を描く層(チャッピーと同じやり方)。
    // 骨を描くときに上あごの位置を覚えておき、体を描き終わってから玉を描く(renderForBone の中で getBuffer を呼ぶと色が壊れるため)
    private static class SnotBubbleLayer extends GeoRenderLayer<EmpressBulblaxEntity> {
        private Matrix4f bonePose = null;
        private Matrix3f boneNormal = null;

        SnotBubbleLayer(GeoRenderer<EmpressBulblaxEntity> renderer) {
            super(renderer);
        }

        @Override
        public void renderForBone(PoseStack poseStack, EmpressBulblaxEntity animatable, GeoBone bone,
                                  RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                  float partialTick, int packedLight, int packedOverlay) {
            if (BUBBLE_BONE.equals(bone.getName())) {
                this.bonePose = new Matrix4f(poseStack.last().pose());
                this.boneNormal = new Matrix3f(poseStack.last().normal());
            }
        }

        @Override
        public void render(PoseStack poseStack, EmpressBulblaxEntity animatable, BakedGeoModel bakedModel,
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
            PoseStack bubbleStack = new PoseStack();
            bubbleStack.last().pose().set(pose);
            bubbleStack.last().normal().set(normal);
            // 骨の中の、鼻の位置へ(X は、モデルの向きが逆なので、符号を変える)。ふくらむほど、前へ出る
            bubbleStack.translate(-NOSE_X / 16.0F, NOSE_Y / 16.0F, (NOSE_Z - radius * 0.7F) / 16.0F);
            VertexConsumer vc = bufferSource.getBuffer(RenderType.entityTranslucent(BUBBLE_TEXTURE));
            BulborbRenderer.drawSphere(bubbleStack, vc, radius / 16.0F, packedLight);
        }
    }
}
