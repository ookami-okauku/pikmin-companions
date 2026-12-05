package com.pikmin.companions.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.StorageClientData;
import com.pikmin.companions.StorageData;
import com.pikmin.companions.StorageStakeItem;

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

// 倉庫の範囲を、画面に線と面で描く(畑の FarmAreaRenderer と同じ見せ方。保管庫の杭を持っている人だけに見える。色は青)。
// ・倉庫: 青の箱 + 床のうすい面、上に「倉庫 1 12×8　チェスト 4個」。倉庫の中の入れ物は、それぞれ青の小さい箱
// ・1本目の杭のあと: 赤い柱と、見ている地面までの下見の枠(白。上限より大きければ赤)
// ・杭で選んでいる倉庫は黄色で「(選択中)」。畑・牧場・木こりの範囲も、それぞれの色の枠と「畑 1 → 倉庫 2」(つながっていなければ「倉庫なし」)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, value = Dist.CLIENT)
public class StorageAreaRenderer {

    // ★色(赤・緑・青)
    private static final float[] STORAGE_COLOR = {0.35F, 0.6F, 1.0F};
    private static final float[] PREVIEW_COLOR = {1.0F, 1.0F, 1.0F};
    private static final float[] RED_COLOR = {1.0F, 0.3F, 0.25F};
    private static final float[] SELECTED_COLOR = {1.0F, 0.9F, 0.3F};
    private static final float[] FARM_COLOR = {0.35F, 1.0F, 0.35F};
    private static final float[] PASTURE_COLOR = {1.0F, 0.6F, 0.25F};
    private static final float[] LUMBER_COLOR = {0.75F, 0.5F, 0.3F};
    // ★文字の、箱の上からの高さ・チェストの箱のふくらみ・1本目の杭の柱
    private static final double LABEL_ABOVE = 1.2D;
    private static final double CHEST_INFLATE = 0.05D;
    private static final double STAKE_HALF_WIDTH = 0.15D;
    private static final double STAKE_HEIGHT = 2.5D;

    private static boolean holdsStake(LocalPlayer player) {
        return player.getMainHandItem().getItem() instanceof StorageStakeItem
                || player.getOffhandItem().getItem() instanceof StorageStakeItem;
    }

    // 持っている保管庫の杭で選んでいる倉庫の id(なければ 0)
    private static long selectedWarehouse(LocalPlayer player) {
        for (net.minecraft.world.item.ItemStack stack : new net.minecraft.world.item.ItemStack[]{player.getMainHandItem(), player.getOffhandItem()}) {
            if (stack.getItem() instanceof StorageStakeItem && stack.hasTag() && stack.getTag().contains(StorageStakeItem.SELECTED_KEY)) {
                return stack.getTag().getLong(StorageStakeItem.SELECTED_KEY);
            }
        }
        return 0L;
    }

    // 畑・牧場・木こりの範囲の枠と「畑 1 → 倉庫 2」
    private static void drawArea(Minecraft mc, PoseStack pose, MultiBufferSource.BufferSource buffers, int minX, int minZ,
                                 int maxX, int maxZ, int baseY, int yMax, float[] color, Component name, byte kind, long site) {
        LevelingAreaRenderer.drawBox(pose, buffers, new AABB(minX, baseY + 1, minZ, maxX + 1, yMax + 1, maxZ + 1), color);
        int n = StorageClientData.warehouseNumber(kind, site);
        Component text = name.copy().append(n > 0
                ? Component.translatable("gui.pikmin_companions_mod.storage.link_suffix", n)
                : Component.translatable("gui.pikmin_companions_mod.storage.no_link"));
        LevelingAreaRenderer.drawLabel(mc, pose, buffers, text, (minX + maxX + 1) / 2.0D, yMax + 1 + LABEL_ABOVE,
                (minZ + maxZ + 1) / 2.0D, color);
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !holdsStake(player)) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        long selected = selectedWarehouse(player);
        List<StorageData.Warehouse> list = StorageClientData.getWarehouses();
        for (int i = 0; i < list.size(); i++) {
            StorageData.Warehouse w = list.get(i);
            boolean isSelected = w.id() == selected;
            float[] color = isSelected ? SELECTED_COLOR : STORAGE_COLOR;
            LevelingAreaRenderer.drawBox(pose, buffers,
                    new AABB(w.minX(), w.baseY() + 1, w.minZ(), w.maxX() + 1, w.yMax() + 1, w.maxZ() + 1), color);
            List<BlockPos> chests = StorageData.chestsIn(mc.level, w);
            for (BlockPos chest : chests) {
                LevelingAreaRenderer.drawBox(pose, buffers, new AABB(chest).inflate(CHEST_INFLATE), color);
            }
            Component label = Component.translatable("gui.pikmin_companions_mod.storage.label", i + 1, w.sizeX(), w.sizeZ(), chests.size())
                    .append(com.pikmin.companions.HomeClientData.stoppedSuffix(w.minX(), w.minZ(), w.maxX(), w.maxZ()));
            if (isSelected) {
                label = label.copy().append(Component.translatable("gui.pikmin_companions_mod.storage.selected"));
            }
            LevelingAreaRenderer.drawLabel(mc, pose, buffers, label,
                    (w.minX() + w.maxX() + 1) / 2.0D, w.yMax() + 1 + LABEL_ABOVE, (w.minZ() + w.maxZ() + 1) / 2.0D, color);
        }

