package com.pikmin.companions;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

// 投げる色の見張り(サーバー側)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class PikminThrowEvents {

    // 何tickごとに確認するか(4tick = 0.2秒)
    private static final int CHECK_INTERVAL = 4;

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side != LogicalSide.SERVER) {
            return;
        }
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }
        if (player.tickCount % CHECK_INTERVAL != 0) {
            return;
        }
        PikminThrowSelection.update(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PikminThrowSelection.clear(event.getEntity().getUUID());
    }
}