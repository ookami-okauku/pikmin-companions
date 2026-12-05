package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pikmin.companions.HomeBase;
import com.pikmin.companions.HomeClientData;
import com.pikmin.companions.HomeStakeItem;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.PikminEntity;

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

// 拠点を画面に描く(拠点の杭を持っている人だけ。色はピンク)。
// ・拠点: ピンクの箱(地面から BOX_HEIGHT)と「拠点 64×64 住人 5・係 3」、住人・係の頭の上に「住人」
// ・1本目の杭のあと: 赤い柱と、見ている地面までの下見の枠(白。上限より大きければ赤)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, value = Dist.CLIENT)
public class HomeAreaRenderer {

    // ★色(赤・緑・青)・箱の高さ・文字の高さ・1本目の杭の柱・住人の文字が見える距離
    private static final float[] HOME_COLOR = {0.93F, 0.47F, 0.67F};
    private static final float[] PREVIEW_COLOR = {1.0F, 1.0F, 1.0F};
    private static final float[] RED_COLOR = {1.0F, 0.3F, 0.25F};
    private static final int BOX_HEIGHT = 8;
    private static final double LABEL_ABOVE = 1.2D;
    // ★杭の地面の高さに描く、うすい枠の高さ・高さの文字を拠点の文字からどれだけ下に書くか(ブロック)
    private static final double GROUND_LINE_HEIGHT = 0.05D;
    private static final double HEIGHT_LABEL_GAP = 0.4D;
    private static final double STAKE_HALF_WIDTH = 0.15D;
    private static final double STAKE_HEIGHT = 2.5D;
    private static final double RESIDENT_LABEL_RANGE = 48.0D;
    private static final double RESIDENT_LABEL_ABOVE = 0.6D;

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !(player.getMainHandItem().getItem() instanceof HomeStakeItem
                || player.getOffhandItem().getItem() instanceof HomeStakeItem)) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        HomeBase.Base base = HomeClientData.getBase();
        if (base != null) {
            // 本当の高さ(下 below 〜 上 above)の箱(ユーザーの指定)と、杭の地面の高さのうすい面(どこが地面か分かるように)
            LevelingAreaRenderer.drawBox(pose, buffers, new AABB(base.minX(), base.yMin(), base.minZ(),
                    base.maxX() + 1, base.yMax() + 1, base.maxZ() + 1), HOME_COLOR);
            LevelingAreaRenderer.drawBox(pose, buffers, new AABB(base.minX(), base.baseY() + 1, base.minZ(),
                    base.maxX() + 1, base.baseY() + 1 + GROUND_LINE_HEIGHT, base.maxZ() + 1), HOME_COLOR);
            // 文字は、高い箱の上だと見えないので、いままでどおり地面の少し上
            double labelX = (base.minX() + base.maxX() + 1) / 2.0D;
            double labelZ = (base.minZ() + base.maxZ() + 1) / 2.0D;
            LevelingAreaRenderer.drawLabel(mc, pose, buffers,
                    Component.translatable("gui.pikmin_companions_mod.home.label", base.sizeX(), base.sizeZ(),
                            HomeClientData.getResidents(), HomeClientData.getWorkers()),
                    labelX, base.baseY() + 1 + BOX_HEIGHT + LABEL_ABOVE, labelZ, HOME_COLOR);
            LevelingAreaRenderer.drawLabel(mc, pose, buffers,
                    Component.translatable("gui.pikmin_companions_mod.home.height_label", base.below(), base.above()),
                    labelX, base.baseY() + 1 + BOX_HEIGHT + LABEL_ABOVE - HEIGHT_LABEL_GAP, labelZ, HOME_COLOR);
            // 住人・係の頭の上に「住人」(持ち主は画面側に送られていないので、拠点の中にいる住人だけ)
            for (PikminEntity p : mc.level.getEntitiesOfClass(PikminEntity.class, player.getBoundingBox().inflate(RESIDENT_LABEL_RANGE),
                    e -> e.isResident() && base.isInside(e.getX(), e.getY(), e.getZ(), HomeBase.GUARD_MARGIN))) {
                Vec3 at = p.getPosition(event.getPartialTick());
                LevelingAreaRenderer.drawLabel(mc, pose, buffers,
                        Component.translatable("gui.pikmin_companions_mod.home.resident_label"),
                        at.x, at.y + p.getBbHeight() + RESIDENT_LABEL_ABOVE + (p.isWorker() ? 0.3D : 0.0D), at.z, HOME_COLOR);
            }
        }

        BlockPos first = HomeClientData.getFirstStake();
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
                boolean tooBig = sizeX > HomeBase.MAX_SIZE || sizeZ > HomeBase.MAX_SIZE;
                float[] color = tooBig ? RED_COLOR : PREVIEW_COLOR;
                LevelingAreaRenderer.drawBox(pose, buffers, new AABB(minX, baseY + 1, minZ, maxX + 1, baseY + 1 + BOX_HEIGHT, maxZ + 1), color);
                Component text = tooBig
                        ? Component.translatable("gui.pikmin_companions_mod.leveling.preview_too_big", sizeX, sizeZ,
                                HomeBase.MAX_SIZE, HomeBase.MAX_SIZE)
                        : Component.translatable("gui.pikmin_companions_mod.leveling.preview", sizeX, sizeZ);
                LevelingAreaRenderer.drawLabel(mc, pose, buffers, text, (minX + maxX + 1) / 2.0D,
                        baseY + 1 + BOX_HEIGHT + LABEL_ABOVE, (minZ + maxZ + 1) / 2.0D, color);
            }
        }

        pose.popPose();
        buffers.endBatch(RenderType.debugFilledBox());
        buffers.endBatch(RenderType.lines());
        buffers.endBatch();
    }
}
