package com.pikmin.companions.client;

import org.joml.Matrix3f;
import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.PikminSoulEntity;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

// 魂を、プレイヤーの方を向く板として、半透明・明るく・だんだん大きく描く
public class PikminSoulRenderer extends EntityRenderer<PikminSoulEntity> {

    private static final ResourceLocation TEXTURE =
            new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/pikmin_soul.png");

    // 大きさ(ブロック)。昇るにつれて、START から END まで大きくなる
    private static final float START_SIZE = 0.5F;
    private static final float END_SIZE = 1.4F;

    // いちばん濃いときの不透明度(1.0で、完全に不透明)
    private static final float MAX_ALPHA = 0.8F;

    // ピクミンの色を、どれだけ白に寄せるか(大きいほど、明るく白っぽい)
    private static final float WHITEN = 0.35F;

    public PikminSoulRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
    }

    @Override
    public ResourceLocation getTextureLocation(PikminSoulEntity entity) {
        return TEXTURE;
    }

    @Override
    public void render(PikminSoulEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        float age = entity.tickCount + partialTick;

        // だんだん大きくする
        float progress = Mth.clamp(age / PikminSoulEntity.LIFE_TICKS, 0.0F, 1.0F);
        float size = Mth.lerp(progress, START_SIZE, END_SIZE);

        // 最後の FADE_TICKS で、だんだん透明にする
        float left = PikminSoulEntity.LIFE_TICKS - age;
        float fade = Mth.clamp(left / PikminSoulEntity.FADE_TICKS, 0.0F, 1.0F);
        int alpha = (int) (fade * MAX_ALPHA * 255.0F);

        // ピクミンの色で染める(少し白に寄せて、明るくする)
        int rgb = entity.getColor();
        int r = whiten((rgb >> 16) & 255);
        int g = whiten((rgb >> 8) & 255);
        int b = whiten(rgb & 255);

        poseStack.pushPose();
        poseStack.translate(0.0D, 0.3D, 0.0D);
        // カメラ(プレイヤー)の正面を向ける
        poseStack.mulPose(this.entityRenderDispatcher.cameraOrientation());
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
        poseStack.scale(size, size, size);

        PoseStack.Pose pose = poseStack.last();
        Matrix4f matrix = pose.pose();
        Matrix3f normal = pose.normal();
        VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucent(TEXTURE));

        // 明るさは、いつも最大(夜でも光って見える)
        int light = LightTexture.FULL_BRIGHT;
        vertex(vc, matrix, normal, -0.5F, -0.5F, 0.0F, 1.0F, r, g, b, alpha, light);
        vertex(vc, matrix, normal, 0.5F, -0.5F, 1.0F, 1.0F, r, g, b, alpha, light);
        vertex(vc, matrix, normal, 0.5F, 0.5F, 1.0F, 0.0F, r, g, b, alpha, light);
        vertex(vc, matrix, normal, -0.5F, 0.5F, 0.0F, 0.0F, r, g, b, alpha, light);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    private static int whiten(int c) {
        return (int) (c + (255 - c) * WHITEN);
    }

    private static void vertex(VertexConsumer vc, Matrix4f matrix, Matrix3f normal,
                               float x, float y, float u, float v,
                               int r, int g, int b, int a, int light) {
        vc.vertex(matrix, x, y, 0.0F)
                .color(r, g, b, a)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(normal, 0.0F, 1.0F, 0.0F)
                .endVertex();
    }
}