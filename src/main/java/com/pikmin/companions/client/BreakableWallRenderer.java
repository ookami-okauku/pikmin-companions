package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pikmin.companions.BreakableWallEntity;
import com.pikmin.companions.BreakableWalls;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

// 砂・石・水晶の壁の見た目。ユーザー作の geo/<Kind.model>・animations/<Kind.model>・textures/entity/<Kind.model>.png。
// 体力がへると、上の段から順にくずれる(アニメは BreakableWallEntity.registerControllers)。
// 当たったときの赤い色・倒れるときの回転は使わない(damage・くずれるアニメがあるため)。電気の壁は ElectricFenceRenderer
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class BreakableWallRenderer extends GeoEntityRenderer<BreakableWallEntity> {

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        for (BreakableWallEntity.Kind kind : BreakableWallEntity.Kind.values()) {
            if (kind == BreakableWallEntity.Kind.ELECTRIC) {
                // 電気の壁は、傷の絵と光る絵があるので別(ElectricFenceRenderer)
                event.registerEntityRenderer(BreakableWalls.WALLS.get(kind).get(), ElectricFenceRenderer::new);
            } else {
                event.registerEntityRenderer(BreakableWalls.WALLS.get(kind).get(), BreakableWallRenderer::new);
            }
        }
    }

    BreakableWallRenderer(EntityRendererProvider.Context context) {
        super(context, new Model());
        this.shadowRadius = 0.0F;
    }

    // ★砂の壁の、上の段・真ん中の段の骨の名前(ユーザーのモデル geo/sand_wall)
    private static final String TOP_BONE = "top";
    private static final String MIDDLE_BONE = "middle";

    // 砂の壁: もうくずれた段を隠す(BreakableWallEntity.isRowHidden)。骨は同じモデルの壁で共有なので、毎回決めなおす
    @Override
    public void preRender(PoseStack poseStack, BreakableWallEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender,
                          float partialTick, int packedLight, int packedOverlay,
                          float red, float green, float blue, float alpha) {
        model.getBone(TOP_BONE).ifPresent(bone -> bone.setHidden(animatable.isRowHidden(3)));
        model.getBone(MIDDLE_BONE).ifPresent(bone -> bone.setHidden(animatable.isRowHidden(2)));
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender,
                partialTick, packedLight, packedOverlay, red, green, blue, alpha);
    }

    @Override
    protected float getDeathMaxRotation(BreakableWallEntity animatable) {
        return 0.0F;
    }

    @Override
    public int getPackedOverlay(BreakableWallEntity animatable, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }

    @Override
    public int getPackedOverlay(BreakableWallEntity animatable, float u) {
        return OverlayTexture.NO_OVERLAY;
    }

    private static class Model extends GeoModel<BreakableWallEntity> {
        private static ResourceLocation of(String path) {
            return new ResourceLocation(PikminCompanionsMod.MODID, path);
        }

        @Override
        public ResourceLocation getModelResource(BreakableWallEntity animatable) {
            return of("geo/" + animatable.getKind().model + ".geo.json");
        }

        @Override
        public ResourceLocation getTextureResource(BreakableWallEntity animatable) {
            return of("textures/entity/" + animatable.getKind().model + ".png");
        }

        @Override
        public ResourceLocation getAnimationResource(BreakableWallEntity animatable) {
            return of("animations/" + animatable.getKind().model + ".animation.json");
        }
    }
}
