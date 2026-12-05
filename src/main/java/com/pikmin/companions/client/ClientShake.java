package com.pikmin.companions.client;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import software.bernie.geckolib.event.GeoRenderEvent;

import com.pikmin.companions.PikminCompanionsMod;

// 画面側: 振動している敵の覚え書きと、描くときに左右へ細かく揺らす処理。
// マイクラのふつうの mob(RenderLivingEvent)と、GeckoLib で描く mob(チャッピー・ウジンコなど、GeoRenderEvent)の両方を揺らす
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, value = Dist.CLIENT)
public class ClientShake {

    // 揺れの大きさ(ブロック)
    private static final double AMPLITUDE = 0.06D;

    // 敵のID → 振動が終わる時刻(ゲーム時間)
    private static final Map<Integer, Long> SHAKING = new HashMap<>();

    public static void start(int entityId, int ticks) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            SHAKING.put(entityId, mc.level.getGameTime() + ticks);
        }
    }

    // マイクラのふつうの mob
    @SubscribeEvent
    public static void onRenderLiving(RenderLivingEvent.Pre<?, ?> event) {
        shake(event.getEntity(), event.getPoseStack(), event.getPartialTick());
    }

    // GeckoLib で描く mob(チャッピーなど。こちらは RenderLivingEvent が出ない)
    @SubscribeEvent
    public static void onRenderGeoEntity(GeoRenderEvent.Entity.Pre event) {
        shake(event.getEntity(), event.getPoseStack(), event.getPartialTick());
    }

    private static void shake(Entity entity, PoseStack poseStack, float partialTick) {
        if (SHAKING.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Long end = SHAKING.get(entity.getId());
        if (end == null) {
            return;
        }
        long now = mc.level.getGameTime();
        if (now >= end) {
            SHAKING.remove(entity.getId());
            return;
        }

        // 終わりに近づくほど、揺れが小さくなる
        double left = Math.min(1.0D, (end - now) / 10.0D);
        double t = (now + partialTick) * 3.0D;
        double dx = Math.sin(t * 2.3D) * AMPLITUDE * left;
        double dz = Math.cos(t * 3.1D) * AMPLITUDE * left;
        poseStack.translate(dx, 0.0D, dz);
    }
}
