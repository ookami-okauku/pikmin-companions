package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pikmin.companions.PikminEntity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;

// ピクミンが運んでいるアイテムを、上げた両手の上(頭の上)に描く。PikminRenderer・GlowPikminRenderer から呼ぶ
public final class CarriedItemRender {

    // ★腕の長さ(モデルの1マス = 1/16ブロック)。手の高さ = 腕の付け根の高さ + これ
    private static final float ARM_LENGTH_PX = 4.0F;
    // ★手の高さから、さらに上げる高さ(ブロック。アイテムの真ん中の位置)
    private static final float ABOVE_HANDS = 0.12F;
    // ★アイテムの大きさ
    private static final float ITEM_SCALE = 0.45F;
    // ★帽子をかぶっているとき: 帽子のいちばん上から、この高さ(ブロック)上にアイテムの真ん中を置く(帽子にのせる感じ。
    //   アイテムの絵の高さの半分くらい。前はアイテムの大きさ × 0.55 で、浮いて見えた)
    private static final float ABOVE_HAT = 0.1F;
    // 腕が見つからないモデルのときの、アイテムの高さ(ピクミンの背の高さに対する割合)
    private static final float FALLBACK_HEIGHT_RATIO = 0.9F;

    private CarriedItemRender() {
    }

    public static <T extends PikminEntity> void render(T pikmin, GeoModel<T> model, float partialTick,
                                                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        ItemStack stack = pikmin.getCarriedDisplay();
        // 寝ている・昼寝の間は描かない(持ったまま寝る子の上に、アイテムが浮いて見えた。持っている物はそのまま、起きたらまた見える)
        if (stack.isEmpty() || pikmin.isDowned() || pikmin.isLyingDown()) {
            return;
        }
        // 手の高さ: モデルの腕の付け根の高さから決める(色ごとに背の高さがちがうため)
        float y = model.getBone("left_arm")
                .map(GeoBone::getPivotY)
                .map(pivot -> (pivot + ARM_LENGTH_PX) / 16.0F + ABOVE_HANDS)
                .orElse(pikmin.getBbHeight() * FALLBACK_HEIGHT_RATIO);

        // 係で帽子をかぶっているときは、帽子に隠れないように、帽子の上に描く(ユーザーの指定)
        if (WorkerHatRender.hasHat(pikmin)) {
            float[] fit = WorkerHatRender.fitOf(pikmin.getPikminColor());
            float hatTop = model.getBone("leaf_stem")
                    .map(stem -> (stem.getPivotY() - fit[1] + WorkerHatRender.hatTopPx(pikmin) * fit[0]) / 16.0F)
                    .orElse(pikmin.getBbHeight());
            y = Math.max(y, hatTop + ABOVE_HAT);
        }
        float bodyYaw = Mth.rotLerp(partialTick, pikmin.yBodyRotO, pikmin.yBodyRot);
        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        poseStack.translate(0.0D, y, 0.0D);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));   // 絵の表が、ピクミンの前を向くように
        poseStack.scale(ITEM_SCALE, ITEM_SCALE, ITEM_SCALE);
        Minecraft.getInstance().getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, packedLight,
                OverlayTexture.NO_OVERLAY, poseStack, buffer, pikmin.level(), pikmin.getId());
        poseStack.popPose();
    }
}
