package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pikmin.companions.PikminEntity;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

import software.bernie.geckolib.renderer.GeoEntityRenderer;

// 全色共通のRenderer
public class PikminRenderer<T extends PikminEntity> extends GeoEntityRenderer<T> {

    // 倒れたとき、体が地面に埋まらないように上げる高さ(ブロック)
    private static final double DOWNED_LIFT = 0.15D;

    // 赤・青・黄
    public PikminRenderer(EntityRendererProvider.Context context, String color) {
        super(context, new PikminModel<T>(color));
        this.withScale(PikminEntity.SIZE_SCALE);   // 大きさの倍率(ユーザーの指定: 試しに半分)
    }

    // 形やアニメーションが専用の色(岩など)
    public PikminRenderer(EntityRendererProvider.Context context, String color, String shape, String anim) {
        super(context, new PikminModel<T>(color, shape, anim));
        this.withScale(PikminEntity.SIZE_SCALE);   // 大きさの倍率(ユーザーの指定: 試しに半分)
    }

    // 埋まっているピクミンごとの、描くためだけの芽(世界には入れない)
    private final java.util.Map<T, com.pikmin.companions.PikminSproutEntity> buriedSprouts = new java.util.WeakHashMap<>();

    // ふつうに描いたあと、運んでいるアイテムを、頭の上に描く
    @Override
    public void render(T entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight) {
        if (entity.isBuried() && this.renderAsSprout(entity, partialTick, poseStack, bufferSource, packedLight)) {
            return;   // 地面に埋まっている: 芽の見た目(ユーザーの指定)
        }
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        poseStack.pushPose();
        poseStack.scale(PikminEntity.SIZE_SCALE, PikminEntity.SIZE_SCALE, PikminEntity.SIZE_SCALE);   // モデルと同じ倍率
        CarriedItemRender.render(entity, this.getGeoModel(), partialTick, poseStack, bufferSource, packedLight);
        poseStack.popPose();
        SleepRender.renderZzz(entity, partialTick, poseStack, bufferSource, packedLight);   // 眠っていたら「Zzz」
        SleepRender.renderStartle(entity, partialTick, poseStack, bufferSource, packedLight);   // 雷でびっくりしたら「!」
        // 係なら帽子(モデルと同じく、体の向き・倒れたときの向きをかけてから)
        if (WorkerHatRender.hasHat(entity)) {
            poseStack.pushPose();
            poseStack.scale(PikminEntity.SIZE_SCALE, PikminEntity.SIZE_SCALE, PikminEntity.SIZE_SCALE);   // モデルと同じ倍率
            float bodyYaw = net.minecraft.util.Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot);
            this.applyRotations(entity, poseStack, entity.tickCount + partialTick, bodyYaw, partialTick);
            WorkerHatRender.render(entity, this.getGeoModel(), poseStack, bufferSource, packedLight);
            poseStack.popPose();
        }
    }

    // 埋まっているピクミンを、芽(PikminSproutEntity の見た目)で描く。育ち具合はピクミンのまま
    private boolean renderAsSprout(T entity, float partialTick, PoseStack poseStack,
                                   MultiBufferSource bufferSource, int packedLight) {
        com.pikmin.companions.PikminSproutEntity sprout = this.buriedSprouts.get(entity);
        if (sprout == null) {
            sprout = com.pikmin.companions.PikminSprouts.SPROUT.get().create(entity.level());
            if (sprout == null) {
                return false;
            }
            this.buriedSprouts.put(entity, sprout);
        }
        sprout.setDisplay(entity.getPikminColor(), entity.getGrowthStage());
        sprout.setPos(entity.getX(), entity.getY(), entity.getZ());
        sprout.setYRot(entity.yBodyRot);
        sprout.yRotO = entity.yBodyRotO;
        sprout.tickCount = entity.tickCount;
        this.entityRenderDispatcher.getRenderer(sprout)
                .render(sprout, entity.yBodyRot, partialTick, poseStack, bufferSource, packedLight);
        return true;
    }

    // 倒れているときは、体を横に寝かせる(あおむけ)
    @Override
    protected void applyRotations(T animatable, PoseStack poseStack, float ageInTicks,
                                  float rotationYaw, float partialTick) {
        super.applyRotations(animatable, poseStack, ageInTicks, rotationYaw, partialTick);
        if (animatable.isDowned()) {
            poseStack.translate(0.0D, DOWNED_LIFT, 0.0D);
            poseStack.mulPose(Axis.XP.rotationDegrees(90.0F));
        } else {
            SleepRender.applyRelaxPose(animatable, poseStack, ageInTicks);   // 寝る・昼寝・座るの姿勢
        }
    }
}