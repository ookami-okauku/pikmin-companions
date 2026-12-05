package com.pikmin.companions;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 見張り砲台を優先してねらわせる(ユーザーの指定)。
// 敵(SentryTurretEntity.canBeLured)が、だれかをねらおうとしたとき、近くに見えている砲台があれば、砲台をねらわせる。
// (もうだれかをねらっている敵は、砲台の SentryTurretEntity.lureNearbyEnemies が1秒ごとに砲台へ向ける)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class SentryTurretAggro {

    @SubscribeEvent
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        if (event.getTargetType() != LivingChangeTargetEvent.LivingTargetType.MOB_TARGET) {
            return;
        }
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide) {
            return;
        }
        LivingEntity newTarget = event.getNewTarget();
        if (newTarget == null || newTarget instanceof SentryTurretEntity || !SentryTurretEntity.canBeLured(mob)) {
            return;
        }
        SentryTurretEntity turret = SentryTurretEntity.findLure(mob, SentryTurretEntity.LURE_RANGE);
        if (turret != null) {
            event.setNewTarget(turret);
        }
    }
}
