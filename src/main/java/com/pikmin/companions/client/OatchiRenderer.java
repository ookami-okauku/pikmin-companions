package com.pikmin.companions.client;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pikmin.companions.OatchiEntity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

// オッチンの表示
public class OatchiRenderer extends GeoEntityRenderer<OatchiEntity> {

    // 表示の大きさの倍率(1.0 = 作ったモデルの大きさ)
    private static final float SCALE = 1.0F;

    // ---- くわえているアイテム(口の位置に描く) ----
    // あごのボーン(geo/oatchi の "jaw")の動きに合わせて描くので、頭やあごが動いても、口についてくる
    private static final String JAW_BONE = "jaw";
    // ★あごの付け根(pivot)から、アイテムの真ん中までの位置(モデルの1マス = 1/16ブロック)。
    //   Y: 下が -、Z: 前(鼻先)が -
    private static final float MOUTH_Y_PX = -1.25F;
    private static final float MOUTH_Z_PX = -2.0F;
    // ★アイテムの大きさ
    private static final float ITEM_SCALE = 0.6F;
    // ★アイテムの向き(度)。90 = 絵の面が横を向く(横から見たとき、くわえている物がよく見える)
    private static final float ITEM_YAW_DEGREES = 90.0F;

    public OatchiRenderer(EntityRendererProvider.Context context) {
        super(context, new OatchiModel());
        this.withScale(SCALE);
        this.shadowRadius = 0.8F * SCALE;   // 足元の影の大きさ
    }

    @Override
    public void render(OatchiEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight) {
        // あごの位置を、描くときに覚えてもらう(GeckoLib の「matrix を記録する」しくみ)
        GeoBone jaw = this.getGeoModel().getBone(JAW_BONE).orElse(null);
        if (jaw != null) {
            jaw.setTrackingMatrices(true);
        }
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        ItemStack stack = entity.getCarriedDisplay();
        if (jaw == null || stack.isEmpty() || entity.isInvisible()) {
            return;
        }
        // モデルを描き終わったあとで描く(モデルの描画の途中で、ほかの絵を描かない)
        poseStack.pushPose();
        poseStack.mulPoseMatrix(new Matrix4f(jaw.getLocalSpaceMatrix()));   // あごの付け根の位置・向き
        poseStack.translate(0.0D, MOUTH_Y_PX / 16.0F, MOUTH_Z_PX / 16.0F);
        poseStack.mulPose(Axis.YP.rotationDegrees(ITEM_YAW_DEGREES));
        poseStack.scale(ITEM_SCALE, ITEM_SCALE, ITEM_SCALE);
        Minecraft.getInstance().getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, packedLight,
                OverlayTexture.NO_OVERLAY, poseStack, bufferSource, entity.level(), entity.getId());
        poseStack.popPose();
    }
}
