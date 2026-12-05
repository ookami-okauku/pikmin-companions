package com.pikmin.companions.client;

import com.pikmin.companions.Beagles;
import com.pikmin.companions.SsBeagleBlockEntity;

import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class SsBeagleModel extends GeoModel<SsBeagleBlockEntity> {
    @Override
    public ResourceLocation getModelResource(SsBeagleBlockEntity be) {
        return new ResourceLocation(Beagles.MOD, "geo/ss_beagle.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(SsBeagleBlockEntity be) {
        return new ResourceLocation(Beagles.MOD, "textures/block/ss_beagle.png");
    }

    @Override
    public ResourceLocation getAnimationResource(SsBeagleBlockEntity be) {
        return new ResourceLocation(Beagles.MOD, "animations/ss_beagle.animation.json");
    }
}