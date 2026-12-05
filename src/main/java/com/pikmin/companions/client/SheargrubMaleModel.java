package com.pikmin.companions.client;

import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.SheargrubMaleEntity;

import net.minecraft.resources.ResourceLocation;

import software.bernie.geckolib.model.GeoModel;

// ウジンコ♂のモデル
public class SheargrubMaleModel extends GeoModel<SheargrubMaleEntity> {

    private static final ResourceLocation MODEL = new ResourceLocation(
            PikminCompanionsMod.MODID, "geo/sheargrub_male.geo.json");
    private static final ResourceLocation TEXTURE = new ResourceLocation(
            PikminCompanionsMod.MODID, "textures/entity/sheargrub_male.png");
    private static final ResourceLocation ANIMATION = new ResourceLocation(
            PikminCompanionsMod.MODID, "animations/sheargrub_male.animation.json");

    @Override
    public ResourceLocation getModelResource(SheargrubMaleEntity entity) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(SheargrubMaleEntity entity) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(SheargrubMaleEntity entity) {
        return ANIMATION;
    }
}