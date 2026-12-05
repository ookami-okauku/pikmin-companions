package com.pikmin.companions.client;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.pikmin.companions.IceFreeze;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 氷ピクミンで凍るまでの回数を、敵の頭の上に、水色の円グラフで見せる(ユーザーの指定)。
// サーバーが IceGaugePacket で回数を知らせてくる。凍ったとき・しばらく殴られないとき(数え直し)は消える
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, value = Dist.CLIENT)
public final class IceFreezeGauge {

    // ★円の大きさ(半径、ブロック)と、敵の頭からの高さ(ブロック)
    private static final float RADIUS = 0.3F;
    private static final double ABOVE_HEAD = 0.5D;
    // ★ふち(白)の太さ(ブロック)と、円をなめらかにする分け数
    private static final float BORDER = 0.03F;
    private static final int SEGMENTS = 48;
    // ★色(赤・緑・青・不透明さ。0〜1): 進んだところ = 水色、まだのところ = 暗い色、ふち = 白
    private static final float[] FILL = {0.45F, 0.85F, 1.0F, 0.95F};
    private static final float[] BACK = {0.08F, 0.12F, 0.2F, 0.6F};
    private static final float[] RIM = {1.0F, 1.0F, 1.0F, 0.85F};

    // 敵のエンティティ番号 → 回数と、最後に殴られた時刻(画面側の時刻)
    private static final Map<Integer, long[]> GAUGES = new HashMap<>();

    private IceFreezeGauge() {
    }

    // サーバーから知らせが来たとき(0 なら消す)
    public static void set(int entityId, int hits) {
        ClientLevel level = Minecraft.getInstance().level;
        if (hits <= 0 || level == null) {
            GAUGES.remove(entityId);
            return;
        }
        GAUGES.put(entityId, new long[] {hits, level.getGameTime()});
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || GAUGES.isEmpty()) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            GAUGES.clear();
            return;
        }
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        PoseStack poseStack = event.getPoseStack();
        float partialTick = event.getPartialTick();
        long now = level.getGameTime();

        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);   // 重ねて描く(あとから描いたものが上に見える)

        Iterator<Map.Entry<Integer, long[]>> it = GAUGES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, long[]> entry = it.next();
            Entity entity = level.getEntity(entry.getKey());
            long[] data = entry.getValue();
            // 敵がいなくなった・しばらく殴られていない(サーバーでも数え直しになる)なら、消す
            if (entity == null || !entity.isAlive() || now - data[1] > IceFreeze.HIT_WINDOW_TICKS) {
                it.remove();
                continue;
            }
            float progress = Mth.clamp(data[0] / (float) IceFreeze.HITS_TO_FREEZE, 0.0F, 1.0F);

            double x = Mth.lerp(partialTick, entity.xo, entity.getX()) - cam.x;
            double y = Mth.lerp(partialTick, entity.yo, entity.getY()) + entity.getBbHeight() + ABOVE_HEAD - cam.y;
            double z = Mth.lerp(partialTick, entity.zo, entity.getZ()) - cam.z;
            poseStack.pushPose();
            poseStack.translate(x, y, z);
            poseStack.mulPose(camera.rotation());   // いつも、こちらを向く
            poseStack.scale(-1.0F, 1.0F, 1.0F);     // 右がプラスになるように(名前の表示と同じ向きに合わせる)
            Matrix4f matrix = poseStack.last().pose();

            drawSector(matrix, RADIUS + BORDER, 1.0F, RIM);   // ふち
            drawSector(matrix, RADIUS, 1.0F, BACK);           // まだのところ
            drawSector(matrix, RADIUS, progress, FILL);       // 進んだところ(真上から時計まわり)
            poseStack.popPose();
        }

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    // 真上から時計まわりに、fraction(0〜1)ぶんの扇形を描く
    private static void drawSector(Matrix4f matrix, float radius, float fraction, float[] color) {
        int steps = Math.max(1, Math.round(SEGMENTS * fraction));
        if (fraction <= 0.0F) {
            return;
        }
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
        buffer.vertex(matrix, 0.0F, 0.0F, 0.0F).color(color[0], color[1], color[2], color[3]).endVertex();
        for (int i = 0; i <= steps; i++) {
            double angle = Math.PI / 2.0D - (Math.PI * 2.0D) * fraction * i / steps;
            buffer.vertex(matrix, (float) Math.cos(angle) * radius, (float) Math.sin(angle) * radius, 0.0F)
                    .color(color[0], color[1], color[2], color[3]).endVertex();
        }
        BufferUploader.drawWithShader(buffer.end());
    }
}
