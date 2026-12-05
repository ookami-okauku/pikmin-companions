package com.pikmin.companions;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import javax.annotation.Nullable;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import net.minecraft.world.level.pathfinder.BlockPathTypes;

// 青ピクミン(水中で溺れない)
public class BluePikminEntity extends PikminEntity {

    public BluePikminEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        // ★水を避けない(水の中の持ち主も、追いかけられる)
        this.setPathfindingMalus(BlockPathTypes.WATER, 0.0F);
    }

    @Override
    protected String getPikminName() {
        return "青ピクミン";
    }

    @Override
    public PikminColor getPikminColor() {
        return PikminColor.BLUE;
    }

    // 青ピクミン専用のアニメ(animation.blue_pikmin.○○、ユーザー作。swim もある)
    @Override
    protected String getAnimationPrefix() {
        return "blue_pikmin";
    }

    // 水の中で、地面に足が着いていない間は、泳ぐアニメ(swim)を流す(ユーザーの指定。浮かんでいる間も)。
    // 敵にくっついている・倒れている・投げられ中・乗っている間はのぞく
    @Override
    protected boolean isSwimAnimActive() {
        return this.isInWater() && !this.onGround() && !this.isLatched() && !this.isDowned()
                && !this.isThrown() && !this.isPassenger();
    }

    // ---- 水の中で敵に張りついて攻撃する(ユーザーの指定) ----
    // ★泳いで向かっている敵との、体のすきまがこれ(ブロック)以下になったら、張りつく
    private static final double SWIM_LATCH_REACH = 0.3D;

    // ---- 水の中で投げられたとき(ユーザーの指定: 水の中では山なりに飛ばず、まっすぐ泳いで進む) ----
    // 前は地上と同じ山なりで飛んで、水から飛び出して陸に上がっていた
    // ★まっすぐ進む速さ(ブロック/tick)と時間(tick)。速さ × 時間 = 進む距離(0.6 × 16 = 約10ブロック、地上で投げるのと同じくらい)
    private static final double WATER_THROW_SPEED = 0.6D;
    private static final int WATER_THROW_TICKS = 16;
    // ★止まったときに残す勢いの割合
    private static final double WATER_THROW_END_KEEP = 0.2D;

    @Nullable
    private Vec3 waterThrowDir = null;
    private int waterThrowTicks = 0;

    // ピクミンハンドで、水の中から投げたときに呼ぶ(dir = レティクルの向き。上下も)
    public void startWaterThrow(Vec3 dir) {
        if (dir.lengthSqr() < 1.0E-6D) {
            return;
        }
        this.waterThrowDir = dir.normalize();
        this.waterThrowTicks = WATER_THROW_TICKS;
        this.setDeltaMovement(this.waterThrowDir.scale(WATER_THROW_SPEED));
    }

    // 水の中で投げられている間: レティクルの向きへ、まっすぐ同じ速さで進む(ロックオンした敵がいれば、その敵へ)。
    // 時間が来た・何かにぶつかった・水から出たら止まる。水の中で止まったら、解散して、その場で浮かぶ
    private void tickWaterThrow() {
        Vec3 dir = this.waterThrowDir;
        LivingEntity lock = this.getLockOnTarget();
        if (lock != null && lock.isAlive()) {
            Vec3 to = lock.position().add(0.0D, lock.getBbHeight() * 0.5D, 0.0D)
                    .subtract(this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D));
            if (to.lengthSqr() > 1.0E-4D) {
                dir = to.normalize();
            }
        }
        Vec3 v = dir.scale(WATER_THROW_SPEED);
        this.setDeltaMovement(v);
        this.move(net.minecraft.world.entity.MoverType.SELF, v);
        float yaw = (float) (Mth.atan2(dir.z, dir.x) * (180.0D / Math.PI)) - 90.0F;
        this.setYRot(yaw);
        this.yBodyRot = yaw;
        this.yHeadRot = yaw;
        this.waterThrowTicks--;
        if (this.waterThrowTicks <= 0 || this.horizontalCollision || this.verticalCollision || !this.isInWater()) {
            this.waterThrowTicks = 0;
            this.waterThrowDir = null;
            this.setDeltaMovement(v.scale(WATER_THROW_END_KEEP));
            if (this.isInWater()) {
                this.finishThrow();
            }
        }
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!this.level().isClientSide) {
            if (!this.isThrown()) {
                // 敵に当たってくっついた など: まっすぐ進むのをやめる
                this.waterThrowTicks = 0;
                this.waterThrowDir = null;
            } else if (this.waterThrowTicks <= 0 && this.isInWater() && this.getThrownTicks() >= 3) {
                // 投げられて水に入った(水から少し飛び出して、また落ちた・陸から水へ投げた): 地面に着かないので、ここで止まる
                this.finishThrow();
            }
        }
        if (!this.level().isClientSide && this.isAlive() && !this.isLatched() && this.canLatch()
                && this.swimTarget() instanceof LivingEntity target && !(target instanceof Player)
                && !(target instanceof SheargrubMaleEntity grub && grub.isUntouchable())
                && this.getBoundingBox().inflate(SWIM_LATCH_REACH).intersects(target.getBoundingBox())) {
            this.latchOnto(target);   // 投げて当たったときと同じ: 体の表面にくっついて、1秒ごとに攻撃
            this.setTarget(target);
        }
    }

    // つぼみ・花の絵があるので、花になれる
    @Override
    public boolean supportsGrowth() {
        return true;
    }

    // ★水に入ってもダメージを受けない
    @Override
    protected boolean isHurtByWater() {
        return false;
    }

    // PikminEntities.java から呼ばれる。今は赤と同じステータス
    public static AttributeSupplier.Builder createAttributes() {
        return PikminEntity.createBaseAttributes();
    }

    // 水の中の横の速さ(ブロック/tick)。水に入った瞬間から、この速さで泳ぐ
    private static final double WATER_SPEED = 0.25D;

    // ---- 水の中で泳いで向かう(ユーザーの指定) ----
    // 地上の道探しは、水の中を上下に動けない(行けないときは、いちばん近い岸へ向かってしまう)ので、
    // 水の中では、相手へまっすぐ(上下も)泳ぐ。相手は、水の中の持ち主(連れ歩き中)か、水の中の戦う相手(解散中)
    // ★持ち主から、この距離(ブロック)より離れていたら泳いで近づく(地上の連れ歩きの、止まる距離と同じくらい)
    private static final double SWIM_FOLLOW_STOP = 2.5D;
    // ★戦う相手には、ここまで近づく(殴れる距離まで。体どうしがぶつかって止まる)
    private static final double SWIM_ATTACK_STOP = 0.3D;
    // ★泳ぐ速さ(ブロック/tick)
    private static final double SWIM_FOLLOW_SPEED = 0.3D;
    // ★相手の近くで止まっているときの、動きの減り方(1に近いほど、ゆっくり止まる)
    private static final double SWIM_HOVER_DRAG = 0.6D;

    // いま泳いで向かう相手(いなければ null)。自分が水の中で、ふつうに動ける状態のときだけ
    @Nullable
    private Entity swimTarget() {
        if (!this.isInWater() || this.isThrown() || this.isPassenger()
                || this.isLatched() || this.isDowned() || this.isCharging() || this.isPanicking()) {
            return null;
        }
        if (this.isFollowing()) {
            // 連れ歩き中: 持ち主も水の中なら、持ち主へ
            Player owner = this.getOwner();
            return owner != null && owner.isInWater() && !owner.isSpectator() ? owner : null;
        }
        // 解散中: 戦う相手が水の中なら、その相手へ
        LivingEntity target = this.getTarget();
        return target != null && target.isAlive() && target.isInWater() ? target : null;
    }

    // ---- 解散中に水の中にいるときは、その場で浮かび続ける(ユーザーの指定) ----
    // (前は、地上の道探しや、水面で跳ねる動きで、岸に上がってしまっていた)
    // ★水の中から水面へ浮かぶ速さ(ブロック/tick)
    private static final double FLOAT_RISE_SPEED = 0.06D;
    // ★水面で、体がこの割合まで水につかっていたら、浮かんでいることにする(それより深ければ、上へ浮かぶ)
    private static final double FLOAT_SUBMERGE_RATIO = 0.6D;
    // ★浮かんでいる間の、横の動きの減り方(小さいほど、すぐ止まる)
    private static final double FLOAT_HORIZONTAL_DRAG = 0.5D;

    // いま、その場で浮かび続けるか(解散中で、水の中にいて、泳いで向かう相手がいない。アイテムを運んでいる間はのぞく)
    private boolean isFloatingIdle() {
        return this.isDismissed() && !this.isHomeBound() && this.isInWater() && this.swimTarget() == null
                && this.getLevelingDigPos() == null   // 整地で向かっている間は、浮かばずに泳いで向かう
                && !this.isThrown() && !this.isPassenger() && !this.isLatched() && !this.isDowned()
                && !this.isCharging() && !this.isPanicking() && !this.getItemCarrier().isBusy();
    }

    // ---- アイテムを拾う・運ぶ間も、水の中では泳いで向かう(ユーザーの指定) ----
    // (地上の道探しでは、水の中から岸の持ち主へ向かえず、止まっていた)
    // ★運んで持ち主のところへ泳ぐとき、持ち主(水の中)のこの距離(ブロック)まで近づく(渡せる距離 2 より内側)
    private static final double SWIM_DELIVER_STOP = 1.0D;
    // ★相手が陸にいるとき、水の中から水面へ浮かぶ速さ(ブロック/tick)
    private static final double SURFACE_RISE_SPEED = 0.1D;
    // ★水面を泳いで岸にぶつかったとき、岸へ上がる上向きの速さ(ブロック/tick。マイクラの、水から上がる跳ねと同じ)
    private static final double CLIMB_OUT_SPEED = 0.3D;

    // アイテム拾いで、いま泳いで向かう相手(拾うアイテムか、運ぶ先の持ち主)。自分が水の中のときだけ
    @Nullable
    private Entity carryTarget() {
        if (!this.isInWater() || this.isThrown() || this.isPassenger()
                || this.isLatched() || this.isDowned() || this.isCharging() || this.isPanicking()) {
            return null;
        }
        return this.getItemCarrier().getDestination();
    }

    // ---- 連れ歩き中に水の中にいて、持ち主が陸にいるとき(オニヨンから出てすぐ水に入った など) ----
    // 地上の道探しは、水の中からだと道がうまく作れず、どこかへ泳いで行ってしまっていたので、
    // 水面を泳いで持ち主へまっすぐ向かい、岸にぶつかったら上がる(アイテムを運ぶときと同じ動き)。
    // 持ち主の SWIM_FOLLOW_STOP より近くでは、その場で浮かぶ
    @Nullable
    private Player landOwnerTarget() {
        if (!this.isFollowing() || !this.isInWater() || this.isThrown() || this.isPassenger()
                || this.isLatched() || this.isDowned() || this.isCharging() || this.isPanicking()
                || this.getItemCarrier().isBusy()) {
            return null;
        }
        Player owner = this.getOwner();
        if (owner == null || owner.isInWater() || owner.isSpectator() || owner.level() != this.level()) {
            return null;
        }
        return owner;
    }

    // ---- 整地(水のかき出しなど)で向かうブロックへ、水の中では泳いで向かう ----
    // (前は、解散中は水の中でその場に浮かぶ決まりで道案内が止まり、流れに押されて着けなかった)
    // ★ブロックの真ん中から、この距離(ブロック)まで泳いで近づく(たたける距離の内側)
    private static final double LEVELING_SWIM_STOP = 0.6D;

    // 整地で向かっているブロックの真ん中(水の中で、ふつうに動ける状態のときだけ。ほかは null)
    @Nullable
    private Vec3 levelingSwimTarget() {
        net.minecraft.core.BlockPos pos = this.getLevelingDigPos();
        if (pos == null || !this.isInWater() || this.isThrown() || this.isPassenger()
                || this.isLatched() || this.isDowned() || this.isCharging() || this.isPanicking()) {
            return null;
        }
        return Vec3.atCenterOf(pos);
    }

    // 泳いで向かっている間・その場で浮かんでいる間は、ふつうの「水面に浮かぶ」動き(跳ねて岸に上がることがある)を使わない
    @Override
    protected boolean shouldFloatAtSurface() {
        return this.swimTarget() == null && this.carryTarget() == null && !this.isFloatingIdle()
                && this.landOwnerTarget() == null && this.levelingSwimTarget() == null;
    }

    // ★水の中では、地上のように速く泳ぐ(動いている間は、すぐに最高速度)
    @Override
    public void travel(Vec3 travelVector) {
        if (this.waterThrowTicks > 0 && this.waterThrowDir != null && this.isThrown()) {
            this.tickWaterThrow();   // 水の中で投げられている間は、まっすぐ進む
            return;
        }
        Entity swimTo = this.swimTarget();
        if (swimTo != null) {
            super.travel(travelVector);
            this.swimToward(swimTo, swimTo instanceof Player ? SWIM_FOLLOW_STOP : SWIM_ATTACK_STOP);
            return;
        }
        Entity carryTo = this.carryTarget();
        if (carryTo != null) {
            super.travel(travelVector);
            if (carryTo.isInWater()) {
                // 相手も水の中: まっすぐ(上下も)泳ぐ。アイテムは触れるところまで、持ち主は渡せる距離まで
                this.swimToward(carryTo, carryTo instanceof Player ? SWIM_DELIVER_STOP : 0.0D);
            } else {
                // 相手が陸: 水面を泳いで向かい、岸にぶつかったら上がる
                this.swimAlongSurface(carryTo);
            }
            return;
        }
        Vec3 levelingTo = this.levelingSwimTarget();
        if (levelingTo != null) {
            super.travel(travelVector);
            this.swimTowardPoint(levelingTo, LEVELING_SWIM_STOP);   // 整地: 水のブロックへ、まっすぐ(上下も)泳ぐ
            return;
        }
        if (this.isFloatingIdle()) {
            this.getNavigation().stop();   // 岸へ向かう道探しを止める
            super.travel(Vec3.ZERO);
            this.floatInPlace();
            return;
        }
        Player landOwner = this.landOwnerTarget();
        if (landOwner != null) {
            if (this.distanceTo(landOwner) > SWIM_FOLLOW_STOP) {
                super.travel(travelVector);
                this.swimAlongSurface(landOwner);   // 水面を泳いで持ち主へ。岸にぶつかったら上がる
            } else {
                this.getNavigation().stop();
                super.travel(Vec3.ZERO);
                this.floatInPlace();               // 持ち主のすぐ近く: その場で浮かぶ
            }
            return;
        }
        super.travel(travelVector);

        // 水の中で、動こうとしているときだけ
        if (this.isInWater() && travelVector.horizontalDistanceSqr() > 1.0E-4D) {
            // 進もうとしている向きを、体の向き(ヨー角)に合わせて、世界の向きに直す
            float yawRad = this.getYRot() * ((float) Math.PI / 180.0F);
            double sin = Mth.sin(yawRad);
            double cos = Mth.cos(yawRad);
            double dirX = travelVector.x * cos - travelVector.z * sin;
            double dirZ = travelVector.z * cos + travelVector.x * sin;

            double length = Math.sqrt(dirX * dirX + dirZ * dirZ);
            if (length > 1.0E-4D) {
                Vec3 v = this.getDeltaMovement();
                this.setDeltaMovement(
                        dirX / length * WATER_SPEED,
                        v.y,
                        dirZ / length * WATER_SPEED);
            }
        }
    }

    // その場で浮かぶ: 横には動かず、水の中なら水面まで浮かんで、水面ではそのまま浮かぶ
    private void floatInPlace() {
        Vec3 v = this.getDeltaMovement();
        double submerged = this.getFluidHeight(FluidTags.WATER);
        double vy;
        if (submerged > this.getBbHeight() * FLOAT_SUBMERGE_RATIO) {
            vy = FLOAT_RISE_SPEED;                 // まだ深い: 上へ
        } else {
            vy = Math.max(v.y, 0.0D) * 0.5D;      // 水面: 沈まないで、そのまま
        }
        this.setDeltaMovement(v.x * FLOAT_HORIZONTAL_DRAG, vy, v.z * FLOAT_HORIZONTAL_DRAG);
    }

    // 陸の相手へ、水面を泳いで向かう: 深ければ水面まで浮かび、横は相手へ。岸にぶつかったら、上がる
    private void swimAlongSurface(Entity target) {
        Vec3 v = this.getDeltaMovement();
        double dx = target.getX() - this.getX();
        double dz = target.getZ() - this.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        double vx = 0.0D;
        double vz = 0.0D;
        if (dist > 1.0E-3D) {
            double speed = Math.min(SWIM_FOLLOW_SPEED, dist);
            vx = dx / dist * speed;
            vz = dz / dist * speed;
            float yaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
            this.setYRot(yaw);
            this.yBodyRot = yaw;
            this.yHeadRot = yaw;
        }
        double vy;
        if (this.horizontalCollision) {
            vy = CLIMB_OUT_SPEED;                                  // 岸にぶつかった: 上がる
        } else if (this.getFluidHeight(FluidTags.WATER) > this.getBbHeight() * FLOAT_SUBMERGE_RATIO) {
            vy = SURFACE_RISE_SPEED;                               // まだ深い: 水面へ
        } else {
            vy = Math.max(v.y, 0.0D) * 0.5D;                      // 水面: 沈まないで、そのまま
        }
        this.setDeltaMovement(vx, vy, vz);
        this.getNavigation().stop();   // 地上の道探しが、じゃましないように
    }

    // 相手へ、まっすぐ(上下も)泳ぐ。stop より近くまで来たら、その深さで止まる(沈まない)
    private void swimToward(Entity target, double stop) {
        // 相手の体の真ん中あたりをめざす
        this.swimTowardPoint(target.position().add(0.0D, target.getBbHeight() * 0.4D, 0.0D), stop);
    }

    // その点へ、まっすぐ(上下も)泳ぐ。stop より近くまで来たら、その深さで止まる(沈まない)
    private void swimTowardPoint(Vec3 point, double stop) {
        Vec3 to = point.subtract(this.position().add(0.0D, this.getBbHeight() * 0.5D, 0.0D));
        double dist = to.length();
        if (dist > stop) {
            Vec3 v = to.scale(SWIM_FOLLOW_SPEED / dist);
            this.setDeltaMovement(dist - stop < SWIM_FOLLOW_SPEED ? to.scale((dist - stop) / dist) : v);
            // 泳ぐ向きに、体を向ける
            float yaw = (float) (Mth.atan2(to.z, to.x) * (180.0D / Math.PI)) - 90.0F;
            this.setYRot(yaw);
            this.yBodyRot = yaw;
            this.yHeadRot = yaw;
        } else {
            this.setDeltaMovement(this.getDeltaMovement().scale(SWIM_HOVER_DRAG));
        }
        this.getNavigation().stop();   // 地上の道探しが、じゃましないように
    }
}