        // 畑・牧場・木こりの範囲(つなぐ相手)
        List<com.pikmin.companions.FarmArea.Farm> farms = com.pikmin.companions.FarmClientData.getFarms();
        for (int i = 0; i < farms.size(); i++) {
            com.pikmin.companions.FarmArea.Farm f = farms.get(i);
            drawArea(mc, pose, buffers, f.minX(), f.minZ(), f.maxX(), f.maxZ(), f.yMin() - 1, f.yMax(), FARM_COLOR,
                    Component.translatable("gui.pikmin_companions_mod.storage.area_farm", i + 1),
                    com.pikmin.companions.PikminEntity.WORK_FARM, f.id());
        }
        List<com.pikmin.companions.PastureArea.Pasture> pastures = com.pikmin.companions.PastureClientData.getPastures();
        for (int i = 0; i < pastures.size(); i++) {
            com.pikmin.companions.PastureArea.Pasture p = pastures.get(i);
            drawArea(mc, pose, buffers, p.minX(), p.minZ(), p.maxX(), p.maxZ(), p.yMin() - 1, p.yMax(), PASTURE_COLOR,
                    Component.translatable("gui.pikmin_companions_mod.storage.area_pasture", i + 1),
                    com.pikmin.companions.PikminEntity.WORK_PASTURE, p.id());
        }
        List<com.pikmin.companions.LumberData.Forest> forests = com.pikmin.companions.LumberClientData.getForests();
        for (int i = 0; i < forests.size(); i++) {
            com.pikmin.companions.LumberData.Forest f = forests.get(i);
            drawArea(mc, pose, buffers, f.minX(), f.minZ(), f.maxX(), f.maxZ(), f.yMin() - 1, f.yMax(), LUMBER_COLOR,
                    Component.translatable("gui.pikmin_companions_mod.storage.area_lumber", i + 1),
                    com.pikmin.companions.PikminEntity.WORK_LUMBER, f.id());
        }

        BlockPos first = StorageClientData.getFirstStake();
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
                boolean tooBig = sizeX > StorageData.MAX_SIZE || sizeZ > StorageData.MAX_SIZE;
                float[] color = tooBig ? RED_COLOR : PREVIEW_COLOR;
                LevelingAreaRenderer.drawBox(pose, buffers, new AABB(minX, baseY + 1, minZ, maxX + 1,
                        baseY + 1 + StorageData.DEFAULT_HEIGHT, maxZ + 1), color);
                Component text = tooBig
                        ? Component.translatable("gui.pikmin_companions_mod.leveling.preview_too_big", sizeX, sizeZ,
                                StorageData.MAX_SIZE, StorageData.MAX_SIZE)
                        : Component.translatable("gui.pikmin_companions_mod.leveling.preview", sizeX, sizeZ);
                LevelingAreaRenderer.drawLabel(mc, pose, buffers, text, (minX + maxX + 1) / 2.0D,
                        baseY + 1 + StorageData.DEFAULT_HEIGHT + LABEL_ABOVE, (minZ + maxZ + 1) / 2.0D, color);
            }
        }

        pose.popPose();
        buffers.endBatch(RenderType.debugFilledBox());
        buffers.endBatch(RenderType.lines());
        buffers.endBatch();
    }
}
