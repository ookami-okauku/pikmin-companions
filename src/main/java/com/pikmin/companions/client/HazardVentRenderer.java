package com.pikmin.companions.client;

import com.pikmin.companions.HazardVentEntity;
import com.pikmin.companions.HazardVents;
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

// 火を吹く穴・毒を吹き出す穴の見た目。ユーザー作の geo/<fire|poison>_geyser・animations/<…>_geyser・
// textures/entity/<…>_geyser.png(HazardVentEntity.Kind.model)。火の柱・毒ガスはパーティクル(HazardVentEntity)。
// 当たったときの赤い色・倒れるときの回転は使わない(damage・destroy のアニメがあるため)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class HazardVentRenderer extends GeoEntityRenderer<HazardVentEntity> {

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        for (HazardVentEntity.Kind kind : HazardVentEntity.Kind.values()) {
            event.registerEntityRenderer(HazardVents.VENTS.get(kind).get(), HazardVentRenderer::new);
        }
    }

    HazardVentRenderer(EntityRendererProvider.Context context) {
        super(context, new Model());
        this.shadowRadius = 0.0F;
    }

    @Override
    protected float getDeathMaxRotation(HazardVentEntity animatable) {
        return 0.0F;
    }

    @Override
    public int getPackedOverlay(HazardVentEntity animatable, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }

    @Override
    public int getPackedOverlay(HazardVentEntity animatable, float u) {
        return OverlayTexture.NO_OVERLAY;
    }

    private static class Model extends GeoModel<HazardVentEntity> {
        private static ResourceLocation of(String path) {
            return new ResourceLocation(PikminCompanionsMod.MODID, path);
        }

        @Override
        public ResourceLocation getModelResource(HazardVentEntity animatable) {
            return of("geo/" + animatable.getKind().model + ".geo.json");
        }

        @Override
        public ResourceLocation getTextureResource(HazardVentEntity animatable) {
            return of("textures/entity/" + animatable.getKind().model + ".png");
        }

        @Override
        public ResourceLocation getAnimationResource(HazardVentEntity animatable) {
            return of("animations/" + animatable.getKind().model + ".animation.json");
        }
    }
}
