package com.pikmin.companions.client;

import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.ValveBoxBlockEntity;

import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

// 仕切弁ボックスと、地下への穴のモデル(形は同じで、ファイルが別)
public class ValveBoxModel extends GeoModel<ValveBoxBlockEntity> {

    private static String name(ValveBoxBlockEntity be) {
        return ValveBoxBlockEntity.isCaveHole(be.getBlockState()) ? "cave_hole" : "valve_box";
    }

    @Override
    public ResourceLocation getModelResource(ValveBoxBlockEntity be) {
        return new ResourceLocation(PikminCompanionsMod.MODID, "geo/" + name(be) + ".geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(ValveBoxBlockEntity be) {
        return new ResourceLocation(PikminCompanionsMod.MODID, "textures/block/" + name(be) + ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(ValveBoxBlockEntity be) {
        return new ResourceLocation(PikminCompanionsMod.MODID, "animations/" + name(be) + ".animation.json");
    }
}
