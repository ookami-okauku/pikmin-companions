package com.pikmin.companions;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

// 白ピクミン: 攻撃力は低いが足が速い。毒を受けず、倒されたら倒した敵に毒を返す
public class WhitePikminEntity extends PikminEntity {

    // 移動の速さ(基本は 0.25)
    private static final double WHITE_SPEED = 0.32D;

    // 攻撃力(基本は 1.0)
    private static final double WHITE_ATTACK = 0.3D;

    // 倒されたとき、倒した敵に与える毒の長さ(tick)と強さ(0 = 毒I、1 = 毒II)
    private static final int REVENGE_POISON_TICKS = 200;
    private static final int REVENGE_POISON_LEVEL = 1;

    // 倒されたとき、倒した敵に与えるダメージ(攻撃を受けた直後の無敵時間は、無視する)
    private static final float REVENGE_DAMAGE = 10.0F;

    public WhitePikminEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
    }

    @Override
    protected String getPikminName() {
        return "白ピクミン";
    }

    @Override
    public PikminColor getPikminColor() {
        return PikminColor.WHITE;
    }

    // つぼみ・花の絵があるので、花になれる
    @Override
    public boolean supportsGrowth() {
        return true;
    }

    // PikminEntities.java から呼ばれる
    public static AttributeSupplier.Builder createAttributes() {
        return PikminEntity.createBaseAttributes()
                .add(Attributes.MOVEMENT_SPEED, WHITE_SPEED)
                .add(Attributes.ATTACK_DAMAGE, WHITE_ATTACK);
    }

    // 毒を受けない
    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        if (effect.getEffect() == MobEffects.POISON) {
            return false;
        }
        return super.canBeAffected(effect);
    }

    // 食べられて倒されたとき、食べた敵に毒とダメージを返す(魂の演出は、元の処理が出す)
    @Override
    public void die(DamageSource source) {
        super.die(source);

        if (this.level().isClientSide) {
            return;
        }
        Entity killer = source.getEntity();
        // 敵に食べられたときだけ(ユーザーの指定。チャッピーのかみつき・ウジンコ♂の食べる = markEaten)。
        // ピクミン同士やプレイヤーには、返さない
        if (this.isBeingEaten()
                && killer instanceof LivingEntity victim
                && victim.isAlive()
                && !(victim instanceof PikminEntity)
                && !(victim instanceof Player)) {
            victim.addEffect(new MobEffectInstance(
                    MobEffects.POISON, REVENGE_POISON_TICKS, REVENGE_POISON_LEVEL));
            victim.invulnerableTime = 0;   // 無敵時間をなくして、必ずダメージが入るようにする
            victim.hurt(this.damageSources().magic(), REVENGE_DAMAGE);

            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.ITEM_SLIME,
                        victim.getX(), victim.getY() + victim.getBbHeight() * 0.5D, victim.getZ(),
                        12, 0.3D, 0.3D, 0.3D, 0.05D);
            }
        }
    }
}