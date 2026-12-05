package com.pikmin.companions.client;

import com.pikmin.companions.OatchiEntity;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.resources.ResourceLocation;

import software.bernie.geckolib.model.GeoModel;

// オッチンのモデル
public class OatchiModel extends GeoModel<OatchiEntity> {

    private static final ResourceLocation MODEL =
            new ResourceLocation(PikminCompanionsMod.MODID, "geo/oatchi.geo.json");
    private static final ResourceLocation TEXTURE =
            new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/oatchi.png");
    private static final ResourceLocation ANIMATION =
            new ResourceLocation(PikminCompanionsMod.MODID, "animations/oatchi.animation.json");

    @Override
    public ResourceLocation getModelResource(OatchiEntity entity) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(OatchiEntity entity) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(OatchiEntity entity) {
        return ANIMATION;
    }
}