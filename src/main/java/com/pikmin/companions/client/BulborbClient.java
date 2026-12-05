package com.pikmin.companions.client;

import com.pikmin.companions.Bulborbs;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class BulborbClient {
    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Bulborbs.BULBORB.get(), context -> new BulborbRenderer(context, "bulborb"));
        // オレンジのチャッピー: 見た目(モデル・アニメ・絵)だけちがう
        event.registerEntityRenderer(Bulborbs.ORANGE_BULBORB.get(),
                context -> new BulborbRenderer(context, "orange_bulborb"));
    }
}
