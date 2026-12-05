package com.pikmin.companions.client;

import com.pikmin.companions.BulborbEntity;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.resources.ResourceLocation;

import software.bernie.geckolib.model.GeoModel;

// チャッピーのモデル。夜は専用の絵、昼は目を閉じているかで切り替える。
// name は、ファイルの名前(geo/<name>.geo.json、animations/<name>.animation.json、textures/entity/<name>.png・_sleep・_night)。
// 赤いチャッピーは "bulborb"、オレンジのチャッピーは "orange_bulborb"
public class BulborbModel extends GeoModel<BulborbEntity> {

    private final ResourceLocation model;
    private final ResourceLocation animation;
    private final ResourceLocation texture;
    private final ResourceLocation textureSleep;
    private final ResourceLocation textureNight;

    public BulborbModel(String name) {
        this.model = new ResourceLocation(PikminCompanionsMod.MODID, "geo/" + name + ".geo.json");
        this.animation = new ResourceLocation(PikminCompanionsMod.MODID, "animations/" + name + ".animation.json");
        this.texture = new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/" + name + ".png");
        this.textureSleep = new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/" + name + "_sleep.png");
        this.textureNight = new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/" + name + "_night.png");
    }

    @Override
    public ResourceLocation getModelResource(BulborbEntity entity) {
        return this.model;
    }

    @Override
    public ResourceLocation getTextureResource(BulborbEntity entity) {
        if (entity.isNightLook()) {
            return this.textureNight;
        }
        return entity.areEyesClosed() ? this.textureSleep : this.texture;
    }

    @Override
    public ResourceLocation getAnimationResource(BulborbEntity entity) {
        return this.animation;
    }
}
