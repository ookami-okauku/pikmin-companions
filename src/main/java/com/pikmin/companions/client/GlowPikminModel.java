package com.pikmin.companions.client;

import com.pikmin.companions.GlowPikminEntity;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.resources.ResourceLocation;

// ヒカリピクミンのモデル。育ち具合(葉・つぼみ・花)で、テクスチャを切り替える
public class GlowPikminModel extends PikminModel<GlowPikminEntity> {

    private static final ResourceLocation BUD_TEXTURE = new ResourceLocation(
            PikminCompanionsMod.MODID, "textures/entity/glow_pikmin_bud.png");
    private static final ResourceLocation FLOWER_TEXTURE = new ResourceLocation(
            PikminCompanionsMod.MODID, "textures/entity/glow_pikmin_flower.png");

    public GlowPikminModel() {
        // テクスチャ(葉)・形・アニメーションが、すべて専用
        super("glow", "glow", "glow");
    }

    @Override
    public ResourceLocation getTextureResource(GlowPikminEntity entity) {
        if (entity.isEyesClosed()) {
            return super.getTextureResource(entity);   // 寝ているときは目を閉じた絵(PikminModel)
        }
        return switch (entity.getGrowthStage()) {
            case GlowPikminEntity.STAGE_BUD -> BUD_TEXTURE;
            case GlowPikminEntity.STAGE_FLOWER -> FLOWER_TEXTURE;
            default -> super.getTextureResource(entity);
        };
    }
}
