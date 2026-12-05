package com.pikmin.companions;

import net.minecraft.util.StringRepresentable;

// ペレットの大きさ(1・5・10)。増えるピクミンの数も、ここで決める
public enum PelletSize implements StringRepresentable {
    //   名前    数字  同じ色のピクミンに  違う色のピクミンに
    ONE("one", 1, 2, 1),
    FIVE("five", 5, 5, 3),
    TEN("ten", 10, 10, 6);

    private final String serializedName;
    private final int number;
    private final int sameColorAmount;
    private final int otherColorAmount;

    PelletSize(String serializedName, int number, int sameColorAmount, int otherColorAmount) {
        this.serializedName = serializedName;
        this.number = number;
        this.sameColorAmount = sameColorAmount;
        this.otherColorAmount = otherColorAmount;
    }

    @Override
    public String getSerializedName() {
        return this.serializedName;
    }

    public int getNumber() {
        return this.number;
    }

    // ピクミンに使ったとき、オニヨンの中で増える数
    public int getAmount(boolean sameColor) {
        return sameColor ? this.sameColorAmount : this.otherColorAmount;
    }
}