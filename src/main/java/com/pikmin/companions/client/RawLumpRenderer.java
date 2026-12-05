package com.pikmin.companions.client;

import com.pikmin.companions.RawLumpEntity;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

// シザイの塊の表示(モデルとテクスチャを使う)
public class RawLumpRenderer extends GeoEntityRenderer<RawLumpEntity> {
    public RawLumpRenderer(EntityRendererProvider.Context context) {
        super(context, new RawLumpModel());
        this.shadowRadius = 0.5F;
    }
}