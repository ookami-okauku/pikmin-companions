package com.pikmin.companions.client;

import com.pikmin.companions.SsBeagleBlockEntity;

import software.bernie.geckolib.renderer.GeoBlockRenderer;

public class SsBeagleRenderer extends GeoBlockRenderer<SsBeagleBlockEntity> {
    public SsBeagleRenderer() {
        super(new SsBeagleModel());
    }
}