package com.pikmin.companions.client;

import com.pikmin.companions.NectarEggEntity;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

// 大地のエキスの卵の表示(モデルとテクスチャを使う)
public class NectarEggRenderer extends GeoEntityRenderer<NectarEggEntity> {
    public NectarEggRenderer(EntityRendererProvider.Context context) {
        super(context, new NectarEggModel());
        this.shadowRadius = 0.5F;
    }
}