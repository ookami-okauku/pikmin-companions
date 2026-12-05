package com.pikmin.companions.client;

import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.Wollyhops;
import com.pikmin.companions.YellowWollyhopEntity;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

// イモガエルの表示(geo/animations/textures の yellow_wollyhop)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class WollyhopClient {

    // ★影の大きさ(ブロック)
    private static final float SHADOW_RADIUS = 0.75F;

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Wollyhops.YELLOW_WOLLYHOP.get(), Renderer::new);
    }

    private static class Model extends GeoModel<YellowWollyhopEntity> {
        private static final ResourceLocation MODEL =
                new ResourceLocation(PikminCompanionsMod.MODID, "geo/yellow_wollyhop.geo.json");
        private static final ResourceLocation ANIMATION =
                new ResourceLocation(PikminCompanionsMod.MODID, "animations/yellow_wollyhop.animation.json");
        private static final ResourceLocation TEXTURE =
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/yellow_wollyhop.png");

        @Override
        public ResourceLocation getModelResource(YellowWollyhopEntity entity) {
            return MODEL;
        }

        @Override
        public ResourceLocation getTextureResource(YellowWollyhopEntity entity) {
            return TEXTURE;
        }

        @Override
        public ResourceLocation getAnimationResource(YellowWollyhopEntity entity) {
            return ANIMATION;
        }
    }

    private static class Renderer extends GeoEntityRenderer<YellowWollyhopEntity> {
        Renderer(EntityRendererProvider.Context context) {
            super(context, new Model());
            this.shadowRadius = SHADOW_RADIUS;
        }
    }
}
