package com.pikmin.companions.client;

import com.pikmin.companions.PelletPosyBlockEntity;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.resources.ResourceLocation;

import software.bernie.geckolib.model.GeoModel;

// ペレット草のモデル・テクスチャ・アニメーションの場所(育ち具合で切り替える)
public class PelletPosyModel extends GeoModel<PelletPosyBlockEntity> {

    private static ResourceLocation id(String path) {
        return new ResourceLocation(PikminCompanionsMod.MODID, path);
    }

    @Override
    public ResourceLocation getModelResource(PelletPosyBlockEntity animatable) {
        return switch (animatable.getStage()) {
            case 0 -> id("geo/pellet_posy_sprout.geo.json");
            case 1 -> id("geo/pellet_posy_leaf.geo.json");
            default -> id("geo/pellet_posy.geo.json");
        };
    }

    @Override
    public ResourceLocation getTextureResource(PelletPosyBlockEntity animatable) {
        return switch (animatable.getStage()) {
            case 0 -> id("textures/block/pellet_posy_sprout.png");
            case 1 -> id("textures/block/pellet_posy_leaf.png");
            case 2 -> id("textures/block/pellet_posy_" + animatable.getSize().getSerializedName() + "_bud.png");
            default -> id("textures/block/pellet_posy_" + animatable.getSize().getSerializedName() + "_flower.png");
        };
    }

    @Override
    public ResourceLocation getAnimationResource(PelletPosyBlockEntity animatable) {
        return switch (animatable.getStage()) {
            case 0 -> id("animations/pellet_posy_sprout.animation.json");
            case 1 -> id("animations/pellet_posy_leaf.animation.json");
            default -> id("animations/pellet_posy.animation.json");
        };
    }
}