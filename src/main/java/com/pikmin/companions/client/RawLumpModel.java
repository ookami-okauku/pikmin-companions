package com.pikmin.companions.client;

import com.pikmin.companions.RawLumpEntity;
import com.pikmin.companions.RawLumps;

import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class RawLumpModel extends GeoModel<RawLumpEntity> {
    @Override
    public ResourceLocation getModelResource(RawLumpEntity entity) {
        return new ResourceLocation(RawLumps.MOD, "geo/raw_material.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(RawLumpEntity entity) {
        // 取った回数に合わせて、絵を変える(0回: raw_material / 1回: raw_material_1 / …)
        int uses = Math.min(entity.getUses(), RawLumpEntity.MAX_USES - 1);
        String name = uses == 0 ? "raw_material" : "raw_material_" + uses;
        return new ResourceLocation(RawLumps.MOD, "textures/entity/" + name + ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(RawLumpEntity entity) {
        return new ResourceLocation(RawLumps.MOD, "animations/raw_material.animation.json");
    }
}