package com.pikmin.companions;

import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingEvent;

@Mod.EventBusSubscriber(modid = Beagles.MOD)
public class SsBeagleEvents {
    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().getBlockState(event.getPos()).getBlock() instanceof SsBeagleBlock
                && event.getEntity().isShiftKeyDown()) {
            event.setUseBlock(Event.Result.ALLOW);   // しゃがみ+手に持ち物があっても、ビーグル号の右クリックを有効にする
            event.setUseItem(Event.Result.DENY);
        }
    }
    // オッチンが倒れたら、ビーグル号のクールタイムを始める
    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof OatchiEntity oatchi && oatchi.level() instanceof ServerLevel level) {
            BeagleOatchi.onOatchiDeath(level, oatchi);
        }
    }
    // 1秒ごとに、オッチン・ピクミンが、戻る条件を満たしたか調べる
    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        LivingEntity entity = event.getEntity();
        if (!(entity instanceof OatchiEntity) && !(entity instanceof PikminEntity)) {
            return;
        }
        if (entity.level().isClientSide || entity.tickCount % BeagleReturn.CHECK_INTERVAL != 0) {
            return;
        }
        if (entity instanceof OatchiEntity oatchi) {
            BeagleReturn.tickOatchi(oatchi);
        } else if (entity instanceof PikminEntity pikmin) {
            BeagleReturn.tickPikmin(pikmin);
        }
    }
}