package com.pikmin.companions.client;

import com.pikmin.companions.ManAtLegs;
import com.pikmin.companions.ManAtLegsBulletEntity;
import com.pikmin.companions.ManAtLegsEntity;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.SentryTurretEntity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import org.joml.Matrix3f;
import org.joml.Matrix4f;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import net.minecraft.client.renderer.LightTexture;

// ダマグモキャノンの表示(ユーザー作の geo/animations/textures の man_at_legs)。
// 攻撃している間は、大砲をプレイヤーへ向ける(左右 = cannon の Y の回転、上下 = cannon_barrel の X の回転。向きはサーバーが決める)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ManAtLegsClient {

    // ★影の大きさ(ブロック)
    private static final float SHADOW_RADIUS = 1.5F;
    // ★弾の見た目(textures/entity/man_at_legs_bullet.png の焼けた鉄の弾。いつもカメラのほうを向く板)の大きさ(ブロック)
    private static final float BULLET_SCALE = 0.6F;
    private static final ResourceLocation BULLET_TEXTURE =
            new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/man_at_legs_bullet.png");

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ManAtLegs.MAN_AT_LEGS.get(), Renderer::new);
        event.registerEntityRenderer(ManAtLegs.BULLET.get(), BulletRenderer::new);
        event.registerEntityRenderer(ManAtLegs.SENTRY_TURRET.get(), TurretRenderer::new);
        event.registerEntityRenderer(ManAtLegs.SENTRY_BULLET.get(),
                context -> new ThrownItemRenderer<>(context, SENTRY_BULLET_SCALE, true));
    }

    // ダマグモキャノンの弾: 絵を1枚、カメラのほうへ向けて描く(エンダードラゴンの火の玉と同じ描き方)。暗い所でも光って見える
    private static class BulletRenderer extends EntityRenderer<ManAtLegsBulletEntity> {
        private static final RenderType RENDER_TYPE = RenderType.entityCutoutNoCull(BULLET_TEXTURE);

        BulletRenderer(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        protected int getBlockLightLevel(ManAtLegsBulletEntity entity, BlockPos pos) {
            return 15;
        }

        @Override
        public void render(ManAtLegsBulletEntity entity, float yaw, float partialTick, PoseStack poseStack,
                           MultiBufferSource buffer, int light) {
            poseStack.pushPose();
            poseStack.translate(0.0F, entity.getBbHeight() * 0.5F, 0.0F);
            poseStack.scale(BULLET_SCALE, BULLET_SCALE, BULLET_SCALE);
            poseStack.mulPose(this.entityRenderDispatcher.cameraOrientation());
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
            PoseStack.Pose pose = poseStack.last();
            Matrix4f matrix = pose.pose();
            Matrix3f normal = pose.normal();
            VertexConsumer consumer = buffer.getBuffer(RENDER_TYPE);
            vertex(consumer, matrix, normal, light, 0.0F, 0.0F, 0, 1);
            vertex(consumer, matrix, normal, light, 1.0F, 0.0F, 1, 1);
            vertex(consumer, matrix, normal, light, 1.0F, 1.0F, 1, 0);
            vertex(consumer, matrix, normal, light, 0.0F, 1.0F, 0, 0);
            poseStack.popPose();
            super.render(entity, yaw, partialTick, poseStack, buffer, light);
        }

        private static void vertex(VertexConsumer consumer, Matrix4f matrix, Matrix3f normal, int light,
                                   float x, float y, int u, int v) {
            consumer.vertex(matrix, x - 0.5F, y - 0.5F, 0.0F).color(255, 255, 255, 255).uv((float) u, (float) v)
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(normal, 0.0F, 1.0F, 0.0F).endVertex();
        }

        @Override
        public ResourceLocation getTextureLocation(ManAtLegsBulletEntity entity) {
            return BULLET_TEXTURE;
        }
    }

    // ★見張り砲台の弾(鉄のつぶの絵)の大きさ・砲台の影の大きさ
    private static final float SENTRY_BULLET_SCALE = 0.5F;
    private static final float TURRET_SHADOW_RADIUS = 0.45F;

    // ---- 見張り砲台(geo/animations/textures の sentry_turret)。頭を左右(head の Y)、砲身を上下(gun の X)に、プログラムで向ける ----

    private static class TurretModel extends GeoModel<SentryTurretEntity> {
        private static final ResourceLocation MODEL =
                new ResourceLocation(PikminCompanionsMod.MODID, "geo/sentry_turret.geo.json");
        private static final ResourceLocation ANIMATION =
                new ResourceLocation(PikminCompanionsMod.MODID, "animations/sentry_turret.animation.json");
        // ヒビの段階ごとの絵(0 = ふつう、1〜3 = ヒビ。SentryTurretEntity.getCrackStage)
        private static final ResourceLocation[] TEXTURES = {
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/sentry_turret.png"),
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/sentry_turret_damage1.png"),
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/sentry_turret_damage2.png"),
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/sentry_turret_damage3.png")};

        @Override
        public ResourceLocation getModelResource(SentryTurretEntity entity) {
            return MODEL;
        }

        @Override
        public ResourceLocation getTextureResource(SentryTurretEntity entity) {
            return TEXTURES[Math.min(entity.getCrackStage(), TEXTURES.length - 1)];
        }

        @Override
        public ResourceLocation getAnimationResource(SentryTurretEntity entity) {
            return ANIMATION;
        }

        @Override
        public void setCustomAnimations(SentryTurretEntity entity, long instanceId, AnimationState<SentryTurretEntity> state) {
            super.setCustomAnimations(entity, instanceId, state);
            float partialTick = state.getPartialTick();
            CoreGeoBone head = this.getAnimationProcessor().getBone("head");
            CoreGeoBone gun = this.getAnimationProcessor().getBone("gun");
            if (head != null) {
                head.setRotY(entity.getAimYaw(partialTick));
                head.markRotationAsChanged();
            }
            if (gun != null) {
                gun.setRotX(entity.getAimPitch(partialTick));
                gun.markRotationAsChanged();
            }
        }
    }

    private static class TurretRenderer extends GeoEntityRenderer<SentryTurretEntity> {
        TurretRenderer(EntityRendererProvider.Context context) {
            super(context, new TurretModel());
            this.shadowRadius = TURRET_SHADOW_RADIUS;
        }

        @Override
        protected float getDeathMaxRotation(SentryTurretEntity animatable) {
            return 0.0F;
        }
    }

    private static class Model extends GeoModel<ManAtLegsEntity> {
        private static final ResourceLocation MODEL =
                new ResourceLocation(PikminCompanionsMod.MODID, "geo/man_at_legs.geo.json");
        private static final ResourceLocation ANIMATION =
                new ResourceLocation(PikminCompanionsMod.MODID, "animations/man_at_legs.animation.json");
        private static final ResourceLocation TEXTURE =
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/man_at_legs.png");

        @Override
        public ResourceLocation getModelResource(ManAtLegsEntity entity) {
            return MODEL;
        }

        @Override
        public ResourceLocation getTextureResource(ManAtLegsEntity entity) {
            return TEXTURE;
        }

        @Override
        public ResourceLocation getAnimationResource(ManAtLegsEntity entity) {
            return ANIMATION;
        }

        // アニメのあとで、大砲の向きを上書きする(アニメでは、この2つの回転は動かしていない)
        @Override
        public void setCustomAnimations(ManAtLegsEntity entity, long instanceId, AnimationState<ManAtLegsEntity> state) {
            super.setCustomAnimations(entity, instanceId, state);
            if (!entity.isAiming()) {
                return;
            }
            float partialTick = state.getPartialTick();
            CoreGeoBone cannon = this.getAnimationProcessor().getBone("cannon");
            CoreGeoBone barrel = this.getAnimationProcessor().getBone("cannon_barrel");
            if (cannon != null) {
                cannon.setRotY(entity.getAimYaw(partialTick));
                cannon.markRotationAsChanged();
            }
            if (barrel != null) {
                barrel.setRotX(entity.getAimPitch(partialTick));
                barrel.markRotationAsChanged();
            }
        }
    }

    // ---- 装甲が剥げた所のマグマ(textures/entity/man_at_legs_magma_0〜7.png。マグマの所だけ色がある絵) ----
    // ★コマの数と、1コマの長さ(tick)。8コマ × 3tick = 1.2秒でひとまわり
    private static final int MAGMA_FRAMES = 8;
    private static final int MAGMA_TICKS_PER_FRAME = 3;
    private static final ResourceLocation[] MAGMA_TEXTURES = new ResourceLocation[MAGMA_FRAMES];

    static {
        for (int i = 0; i < MAGMA_FRAMES; i++) {
            MAGMA_TEXTURES[i] = new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/man_at_legs_magma_" + i + ".png");
        }
    }

    // モデルをもう一度、いまのコマのマグマの絵で、暗い所でも明るく描く(光る)
    private static class MagmaLayer extends GeoRenderLayer<ManAtLegsEntity> {
        MagmaLayer(GeoRenderer<ManAtLegsEntity> renderer) {
            super(renderer);
        }

        @Override
        public void render(PoseStack poseStack, ManAtLegsEntity animatable, BakedGeoModel bakedModel, RenderType renderType,
                           MultiBufferSource bufferSource, VertexConsumer buffer, float partialTick, int packedLight,
                           int packedOverlay) {
            int frame = (animatable.tickCount / MAGMA_TICKS_PER_FRAME) % MAGMA_FRAMES;
            RenderType magma = RenderType.entityTranslucentEmissive(MAGMA_TEXTURES[frame]);
            getRenderer().reRender(bakedModel, poseStack, bufferSource, animatable, magma,
                    bufferSource.getBuffer(magma), partialTick, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                    1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static class Renderer extends GeoEntityRenderer<ManAtLegsEntity> {
        Renderer(EntityRendererProvider.Context context) {
            super(context, new Model());
            this.shadowRadius = SHADOW_RADIUS;
            // 装甲が剥げた所のマグマを光らせて、流れているように動かす
            this.addRenderLayer(new MagmaLayer(this));
        }

        // 倒されたとき、マイクラのふつうの倒れ方(横に倒れる)をしない(爆発のアニメを流すので)
        @Override
        protected float getDeathMaxRotation(ManAtLegsEntity animatable) {
            return 0.0F;
        }

        // 倒されたあとは赤くしない(ダメージを受けたときの赤い点滅は、ふつうどおり)
        @Override
        public int getPackedOverlay(ManAtLegsEntity animatable, float u, float partialTick) {
            return animatable.isDeadOrDying() ? OverlayTexture.NO_OVERLAY : super.getPackedOverlay(animatable, u, partialTick);
        }

        @Override
        public int getPackedOverlay(ManAtLegsEntity animatable, float u) {
            return animatable.isDeadOrDying() ? OverlayTexture.NO_OVERLAY : super.getPackedOverlay(animatable, u);
        }
    }
}
