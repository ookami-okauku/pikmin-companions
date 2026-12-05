package com.pikmin.companions.client;

import com.pikmin.companions.NectarEggEntity;
import com.pikmin.companions.NectarEggs;

import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class NectarEggModel extends GeoModel<NectarEggEntity> {
    @Override
    public ResourceLocation getModelResource(NectarEggEntity entity) {
        return new ResourceLocation(NectarEggs.MOD, "geo/nectar_egg.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(NectarEggEntity entity) {
        return new ResourceLocation(NectarEggs.MOD, "textures/entity/nectar_egg.png");
    }

    @Override
    public ResourceLocation getAnimationResource(NectarEggEntity entity) {
        return new ResourceLocation(NectarEggs.MOD, "animations/nectar_egg.animation.json");
    }
}