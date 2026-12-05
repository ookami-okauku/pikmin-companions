package com.pikmin.companions.client;

import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.SheargrubFemaleEntity;

import net.minecraft.resources.ResourceLocation;

import software.bernie.geckolib.model.GeoModel;

// ウジンコ♀のモデル
public class SheargrubFemaleModel extends GeoModel<SheargrubFemaleEntity> {

    private static final ResourceLocation MODEL = new ResourceLocation(
            PikminCompanionsMod.MODID, "geo/sheargrub_female.geo.json");
    private static final ResourceLocation TEXTURE = new ResourceLocation(
            PikminCompanionsMod.MODID, "textures/entity/sheargrub_female.png");
    private static final ResourceLocation ANIMATION = new ResourceLocation(
            PikminCompanionsMod.MODID, "animations/sheargrub_female.animation.json");

    @Override
    public ResourceLocation getModelResource(SheargrubFemaleEntity entity) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(SheargrubFemaleEntity entity) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(SheargrubFemaleEntity entity) {
        return ANIMATION;
    }
}
