package com.pikmin.companions.client;

import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.Sheargrubs;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// ウジンコの表示を、ゲームに登録する(画面側だけ)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class SheargrubClient {

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Sheargrubs.SHEARGRUB_MALE.get(), SheargrubMaleRenderer::new);
        event.registerEntityRenderer(Sheargrubs.SHEARGRUB_FEMALE.get(), SheargrubFemaleRenderer::new);
    }
}