package com.pikmin.companions.client;

import java.util.List;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pikmin.companions.LevelingArea;
import com.pikmin.companions.LevelingClientData;
import com.pikmin.companions.LevelingStakeItem;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 整地の範囲を、画面に線と面で描く(ユーザーの指定: 範囲をわかりやすく。前はパーティクルの点線だった)。
// 整地の杭を持っている人だけに見える。中身はサーバーから届く LevelingClientData
// ・予約した範囲: 線の箱 + 床にうすい色の面。作業中は黄色、待っているものは水色。上に「1 作業中（削る） 12×8」
// ・1本目の杭を打ったあと: 赤い柱の目印と、見ている地面までの下見の枠(白。上限より大きければ赤と「大きすぎる」)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, value = Dist.CLIENT)
public class LevelingAreaRenderer {

    // ★色(赤・緑・青)
    private static final float[] ACTIVE_COLOR = {1.0F, 0.85F, 0.2F};    // 作業中(黄色)
    private static final float[] WAITING_COLOR = {0.4F, 0.8F, 1.0F};    // 待っている(水色)
    private static final float[] PREVIEW_COLOR = {1.0F, 1.0F, 1.0F};    // 下見(白)
    private static final float[] TOO_BIG_COLOR = {1.0F, 0.3F, 0.25F};   // 大きすぎる・1本目の杭(赤)
    // ★床の面のこさ(0〜1)と、面の厚み(ブロック)
    private static final float FLOOR_ALPHA = 0.22F;
    private static final double FLOOR_THICKNESS = 0.02D;
    // ★文字の大きさと、範囲の上からの高さ(ブロック)
    private static final float LABEL_SCALE = 0.04F;
    private static final double LABEL_ABOVE = 1.2D;
    // ★1本目の杭の目印の柱(太さ・高さ)
    private static final double STAKE_HALF_WIDTH = 0.15D;
    private static final double STAKE_HEIGHT = 2.5D;
    // ★チェストの箱のふくらみ
    private static final double CHEST_INFLATE = 0.05D;

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !(player.getMainHandItem().getItem() instanceof LevelingStakeItem
                || player.getOffhandItem().getItem() instanceof LevelingStakeItem)) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        // 予約した範囲
        List<LevelingArea.Area> areas = LevelingClientData.getAreas();
        for (int i = 0; i < areas.size(); i++) {
            LevelingArea.Area a = areas.get(i);
            float[] color = i == 0 ? ACTIVE_COLOR : WAITING_COLOR;
            AABB box = new AABB(a.minX(), a.yMin(), a.minZ(), a.maxX() + 1, a.yMax() + 1, a.maxZ() + 1);
            drawBox(pose, buffers, box, color);
            Component mode = Component.translatable("gui.pikmin_companions_mod.leveling.mode." + a.mode().name().toLowerCase());
            Component state = Component.translatable(i == 0 ? "gui.pikmin_companions_mod.leveling.active"
                    : "gui.pikmin_companions_mod.leveling.waiting");
            drawLabel(mc, pose, buffers, Component.translatable("gui.pikmin_companions_mod.leveling.label",
                            i + 1, state, mode, a.sizeX(), a.sizeZ()),
                    (a.minX() + a.maxX() + 1) / 2.0D, Math.max(a.yMax() + 1, a.baseY() + 1) + LABEL_ABOVE,
                    (a.minZ() + a.maxZ() + 1) / 2.0D, color);
        }

        // 整地のチェスト(ユーザーの指定: 畑のチェストのようにわかりやすく): 黄色の箱と文字
        BlockPos chest = LevelingClientData.getChest();
        if (chest != null) {
            drawBox(pose, buffers, new AABB(chest).inflate(CHEST_INFLATE), ACTIVE_COLOR);
            drawLabel(mc, pose, buffers, Component.translatable(LevelingClientData.isToChest()
                            ? "gui.pikmin_companions_mod.leveling.chest_label_delivery"
                            : "gui.pikmin_companions_mod.leveling.chest_label_fill"),
                    chest.getX() + 0.5D, chest.getY() + 1.0D + LABEL_ABOVE * 0.5D, chest.getZ() + 0.5D, ACTIVE_COLOR);
        }

        // 1本目の杭と、2本目を打つ前の下見
        BlockPos first = LevelingClientData.getFirstStake();
        if (first != null) {
            drawBox(pose, buffers, new AABB(first.getX() + 0.5D - STAKE_HALF_WIDTH, first.getY() + 1.0D,
                    first.getZ() + 0.5D - STAKE_HALF_WIDTH, first.getX() + 0.5D + STAKE_HALF_WIDTH,
                    first.getY() + 1.0D + STAKE_HEIGHT, first.getZ() + 0.5D + STAKE_HALF_WIDTH), TOO_BIG_COLOR);
            HitResult hit = mc.hitResult;
            if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
                BlockPos to = blockHit.getBlockPos();
                int minX = Math.min(first.getX(), to.getX());
                int maxX = Math.max(first.getX(), to.getX());
                int minZ = Math.min(first.getZ(), to.getZ());
                int maxZ = Math.max(first.getZ(), to.getZ());
                int baseY = Math.min(first.getY(), to.getY());
                int sizeX = maxX - minX + 1;
                int sizeZ = maxZ - minZ + 1;
                int max = LevelingClientData.getMaxSize();
                boolean tooBig = sizeX > max || sizeZ > max;
                float[] color = tooBig ? TOO_BIG_COLOR : PREVIEW_COLOR;
                drawBox(pose, buffers, new AABB(minX, baseY + 1, minZ, maxX + 1,
                        baseY + 1 + LevelingClientData.getDefaultHeight(), maxZ + 1), color);
                Component text = tooBig
                        ? Component.translatable("gui.pikmin_companions_mod.leveling.preview_too_big", sizeX, sizeZ, max, max)
                        : Component.translatable("gui.pikmin_companions_mod.leveling.preview", sizeX, sizeZ);
                drawLabel(mc, pose, buffers, text, (minX + maxX + 1) / 2.0D,
                        baseY + 1 + LevelingClientData.getDefaultHeight() + LABEL_ABOVE, (minZ + maxZ + 1) / 2.0D, color);
            }
        }

        pose.popPose();
        buffers.endBatch(RenderType.debugFilledBox());
        buffers.endBatch(RenderType.lines());
        buffers.endBatch();
    }

    // 線の箱と、床のうすい面
    static void drawBox(PoseStack pose, MultiBufferSource buffers, AABB box, float[] c) {
        LevelRenderer.addChainedFilledBoxVertices(pose, buffers.getBuffer(RenderType.debugFilledBox()),
                box.minX, box.minY, box.minZ, box.maxX, box.minY + FLOOR_THICKNESS, box.maxZ, c[0], c[1], c[2], FLOOR_ALPHA);
        LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), box, c[0], c[1], c[2], 1.0F);
    }

    // カメラのほうを向いた文字(壁ごしにも見える)
    static void drawLabel(Minecraft mc, PoseStack pose, MultiBufferSource buffers, Component text,
                                  double x, double y, double z, float[] c) {
        Font font = mc.font;
        pose.pushPose();
        pose.translate(x, y, z);
        pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        pose.scale(-LABEL_SCALE, -LABEL_SCALE, LABEL_SCALE);
        Matrix4f matrix = pose.last().pose();
        int rgb = ((int) (c[0] * 255) << 16) | ((int) (c[1] * 255) << 8) | (int) (c[2] * 255);
        font.drawInBatch(text, -font.width(text) / 2.0F, 0.0F, 0xFF000000 | rgb, false, matrix, buffers,
                Font.DisplayMode.SEE_THROUGH, 0x55000000, 0xF000F0);
        pose.popPose();
    }
}
