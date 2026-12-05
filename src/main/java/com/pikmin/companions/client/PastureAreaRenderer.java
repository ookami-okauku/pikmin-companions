package com.pikmin.companions.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pikmin.companions.PastureArea;
import com.pikmin.companions.PastureClientData;
import com.pikmin.companions.PastureStakeItem;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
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

// 牧場の範囲を、画面に線と面で描く(畑の FarmAreaRenderer と同じ見せ方。牧場の杭を持っている人だけに見える。色はだいだい)。
// ・牧場: だいだいの箱 + 床のうすい面、上に「牧場 1 12×8」。チェストはだいだいの小さい箱と「牧場 1 のチェスト」
// ・1本目の杭のあと: 赤い柱と、見ている地面までの下見の枠(白。上限より大きければ赤)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, value = Dist.CLIENT)
public class PastureAreaRenderer {

    // ★色(赤・緑・青)
    private static final float[] PASTURE_COLOR = {1.0F, 0.6F, 0.25F};
    private static final float[] PREVIEW_COLOR = {1.0F, 1.0F, 1.0F};
    private static final float[] RED_COLOR = {1.0F, 0.3F, 0.25F};
    // ★文字の、箱の上からの高さ・チェストの箱のふくらみ・1本目の杭の柱
    private static final double LABEL_ABOVE = 1.2D;
    // ★杭の地面の高さに描く、うすい枠の高さ(ブロック)
    private static final double GROUND_LINE_HEIGHT = 0.05D;

