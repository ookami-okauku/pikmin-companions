package com.pikmin.companions;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Fireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

// ダマグモキャノンの弾。まっすぐ飛ぶ(重力・空気の抵抗なし)。
// 当たる相手: プレイヤー(スペクテイター以外)・オッチンにダメージ、ピクミンは死ぬ(ユーザーの指定。岩ピクミンは平気で、弾がはじかれる)。
// ほかの生き物には当たらない(すりぬける)。ブロックに当たると消える(プレイヤーが置いたブロックは、当たり続けると壊れる。PlacedBlocks)。
// 見た目は焼けた鉄の弾の絵(textures/entity/man_at_legs_bullet.png、ManAtLegsClient.BulletRenderer)
public class ManAtLegsBulletEntity extends Fireball {

    // ---- ★弾 ----
    private static final float PLAYER_DAMAGE = 2.0F;           // プレイヤー・オッチンへのダメージ(2 = ハート1個)
    private static final float PIKMIN_DAMAGE = 1000.0F;        // ピクミンへのダメージ(死ぬ)
    private static final int MAX_LIFE_TICKS = 35;              // これだけ飛んだら消える(tick。速さ1.8で約63ブロック)

    public ManAtLegsBulletEntity(EntityType<? extends ManAtLegsBulletEntity> type, Level level) {
        super(type, level);
    }

    public ManAtLegsBulletEntity(Level level, LivingEntity owner, Vec3 pos, Vec3 velocity) {
        this(ManAtLegs.BULLET.get(), level);
        this.setOwner(owner);
        this.moveTo(pos.x, pos.y, pos.z, this.getYRot(), this.getXRot());
        this.setDeltaMovement(velocity);
        // ファイアボールの「だんだん速くなる力」は使わない(まっすぐ同じ速さで飛ぶ)
        this.xPower = 0.0D;
        this.yPower = 0.0D;
        this.zPower = 0.0D;
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide && this.tickCount > MAX_LIFE_TICKS) {
            this.discard();
        }
    }

    // 速さが落ちない
    @Override
    protected float getInertia() {
        return 1.0F;
    }

    // 燃えない
    @Override
    protected boolean shouldBurn() {
        return false;
    }

    // 飛んだあとに出る、けむりのつぶ
    @Override
    protected ParticleOptions getTrailParticle() {
        return ParticleTypes.SMOKE;
    }

    // 殴ってはね返せない(ガストの火の玉とちがう)
    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    // 当たる相手: プレイヤー(スペクテイター以外)・オッチン・ピクミン・見張り砲台(ダメージはプレイヤーと同じ)
    @Override
    protected boolean canHitEntity(Entity target) {
        if (!super.canHitEntity(target) || target == this.getOwner()) {
            return false;
        }
        if (target instanceof Player player) {
            return !player.isSpectator();
        }
        return target instanceof PikminEntity || target instanceof OatchiEntity || target instanceof SentryTurretEntity;
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (this.level().isClientSide) {
            return;
        }
        Entity target = result.getEntity();
        Entity owner = this.getOwner();
        DamageSource source = this.damageSources().mobProjectile(this,
                owner instanceof LivingEntity living ? living : null);
        if (target instanceof RockPikminEntity) {
            // 岩ピクミンは平気: はじかれた音と火花
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(), EmpressSounds.WALL_DENY.get(),
                    SoundSource.HOSTILE, 1.0F, 1.0F);
            if (this.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.CRIT, this.getX(), this.getY(), this.getZ(), 4, 0.1D, 0.1D, 0.1D, 0.1D);
            }
            return;
        }
        float damage = target instanceof PikminEntity ? PIKMIN_DAMAGE : PLAYER_DAMAGE;
        target.hurt(source, damage);
    }

    // ブロックに当たった: プレイヤーが置いたブロックなら、当たり続けると壊れる(ユーザーの指定。PlacedBlocks)
    @Override
    protected void onHitBlock(BlockHitResult result) {
        super.onHitBlock(result);
        if (this.level() instanceof ServerLevel level) {
            PlacedBlocks.hitByBullet(level, result.getBlockPos(), this.getOwner());
        }
    }

    // 何かに当たったら消える(小さなけむり)
    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!this.level().isClientSide) {
            if (this.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.POOF, this.getX(), this.getY(), this.getZ(), 3, 0.05D, 0.05D, 0.05D, 0.02D);
            }
            this.discard();
        }
    }
}
