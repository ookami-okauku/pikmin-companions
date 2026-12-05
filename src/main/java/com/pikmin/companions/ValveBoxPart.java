package com.pikmin.companions;

import net.minecraft.util.StringRepresentable;

// 横2×2の仕切弁ボックスの、どの部分か(dx・dz は、MAIN から見たずれ。MAIN は北西のすみ)
public enum ValveBoxPart implements StringRepresentable {
    MAIN("main", 0, 0),
    EAST("east", 1, 0),
    SOUTH("south", 0, 1),
    SOUTH_EAST("south_east", 1, 1);

    private final String name;
    public final int dx;
    public final int dz;

    ValveBoxPart(String name, int dx, int dz) {
        this.name = name;
        this.dx = dx;
        this.dz = dz;
    }

    public static ValveBoxPart of(int dx, int dz) {
        for (ValveBoxPart part : values()) {
            if (part.dx == dx && part.dz == dz) {
                return part;
            }
        }
        return MAIN;
    }

    @Override
    public String getSerializedName() {
        return this.name;
    }
}