    // 文字の高さ: 箱の上(高い箱だと見えないので、杭の地面から AreaHeight.DEFAULT_ABOVE 段より上には出さない)
    private static double labelY(int baseY, int yMax) {
        return Math.min(yMax, baseY + com.pikmin.companions.AreaHeight.DEFAULT_ABOVE) + 1 + LABEL_ABOVE;
    }
    private static final double CHEST_INFLATE = 0.05D;
    private static final double STAKE_HALF_WIDTH = 0.15D;
    private static final double STAKE_HEIGHT = 2.5D;
    // ★係のピクミンの頭の上の文字: 見える距離(ブロック)と、頭からの高さ
    private static final double WORKER_LABEL_RANGE = 48.0D;
    private static final double WORKER_LABEL_ABOVE = 0.6D;

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !(player.getMainHandItem().getItem() instanceof PastureStakeItem
                || player.getOffhandItem().getItem() instanceof PastureStakeItem)) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        List<PastureArea.Pasture> pastures = PastureClientData.getPastures();
        for (int i = 0; i < pastures.size(); i++) {
            PastureArea.Pasture f = pastures.get(i);
            // 設定した高さ(いちばん下〜いちばん上)の箱と、杭の地面の高さのうすい枠(ユーザーの指定)
            LevelingAreaRenderer.drawBox(pose, buffers,
                    new AABB(f.minX(), f.yMin(), f.minZ(), f.maxX() + 1, f.yMax() + 1, f.maxZ() + 1), PASTURE_COLOR);
            LevelingAreaRenderer.drawBox(pose, buffers,
                    new AABB(f.minX(), f.baseY() + 1, f.minZ(), f.maxX() + 1, f.baseY() + 1 + GROUND_LINE_HEIGHT, f.maxZ() + 1), PASTURE_COLOR);
            LevelingAreaRenderer.drawLabel(mc, pose, buffers,
                    Component.translatable("gui.pikmin_companions_mod.pasture.label", i + 1, f.sizeX(), f.sizeZ())
                            .append(linkSuffix(com.pikmin.companions.PikminEntity.WORK_PASTURE, f.id()))
                            .append(com.pikmin.companions.HomeClientData.stoppedSuffix(f.minX(), f.minZ(), f.maxX(), f.maxZ())),
                    (f.minX() + f.maxX() + 1) / 2.0D, labelY(f.baseY(), f.yMax()), (f.minZ() + f.maxZ() + 1) / 2.0D, PASTURE_COLOR);
            BlockPos chest = f.chest();
            if (chest != null && com.pikmin.companions.StorageClientData.warehouseNumber(com.pikmin.companions.PikminEntity.WORK_PASTURE, f.id()) == 0) {
                LevelingAreaRenderer.drawBox(pose, buffers, new AABB(chest).inflate(CHEST_INFLATE), PASTURE_COLOR);
                LevelingAreaRenderer.drawLabel(mc, pose, buffers,
                        Component.translatable("gui.pikmin_companions_mod.pasture.chest_label", i + 1),
                        chest.getX() + 0.5D, chest.getY() + 1.0D + LABEL_ABOVE * 0.5D, chest.getZ() + 0.5D, PASTURE_COLOR);
            }
        }

        BlockPos first = PastureClientData.getFirstStake();
        if (first != null) {
            LevelingAreaRenderer.drawBox(pose, buffers, new AABB(first.getX() + 0.5D - STAKE_HALF_WIDTH, first.getY() + 1.0D,
                    first.getZ() + 0.5D - STAKE_HALF_WIDTH, first.getX() + 0.5D + STAKE_HALF_WIDTH,
                    first.getY() + 1.0D + STAKE_HEIGHT, first.getZ() + 0.5D + STAKE_HALF_WIDTH), RED_COLOR);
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
                boolean tooBig = sizeX > PastureArea.MAX_SIZE || sizeZ > PastureArea.MAX_SIZE;
                float[] color = tooBig ? RED_COLOR : PREVIEW_COLOR;
                LevelingAreaRenderer.drawBox(pose, buffers, new AABB(minX, baseY + 1, minZ, maxX + 1,
                        baseY + 1 + PastureArea.HEIGHT_ABOVE, maxZ + 1), color);
                Component text = tooBig
                        ? Component.translatable("gui.pikmin_companions_mod.leveling.preview_too_big", sizeX, sizeZ,
                                PastureArea.MAX_SIZE, PastureArea.MAX_SIZE)
                        : Component.translatable("gui.pikmin_companions_mod.leveling.preview", sizeX, sizeZ);
                LevelingAreaRenderer.drawLabel(mc, pose, buffers, text, (minX + maxX + 1) / 2.0D,
                        baseY + 1 + PastureArea.HEIGHT_ABOVE + LABEL_ABOVE, (minZ + maxZ + 1) / 2.0D, color);
            }
        }

        // 係のピクミン: 頭の上に「畑 1 の係」(ユーザーの指定)
        List<PastureArea.Pasture> sites = PastureClientData.getPastures();
        for (com.pikmin.companions.PikminEntity p : mc.level.getEntitiesOfClass(com.pikmin.companions.PikminEntity.class,
                player.getBoundingBox().inflate(WORKER_LABEL_RANGE),
                e -> e.getWorkKind() == com.pikmin.companions.PikminEntity.WORK_PASTURE)) {
            // 持ち主は画面側に送られていないので、自分の畑・牧場の番号(id)と同じ係だけに出す
            int number = 0;
            for (int i = 0; i < sites.size(); i++) {
                if (sites.get(i).id() == p.getWorkSite()) {
                    number = i + 1;
                }
            }
            if (number == 0) {
                continue;   // ほかの人の係
            }
            Vec3 at = p.getPosition(event.getPartialTick());
            LevelingAreaRenderer.drawLabel(mc, pose, buffers,
                    Component.translatable("gui.pikmin_companions_mod.pasture.worker_label", number),
                    at.x, at.y + p.getBbHeight() + WORKER_LABEL_ABOVE, at.z, PASTURE_COLOR);
        }

        pose.popPose();
        buffers.endBatch(RenderType.debugFilledBox());
        buffers.endBatch(RenderType.lines());
        buffers.endBatch();
    }

    // 倉庫につながっていれば「 → 倉庫 2」
    private static Component linkSuffix(byte kind, long site) {
        int n = com.pikmin.companions.StorageClientData.warehouseNumber(kind, site);
        return n > 0 ? Component.translatable("gui.pikmin_companions_mod.storage.link_suffix", n) : Component.empty();
    }
}
