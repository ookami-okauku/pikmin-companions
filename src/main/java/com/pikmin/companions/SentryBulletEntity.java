package com.pikmin.companions;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Fireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

// 見張り砲台の弾。まっすぐ飛ぶ。砲台が撃ってよい相手(SentryTurretEntity.canShoot と同じ決まり)にだけ当たり、
// ほか(プレイヤー・ピクミン・オッチンなど)はすりぬける。ブロックに当たると消える。見た目は鉄のつぶの絵
public class SentryBulletEntity extends Fireball {

    // ---- ★弾 ----
    private static final float DAMAGE = 4.0F;                  // ダメージ(ユーザーの指定: 弾は無限なので少し弱め)
    private static final int MAX_LIFE_TICKS = 20;              // これだけ飛んだら消える(tick。速さ1.5で30ブロック)

    public SentryBulletEntity(EntityType<? extends SentryBulletEntity> type, Level level) {
        super(type, level);
        this.setItem(new ItemStack(Items.IRON_NUGGET));
    }

    public SentryBulletEntity(Level level, SentryTurretEntity owner, Vec3 pos, Vec3 velocity) {
        this(ManAtLegs.SENTRY_BULLET.get(), level);
        this.setOwner(owner);
        this.moveTo(pos.x, pos.y, pos.z, this.getYRot(), this.getXRot());
        this.setDeltaMovement(velocity);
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

    @Override
    protected float getInertia() {
        return 1.0F;
    }

    @Override
    protected boolean shouldBurn() {
        return false;
    }

    @Override
    protected ParticleOptions getTrailParticle() {
        return ParticleTypes.CRIT;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        return false;
    }

    // 当たる相手: 砲台が撃ってよい相手だけ(見えているかどうかは見ない)。砲台がもうなければ、ふつうの敵だけ
    @Override
    protected boolean canHitEntity(Entity target) {
        if (!super.canHitEntity(target) || target instanceof SentryTurretEntity || target instanceof PikminObstacle) {
            return false;
        }
        Entity owner = this.getOwner();
        net.minecraft.world.entity.player.Player player = owner instanceof SentryTurretEntity turret ? turret.getOwner() : null;
        // 大きな敵の体の一部(頭・足など)は、本体で決める
        Entity body = target instanceof net.minecraftforge.entity.PartEntity<?> part ? part.getParent() : target;
        return PikminSettings.isTargetFor(player, body, false);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (this.level().isClientSide) {
            return;
        }
        Entity owner = this.getOwner();
        result.getEntity().hurt(this.damageSources().mobProjectile(this,
                owner instanceof SentryTurretEntity turret ? turret : null), DAMAGE);
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!this.level().isClientSide) {
            if (this.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.CRIT, this.getX(), this.getY(), this.getZ(), 3, 0.05D, 0.05D, 0.05D, 0.05D);
            }
            this.discard();
        }
    }
}
