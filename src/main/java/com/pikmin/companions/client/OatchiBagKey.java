package com.pikmin.companions.client;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;
import com.pikmin.companions.CycleTargetPacket;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.PikminNetwork;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// オッチンまわりのキー。「対象を切り替える」キー(初期設定は V。設定のコントロールで変えられる)。
// (オッチンのバッグは、ユーザーの指定でなくした。クラスの名前は、そのまま)
public class OatchiBagKey {

    // 「対象を切り替える」キー(初期設定は V)。乗っているときでも、使える
    public static final KeyMapping CYCLE_TARGET = new KeyMapping(
            "key.pikmin_companions_mod.cycle_target",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_V,
            "key.categories.pikmin_companions_mod");

    // キーの登録
    @Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID,
            bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class Register {
        @SubscribeEvent
        public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
            event.register(CYCLE_TARGET);
        }
    }

    // キーが押されたら、サーバーに伝える
    @Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID,
            bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static class Tick {
        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            while (CYCLE_TARGET.consumeClick()) {
                if (mc.player != null && mc.screen == null) {
                    PikminNetwork.CHANNEL.sendToServer(new CycleTargetPacket());
                }
            }
        }
    }
}
