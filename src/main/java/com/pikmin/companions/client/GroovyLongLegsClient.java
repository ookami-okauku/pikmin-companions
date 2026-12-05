package com.pikmin.companions.client;

import com.pikmin.companions.GroovyLongLegs;
import com.pikmin.companions.GroovyLongLegsEntity;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

// ダマグモインフェルノの表示(geo/animations/textures の groovy_long_legs)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class GroovyLongLegsClient {

    // ★影の大きさ(ブロック)
    private static final float SHADOW_RADIUS = 2.5F;

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(GroovyLongLegs.GROOVY_LONG_LEGS.get(), Renderer::new);
    }

    private static class Model extends GeoModel<GroovyLongLegsEntity> {
        private static final ResourceLocation MODEL =
                new ResourceLocation(PikminCompanionsMod.MODID, "geo/groovy_long_legs.geo.json");
        private static final ResourceLocation ANIMATION =
                new ResourceLocation(PikminCompanionsMod.MODID, "animations/groovy_long_legs.animation.json");
        // 目の色(興奮の段階 GroovyLongLegsEntity.getExcite): 0 = 水色・1 = 黄色・2 = 赤
        private static final ResourceLocation[] TEXTURES = {
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/groovy_long_legs.png"),
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/groovy_long_legs_yellow.png"),
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/groovy_long_legs_red.png")};

        @Override
        public ResourceLocation getModelResource(GroovyLongLegsEntity entity) {
            return MODEL;
        }

        @Override
        public ResourceLocation getTextureResource(GroovyLongLegsEntity entity) {
            // 倒されて頭がふるえている間は、目の色を 青→黄→赤 とくり返し切りかえる(ユーザーの指定)
            int dt = entity.getDeathTicks();
            if (entity.isDeadOrDying() && dt >= GroovyLongLegsEntity.DEATH_EYE_START && dt < GroovyLongLegsEntity.DEATH_EYE_END) {
                return TEXTURES[(dt / GroovyLongLegsEntity.DEATH_EYE_INTERVAL) % TEXTURES.length];
            }
            return TEXTURES[Math.min(entity.getExcite(), TEXTURES.length - 1)];
        }

        @Override
        public ResourceLocation getAnimationResource(GroovyLongLegsEntity entity) {
            return ANIMATION;
        }

        // アニメのあとで、頭(head の骨)をくるくる回して、上下にゆらす(GroovyLongLegsEntity.getHeadSpin・getHeadBob)
        @Override
        public void setCustomAnimations(GroovyLongLegsEntity entity, long instanceId,
                                        software.bernie.geckolib.core.animation.AnimationState<GroovyLongLegsEntity> state) {
            super.setCustomAnimations(entity, instanceId, state);
            software.bernie.geckolib.core.animatable.model.CoreGeoBone head = this.getAnimationProcessor().getBone("head");
            if (head == null) {
                return;
            }
            float partialTick = state.getPartialTick();
            head.setRotY(head.getRotY() + entity.getHeadSpin(partialTick));
            head.setPosY(head.getPosY() + entity.getHeadBob(partialTick));
            head.markRotationAsChanged();
            head.markPositionAsChanged();
        }
    }

    private static class Renderer extends GeoEntityRenderer<GroovyLongLegsEntity> {
        Renderer(EntityRendererProvider.Context context) {
            super(context, new Model());
            this.shadowRadius = SHADOW_RADIUS;
        }

        // 眠っている間は、天井の高さに合わせて体全体を上下にずらして描く(GroovyLongLegsEntity.getSleepShift)
        @Override
        public void render(GroovyLongLegsEntity entity, float entityYaw, float partialTick,
                           com.mojang.blaze3d.vertex.PoseStack poseStack,
                           net.minecraft.client.renderer.MultiBufferSource bufferSource, int packedLight) {
            double shift = entity.getSleepShift(partialTick);
            if (shift == 0.0D) {
                super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
                return;
            }
            poseStack.pushPose();
            poseStack.translate(0.0D, shift, 0.0D);
            super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
            poseStack.popPose();
        }

        // 倒されたとき、マイクラのふつうの倒れ方(横に倒れる)をしない(death のアニメを流すので)
        @Override
        protected float getDeathMaxRotation(GroovyLongLegsEntity animatable) {
            return 0.0F;
        }

        // 倒されたあとは赤くしない
        @Override
        public int getPackedOverlay(GroovyLongLegsEntity animatable, float u, float partialTick) {
            return animatable.isDeadOrDying() ? OverlayTexture.NO_OVERLAY : super.getPackedOverlay(animatable, u, partialTick);
        }

        @Override
        public int getPackedOverlay(GroovyLongLegsEntity animatable, float u) {
            return animatable.isDeadOrDying() ? OverlayTexture.NO_OVERLAY : super.getPackedOverlay(animatable, u);
        }
    }
}
