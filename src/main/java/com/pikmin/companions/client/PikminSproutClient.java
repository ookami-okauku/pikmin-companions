package com.pikmin.companions.client;

import java.util.Map;
import java.util.WeakHashMap;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pikmin.companions.PikminColor;
import com.pikmin.companions.PikminEntity;
import com.pikmin.companions.PikminSproutEntity;
import com.pikmin.companions.PikminSprouts;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

// ピクミンの芽の見た目。ユーザー作の geo/pikmin_sprout・animations/pikmin_sprout(fall・idle)・
// textures/entity/pikmin_sprout/<色>(_bud|_flower).png(育ち具合で絵を変える)。
// ヒカリの絵はないので、ヒカリだけは前の仮の見た目(ピクミンのモデルを地面に沈めて葉っぱだけ出す)
@Mod.EventBusSubscriber(modid = PikminSprouts.MOD, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class PikminSproutClient {

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(PikminSprouts.SPROUT.get(), Renderer::new);
    }

    public static class Renderer extends GeoEntityRenderer<PikminSproutEntity> {
        // ★(ヒカリの仮の見た目)埋まっているとき、体の高さの何倍ぶん地面に沈めるか
        private static final float SINK_RATIO = 1.0F;
        // ★(ヒカリの仮の見た目)飛んでいる間の回る速さ(度/tick)
        private static final float SPIN_DEGREES_PER_TICK = 25.0F;

        // ヒカリの芽ごとの、描くためだけのピクミン(世界には入れない)
        private final Map<PikminSproutEntity, PikminEntity> dummies = new WeakHashMap<>();

        public Renderer(EntityRendererProvider.Context context) {
            super(context, new Model());
            this.shadowRadius = 0.0F;
        }

        @Override
        public void render(PikminSproutEntity sprout, float yaw, float partialTick, PoseStack poseStack,
                           MultiBufferSource buffer, int light) {
            if (sprout.getColor() == PikminColor.GLOW) {
                this.renderGlowFallback(sprout, partialTick, poseStack, buffer, light);
                return;
            }
            super.render(sprout, yaw, partialTick, poseStack, buffer, light);
        }

        private void renderGlowFallback(PikminSproutEntity sprout, float partialTick, PoseStack poseStack,
                                        MultiBufferSource buffer, int light) {
            PikminEntity dummy = this.dummies.get(sprout);
            if (dummy == null) {
                dummy = sprout.getColor().getEntityType().create(sprout.level());
                if (dummy == null) {
                    return;
                }
                this.dummies.put(sprout, dummy);
            }
            dummy.setPos(sprout.getX(), sprout.getY(), sprout.getZ());
            dummy.setYRot(sprout.getYRot());
            dummy.yBodyRot = dummy.yBodyRotO = sprout.getYRot();
            dummy.yHeadRot = dummy.yHeadRotO = sprout.getYRot();
            dummy.tickCount = sprout.tickCount;

            poseStack.pushPose();
            if (sprout.isPlanted()) {
                poseStack.translate(0.0D, -dummy.getBbHeight() * SINK_RATIO, 0.0D);
            } else {
                float spin = (sprout.tickCount + partialTick) * SPIN_DEGREES_PER_TICK;
                poseStack.translate(0.0D, dummy.getBbHeight() * 0.5D, 0.0D);
                poseStack.mulPose(Axis.XP.rotationDegrees(spin));
                poseStack.translate(0.0D, -dummy.getBbHeight() * 0.5D, 0.0D);
            }
            this.entityRenderDispatcher.getRenderer(dummy)
                    .render(dummy, sprout.getYRot(), partialTick, poseStack, buffer, light);
            poseStack.popPose();
        }
    }

    private static class Model extends GeoModel<PikminSproutEntity> {
        private static final ResourceLocation GEO = of("geo/pikmin_sprout.geo.json");
        private static final ResourceLocation ANIM = of("animations/pikmin_sprout.animation.json");

        private static ResourceLocation of(String path) {
            return new ResourceLocation(PikminSprouts.MOD, path);
        }

        @Override
        public ResourceLocation getModelResource(PikminSproutEntity sprout) {
            return GEO;
        }

        // 育ち具合で絵を変える: 葉 = <色>.png・つぼみ = <色>_bud.png・花 = <色>_flower.png
        @Override
        public ResourceLocation getTextureResource(PikminSproutEntity sprout) {
            String suffix = switch (sprout.getStage()) {
                case PikminEntity.STAGE_BUD -> "_bud";
                case PikminEntity.STAGE_FLOWER -> "_flower";
                default -> "";
            };
            return of("textures/entity/pikmin_sprout/" + sprout.getColor().getId() + suffix + ".png");
        }

        @Override
        public ResourceLocation getAnimationResource(PikminSproutEntity sprout) {
            return ANIM;
        }
    }
}
