package com.pikmin.companions;

import java.util.function.Supplier;
import javax.annotation.Nullable;

import net.minecraft.world.entity.EntityType;

// ピクミンの色の一覧。色を増やすときは、ここに足す
public enum PikminColor {
    RED("red", "赤", 7, 0xE53935, () -> PikminEntities.RED_PIKMIN.get()),
    BLUE("blue", "青", 3, 0x1E88E5, () -> PikminEntities.BLUE_PIKMIN.get()),
    YELLOW("yellow", "黄", 0, 0xFDD835, () -> PikminEntities.YELLOW_PIKMIN.get()),
    ROCK("rock", "岩", 4, 0x424242, () -> PikminEntities.ROCK_PIKMIN.get()),
    WHITE("white", "白", 1, 0xF5F5F5, () -> PikminEntities.WHITE_PIKMIN.get()),
    PURPLE("purple", "紫", 5, 0xAB47BC, () -> PikminEntities.PURPLE_PIKMIN.get()),
    ICE("ice", "氷", 2, 0x81D4FA, () -> PikminEntities.ICE_PIKMIN.get()),
    WING("wing", "羽", 6, 0xEC407A, () -> PikminEntities.WING_PIKMIN.get()),
    GLOW("glow", "ヒカリ", 8, 0x8DF00C, () -> PikminEntities.GLOW_PIKMIN.get());

    private final String id;
    private final String displayName;
    private final int onionOrder;
    private final int onionRgb;
    private final Supplier<EntityType<? extends PikminEntity>> entityType;

    PikminColor(String id, String displayName, int onionOrder, int onionRgb,
                Supplier<EntityType<? extends PikminEntity>> entityType) {
        this.id = id;
        this.displayName = displayName;
        this.onionOrder = onionOrder;
        this.onionRgb = onionRgb;
        this.entityType = entityType;
    }

    // 保存やファイル名に使う名前(例: "red")
    public String getId() {
        return this.id;
    }

    // メッセージに使う名前(例: 「赤」)
    public String getDisplayName() {
        return this.displayName;
    }

    // オニヨンでの並び順(小さいほど下。黄0 → 白 → 水色 → 青3 → 黒 → 紫 → 桃 → 赤7)
    public int getOnionOrder() {
        return this.onionOrder;
    }

    // オニヨンやアイコンを塗る色(0xRRGGBB)
    public int getOnionRgb() {
        return this.onionRgb;
    }

    // オニヨンで出し入れする色か(ヒカリは、ヒカリヅカを使う)
    public boolean usesOnion() {
        return this != GLOW;
    }

    // 出し入れのときに使うEntityの種類
    public EntityType<? extends PikminEntity> getEntityType() {
        return this.entityType.get();
    }

    // 名前から色を探す。見つからなければ null
    @Nullable
    public static PikminColor fromId(String id) {
        for (PikminColor color : values()) {
            if (color.id.equals(id)) {
                return color;
            }
        }
        return null;
    }
}