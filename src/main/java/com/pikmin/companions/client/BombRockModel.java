package com.pikmin.companions.client;

import com.pikmin.companions.BombRockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class BombRockModel extends GeoModel<BombRockEntity> {
    private static final String MOD_ID = "pikmin_companions_mod";

    @Override
    public ResourceLocation getModelResource(BombRockEntity animatable) {
        return new ResourceLocation(MOD_ID, "geo/bomb_rock.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(BombRockEntity animatable) {
        return new ResourceLocation(MOD_ID, "textures/entity/bomb_rock.png");
    }

    @Override
    public ResourceLocation getAnimationResource(BombRockEntity animatable) {
        return new ResourceLocation(MOD_ID, "animations/bomb_rock.animation.json");
    }
}