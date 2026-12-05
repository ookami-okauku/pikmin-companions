package com.pikmin.companions;

import net.minecraft.util.StringRepresentable;

// 縦3マスのオニヨンの、どの部分か
public enum OnionPart implements StringRepresentable {
    BASE("base"),
    MIDDLE("middle"),
    TOP("top");

    private final String name;

    OnionPart(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return this.name;
    }
}