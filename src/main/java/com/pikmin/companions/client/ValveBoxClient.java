package com.pikmin.companions.client;

import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.ValveBoxes;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ValveBoxClient {
    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ValveBoxes.VALVE_BOX_BE.get(), ctx -> new ValveBoxRenderer());
        event.registerBlockEntityRenderer(ValveBoxes.CAVE_HOLE_BE.get(), ctx -> new ValveBoxRenderer());   // 地下への穴
    }
}
