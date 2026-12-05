package com.pikmin.companions;

import java.util.List;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

// 紫ピクミンの衝撃波と、頭上への一撃: ダメージと硬直(と振動)を与える
public class PurpleShockwave {

    // 敵が振動する時間(tick)
    private static final int SHAKE_TICKS = 20;

    // 硬直の強さ(鈍足のレベル。6で、ほぼ動けなくなる)
    private static final int STUN_LEVEL = 6;

    // 「攻撃できない時間」の記録の名前(敵に、この時刻まで、と書いておく)
    private static final String DISARM_KEY = "PikminDisarmUntil";

    // いま、攻撃できない状態か
    public static boolean isDisarmed(LivingEntity entity) {
        return entity.getPersistentData().getLong(DISARM_KEY) > entity.level().getGameTime();
    }

    // いま、硬直しているか: 攻撃できない状態(頭上の一撃・オッチンの突進)か、
    // 硬直の強い鈍足(着地の衝撃波・ヒカリのフラッシュ。STUN_LEVEL 以上)がかかっているか
    public static boolean isStunned(LivingEntity entity) {
        if (isDisarmed(entity)) {
            return true;
        }
        MobEffectInstance slow = entity.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        return slow != null && slow.getAmplifier() >= STUN_LEVEL;
    }

    // 1体の敵に、ダメージ(0以下ならなし)と硬直を与える。shake が true なら、振動もさせる
    public static void applyTo(ServerLevel level, PikminEntity source, LivingEntity target,
                               float damage, int stunTicks, boolean shake) {
        if (damage > 0.0F) {
            target.invulnerableTime = 0;   // 無敵時間が残っていても、必ずダメージを通す
            Vec3 before = target.getDeltaMovement();
            target.hurt(level.damageSources().mobAttack(source), damage);
            // ノックバックは、なし(横の動きを消す)
            target.setDeltaMovement(0.0D, Math.min(before.y, 0.0D), 0.0D);
            target.hurtMarked = true;
        }
        // 硬直: 動けなくする(効果の粒は出さない)
        target.addEffect(new MobEffectInstance(
                MobEffects.MOVEMENT_SLOWDOWN, stunTicks, STUN_LEVEL, false, false));
        if (target instanceof Mob mob) {
            mob.getNavigation().stop();
        }
        // 頭上への一撃(shake が true のとき)は、硬直の間、攻撃もできなくする。当てるたびに、延びる
        if (shake) {
            CompoundTag data = target.getPersistentData();
            long until = level.getGameTime() + stunTicks;
            data.putLong(DISARM_KEY, Math.max(data.getLong(DISARM_KEY), until));
        }
        if (shake) {
            PikminNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> target),
                    new ShakePacket(target.getId(), SHAKE_TICKS));
        }
    }

    // 敵を ticks の間、動けず・攻撃できない硬直状態にして、輪郭を光らせる(ダメージ・振動はなし)。
    // オッチンのためた突進が当たったときに使う。すでに硬直していれば、長いほうに延ばす
    public static void stunAndGlow(ServerLevel level, LivingEntity target, int ticks) {
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, STUN_LEVEL, false, false));
        target.addEffect(new MobEffectInstance(MobEffects.GLOWING, ticks, 0, false, false));
        if (target instanceof Mob mob) {
            mob.setTarget(null);
            mob.getNavigation().stop();
        }
        CompoundTag data = target.getPersistentData();
        long until = level.getGameTime() + ticks;
        data.putLong(DISARM_KEY, Math.max(data.getLong(DISARM_KEY), until));
    }

    // 範囲内の敵すべてに与える(着地の衝撃波で使う)。当てた数を返す
    public static int emit(ServerLevel level, PikminEntity source, Vec3 center, double radius,
                           float damage, int stunTicks, boolean shake) {
        double radiusSqr = radius * radius;
        AABB box = new AABB(center, center).inflate(radius, 2.0D, radius);
        // (中立mob は、紫ピクミンの持ち主の「ピクミンの設定」しだい)
        // (体が箱でできているボス(ダマグモキャノン・ダマグモインフェルノ・クイーンチャッピー)は、体の箱が範囲に触れたときだけ。
        //  本体の箱は足もとにあるので、それで見ると、頭だけが当たり判定のボスにも足元の衝撃波が当たってしまう)
        List<LivingEntity> targets = EmpressBulblaxEntity.hitsIn(level, LivingEntity.class, box,
                m -> PikminSettings.isAttackTarget(source, m)
                        && (m instanceof MultiBoxBody || horizontalDistSqr(m, center) <= radiusSqr));

        for (LivingEntity monster : targets) {
            // ウジンコ(♂・♀)は、衝撃波で一撃で倒す(地面の下にいるときは、当たらない)
            if (monster instanceof SheargrubMaleEntity grub) {
                if (!grub.isUntouchable()) {
                    source.stompSheargrub(grub);
                }
                continue;
            }
            applyTo(level, source, monster, damage, stunTicks, shake);
        }
        return targets.size();
    }

    private static double horizontalDistSqr(LivingEntity m, Vec3 center) {
        double dx = m.getX() - center.x;
        double dz = m.getZ() - center.z;
        return dx * dx + dz * dz;
    }
}