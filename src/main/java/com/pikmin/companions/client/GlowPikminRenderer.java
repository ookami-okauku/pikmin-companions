package com.pikmin.companions.client;

import com.pikmin.companions.PikminEntity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pikmin.companions.GlowPikminEntity;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.BlockPos;

import software.bernie.geckolib.renderer.GeoEntityRenderer;

// ヒカリピクミンの表示。暗い場所でも、明るく見える
public class GlowPikminRenderer extends GeoEntityRenderer<GlowPikminEntity> {

    // 倒れたとき、体が地面に埋まらないように上げる高さ(ブロック)
    private static final double DOWNED_LIFT = 0.15D;

    public GlowPikminRenderer(EntityRendererProvider.Context context) {
        super(context, new GlowPikminModel());
        this.withScale(PikminEntity.SIZE_SCALE);   // 大きさの倍率(ユーザーの指定: 試しに半分)
    }

    // まわりの明るさに関係なく、いちばん明るい状態で描く
    @Override
    protected int getBlockLightLevel(GlowPikminEntity entity, BlockPos pos) {
        return 15;
    }

    // ふつうに描いたあと、運んでいるアイテムを、頭の上に描く(PikminRenderer と同じ)
    @Override
    public void render(GlowPikminEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight) {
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

    // 倒れているときは、体を横に寝かせる(PikminRenderer と同じ)
    @Override
    protected void applyRotations(GlowPikminEntity animatable, PoseStack poseStack, float ageInTicks,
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