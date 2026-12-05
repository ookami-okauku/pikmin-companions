package com.pikmin.companions.client;

import com.pikmin.companions.FlarlicBlockEntity;

import software.bernie.geckolib.renderer.GeoBlockRenderer;

public class FlarlicRenderer extends GeoBlockRenderer<FlarlicBlockEntity> {
    public FlarlicRenderer() {
        super(new FlarlicModel());
    }
}