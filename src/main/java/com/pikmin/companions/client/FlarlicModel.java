package com.pikmin.companions.client;

import com.pikmin.companions.FlarlicBlockEntity;
import com.pikmin.companions.FlarlicBlocks;

import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class FlarlicModel extends GeoModel<FlarlicBlockEntity> {
    @Override
    public ResourceLocation getModelResource(FlarlicBlockEntity be) {
        return new ResourceLocation(FlarlicBlocks.MOD, "geo/flarlic.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(FlarlicBlockEntity be) {
        return new ResourceLocation(FlarlicBlocks.MOD, "textures/block/flarlic.png");
    }

    @Override
    public ResourceLocation getAnimationResource(FlarlicBlockEntity be) {
        return new ResourceLocation(FlarlicBlocks.MOD, "animations/flarlic.animation.json");
    }
}