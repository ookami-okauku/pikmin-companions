package com.pikmin.companions.client;

import com.pikmin.companions.OnionBlockEntity;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.resources.ResourceLocation;

import software.bernie.geckolib.model.GeoModel;

// オニヨンのモデル・テクスチャ・アニメーションの場所
public class OnionModel extends GeoModel<OnionBlockEntity> {

    @Override
    public ResourceLocation getModelResource(OnionBlockEntity animatable) {
        return new ResourceLocation(PikminCompanionsMod.MODID, "geo/onion.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(OnionBlockEntity animatable) {
        return new ResourceLocation(PikminCompanionsMod.MODID, "textures/block/onion.png");
    }

    @Override
    public ResourceLocation getAnimationResource(OnionBlockEntity animatable) {
        return new ResourceLocation(PikminCompanionsMod.MODID, "animations/onion.animation.json");
    }
}