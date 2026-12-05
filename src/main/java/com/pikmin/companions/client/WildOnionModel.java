package com.pikmin.companions.client;

import com.pikmin.companions.WildOnionBlockEntity;
import com.pikmin.companions.WildOnions;

import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class WildOnionModel extends GeoModel<WildOnionBlockEntity> {
    @Override
    public ResourceLocation getModelResource(WildOnionBlockEntity be) {
        return new ResourceLocation(WildOnions.MOD, "geo/wild_onion.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(WildOnionBlockEntity be) {
        // 絵は1枚。色は、レンダラーでかける
        return new ResourceLocation(WildOnions.MOD, "textures/block/wild_onion.png");
    }

    @Override
    public ResourceLocation getAnimationResource(WildOnionBlockEntity be) {
        return new ResourceLocation(WildOnions.MOD, "animations/wild_onion.animation.json");
    }
}