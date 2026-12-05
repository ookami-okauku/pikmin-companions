package com.pikmin.companions;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 紫ピクミンの頭上への一撃で、硬直している間は、敵が攻撃できないようにする
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class PurpleDisarmEvents {

    // 攻撃できない敵が与えるダメージを、なしにする(近接も、矢などの飛び道具も)
    @SubscribeEvent
    public static void onAttack(LivingAttackEvent event) {
        DamageSource source = event.getSource();
        if (source.getEntity() instanceof LivingEntity attacker && PurpleShockwave.isDisarmed(attacker)) {
            event.setCanceled(true);
        }
    }

    // 攻撃できない間は、毎tick、狙いを消す(敵を見つけても、攻撃を始められない)
    @SubscribeEvent
    public static void onTick(LivingEvent.LivingTickEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide || !(entity instanceof Mob mob)) {
            return;
        }
        if (PurpleShockwave.isDisarmed(mob)) {
            mob.setTarget(null);
            mob.getNavigation().stop();
        }
    }
}