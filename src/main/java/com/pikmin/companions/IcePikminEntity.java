package com.pikmin.companions;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

import net.minecraft.world.item.enchantment.FrostWalkerEnchantment;
import net.minecraft.world.level.pathfinder.BlockPathTypes;

// 氷ピクミン(攻撃力は低め・冷気に強い・殴った相手を凍らせる・炎に弱い)
public class IcePikminEntity extends PikminEntity {

    // 殴ったとき、相手を凍らせておく時間(tick。20tick = 1秒)
    private static final int FREEZE_TICKS = 60;

    // 凍らせたときの、移動速度ダウンの強さ(0 = I、1 = II、2 = III)
    private static final int SLOWNESS_LEVEL = 2;

    // 炎のダメージを、何倍にするか
    private static final float FIRE_DAMAGE_MULTIPLIER = 5.0F;

    // 足元の水を氷にする広さ(フロストウォーカーのレベル。0で半径2ブロック、1で半径3ブロック)
    private static final int FROST_LEVEL = 0;

    public IcePikminEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        // ★水を避けない(氷を張って、その上を歩くため)
        this.setPathfindingMalus(BlockPathTypes.WATER, 0.0F);
    }

    @Override
    protected String getPikminName() {
        return "氷ピクミン";
    }

    @Override
    public PikminColor getPikminColor() {
        return PikminColor.ICE;
    }

    // つぼみ・花の絵があるので、花になれる
    @Override
    public boolean supportsGrowth() {
        return true;
    }

    // ★水に入っても、ダメージを受けない(水の中の移動は、これまでどおり遅いまま)
    @Override
    protected boolean isHurtByWater() {
        return false;
    }

    // ★歩くと、足元の水が氷(フロストアイス)になる
    @Override
    public void aiStep() {
        super.aiStep();

        if (!this.level().isClientSide && this.tickCount % 2 == 0) {
            FrostWalkerEnchantment.onEntityMoved(this, this.level(), this.blockPosition(), FROST_LEVEL);
        }
    }

    // ★粉雪などで凍らない
    @Override
    public boolean canFreeze() {
        return false;
    }

    // ★凍結のダメージを受けない
    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        if (source.is(DamageTypeTags.IS_FREEZING)) {
            return true;
        }
        return super.isInvulnerableTo(source);
    }

    // ★炎のダメージを、大きく受ける(燃えると、すぐに死ぬ)
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_FIRE)) {
            amount *= FIRE_DAMAGE_MULTIPLIER;
        }
        return super.hurt(source, amount);
    }

    // ★殴ったとき、相手を凍らせる
    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit && target instanceof LivingEntity living) {
            this.freeze(living);
            IceFreeze.onHit(living);   // 回数が貯まったら、完全に凍らせる
        }
        return hit;
    }

    // 相手を、一定時間、遅くして、凍結の見た目をつける
    private void freeze(LivingEntity target) {
        // 移動速度ダウン
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, FREEZE_TICKS, SLOWNESS_LEVEL));

        // 凍結の見た目(完全に凍ると、体が振動する)。凍らない相手(雪の生き物など)には付けない
        if (target.canFreeze()) {
            // 凍結は、1tickに2ずつ減る。「完全に凍る数 + 時間 × 2」にして、約3秒、凍った状態にする
            target.setTicksFrozen(target.getTicksRequiredToFreeze() + FREEZE_TICKS * 2);
        }

        // 霜(雪の結晶の粒)
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.SNOWFLAKE,
                    target.getX(), target.getY() + target.getBbHeight() * 0.5D, target.getZ(),
                    8, 0.3D, 0.4D, 0.3D, 0.02D);
        }
    }

    // PikminEntities.java から呼ばれる。攻撃力は低め
    public static AttributeSupplier.Builder createAttributes() {
        return PikminEntity.createBaseAttributes()
                .add(Attributes.ATTACK_DAMAGE, 0.3D);
    }
}