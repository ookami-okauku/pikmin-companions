package com.pikmin.companions;

import net.minecraft.util.StringRepresentable;

// ビーグル号の、3ブロック分の、それぞれの部分
public enum BeaglePart implements StringRepresentable {
    LOWER("lower"),     // 1つ目(いちばん下。モデルは、ここから表示する)
    MIDDLE("middle"),   // 2つ目
    UPPER("upper");     // 3つ目(ここだけ、当たり判定がある)

    private final String name;

    BeaglePart(String name) {
        this.name = name;
    }

    public BeaglePart above() {
        return values()[this.ordinal() + 1];
    }

    public BeaglePart below() {
        return values()[this.ordinal() - 1];
    }

    @Override
    public String getSerializedName() {
        return this.name;
    }
}