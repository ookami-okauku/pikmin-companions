package com.pikmin.companions;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

// 紫ピクミン: 攻撃力と体力が高く、少し足が遅い。投げると、赤ピクミンと同じ山なりに飛んで、山の頂点で止まって、急降下する
// ロックオンレンズを持って投げると、ねらった敵の真上に合わせて降下する。頭上から当たると、その1体にダメージと硬直を与える
public class PurplePikminEntity extends PikminEntity {

    // 移動の速さ(基本は 0.25。少しだけ遅い)
    private static final double PURPLE_SPEED = 0.22D;

    // 攻撃力(基本は 1.0)
    private static final double PURPLE_ATTACK = 1.5D;

    // 体力(基本は 10。1.5倍)
    private static final double PURPLE_HEALTH = 15.0D;

    // 山の頂点で止まっている時間(tick)。20tick = 1秒
    private static final int HOVER_TICKS = 6;

    // 急降下の速さ(ブロック/tick)
    private static final double DIVE_SPEED = 1.1D;

    // 着地の衝撃波の範囲(ブロック)と、硬直の長さ(tick)。ダメージはなし
    private static final double SHOCK_RADIUS = 3.0D;
    private static final int GROUND_STUN_TICKS = 20;

    // 頭上に当てたとき: その1体に与えるダメージと、硬直の長さ(tick)
    private static final float HEAD_DAMAGE = 1.0F;
    private static final int HEAD_STUN_TICKS = 20;

    // 輪の色(紫)
    private static final int RING_COLOR = 0xAB47BC;
    // ★着地したとき、この範囲(ブロック)にほかのピクミンがいたら、散らばる。そのときの横の速さと、上への速さ
    private static final double SCATTER_CHECK_RADIUS = 0.4D;
    private static final double SCATTER_SPEED = 0.35D;
    private static final double SCATTER_UP = 0.25D;

    // ---- ロックオンレンズで敵をねらって投げたときの、敵の上に合わせる設定 ----
    // (山なりに飛んでいる間は、ほかの色と同じく PikminEntity.steerToLockOn で敵のほうへ曲がる)

    // 止まっている間・降下の間に、敵の真上に合わせる、1tickの最大の横移動(ブロック)
    private static final double HOVER_ADJUST = 0.4D;
    private static final double DIVE_ADJUST = 0.5D;

    // 投げられてからの動きの段階(ARC = 赤ピクミンと同じ山なり。頂点で HOVER に変わる)
    private enum Phase { NONE, ARC, HOVER, DIVE }

    private Phase phase = Phase.NONE;
    private int phaseTicks = 0;

    // この段階で、本来の速度(AIに邪魔されても、これに戻す。HOVER・DIVE だけ)
    private Vec3 phaseVelocity = Vec3.ZERO;

    // 頭上を狙って投げたときの、狙っている敵(いなければ null)
    @Nullable
    private LivingEntity homingTarget = null;

    // 前のtickで「投げられて飛んでいる最中」だったか(着地の瞬間を見つけるため)
    private boolean wasThrown = false;

    // この投げで、すでに敵に当たったか(当たったら、着地の衝撃波は出さない)
    private boolean hitThisThrow = false;

    // 投げている間に笛で呼ばれたか(着地・命中のあとで、連れ歩きに戻す)
    private boolean pendingWhistle = false;

    // ★ウジンコを頭上から倒したあと、地面に着いたら衝撃波を出すか。残りの待ち時間(tick、0なら出さない)
    // (着地しないまま、この時間がたったら、出さずにあきらめる)
    private static final int STOMP_SHOCK_WAIT_TICKS = 40;
    private int stompShockTicks = 0;

    public PurplePikminEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
    }

    @Override
    protected String getPikminName() {
        return "紫ピクミン";
    }

    @Override
    public PikminColor getPikminColor() {
        return PikminColor.PURPLE;
    }

    // つぼみ・花の絵があるので、花になれる
    @Override
    public boolean supportsGrowth() {
        return true;
    }

    // PikminEntities.java から呼ばれる
    public static AttributeSupplier.Builder createAttributes() {
        return PikminEntity.createBaseAttributes()
                .add(Attributes.MAX_HEALTH, PURPLE_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, PURPLE_SPEED)
                .add(Attributes.ATTACK_DAMAGE, PURPLE_ATTACK);
    }

    // 投げた直後(ピクミンハンドが、赤ピクミンと同じ山なりの速さをつけたあと): 山なりに飛んで、頂点で止まる準備
    @Override
    protected void onThrown() {
        this.homingTarget = this.getLockOnTarget();   // ロックオンレンズでねらった敵(なければ null)
        this.phase = Phase.ARC;
        this.phaseTicks = 0;
        this.wasThrown = true;
        this.hitThisThrow = false;
        this.pendingWhistle = false;
        this.stompShockTicks = 0;
    }

    // オッチンの突進で投げ出されたとき: 着地しても衝撃波を出さない(投げたときだけ出す)
    @Override
    protected void onScatteredThrow() {
        this.phase = Phase.NONE;
        this.wasThrown = true;
        this.hitThisThrow = true;
        this.pendingWhistle = false;
        this.stompShockTicks = 0;
    }

    // 投げて飛んでいる間に呼ばれたら、覚えておく。着地して衝撃波を出したあとで、連れ歩きに戻る
    @Override
    public void callByWhistle() {
        if (this.isThrown() || this.phase != Phase.NONE) {
            this.pendingWhistle = true;
            return;
        }
        super.callByWhistle();
    }

    // 急降下している最中か
    public boolean isDiving() {
        return this.phase == Phase.DIVE;
    }

    // 止まっている間・急降下の間は、重力を受けない(速度を、こちらで決める)。山なりの間は、ふつうに重力を受ける
    @Override
    public boolean isNoGravity() {
        return this.phase == Phase.HOVER || this.phase == Phase.DIVE || super.isNoGravity();
    }

    // 山なりの間・止まっている間・急降下の間は、AIの歩く動き(敵に走る等)を加えない
    @Override
    public void travel(Vec3 travelVector) {
        if (this.phase != Phase.NONE) {
            super.travel(Vec3.ZERO);
            return;
        }
        super.travel(travelVector);
    }

    // AIの処理(敵への飛びつき等)のあとで呼ばれる。飛んでいる間は、狙いを消して、本来の速度に戻す
    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (this.phase != Phase.NONE && this.isThrown()) {
            this.setTarget(null);
            this.getNavigation().stop();
            if (this.phase != Phase.ARC) {
                this.setDeltaMovement(this.phaseVelocity);
            }
        }
    }

    // 狙っている敵が、まだ使えるか(生きていて、同じワールドにいる)
    @Nullable
    private LivingEntity validTarget() {
        LivingEntity t = this.homingTarget;
        if (t != null && t.isAlive() && !t.isRemoved() && t.level() == this.level()) {
            return t;
        }
        return null;
    }

    // 敵の真上へ向かう、横方向だけの動き(maxStep は、1tickの最大の移動)
    private Vec3 horizontalToward(LivingEntity t, double maxStep) {
        double dx = t.getX() - this.getX();
        double dz = t.getZ() - this.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.02D) {
            return Vec3.ZERO;
        }
        double step = Math.min(len, maxStep);
        return new Vec3(dx / len * step, 0.0D, dz / len * step);
    }

    // 投げて敵に当たった瞬間。急降下中に、敵の真上から当たったときだけ、その1体に一撃を与える
    @Override
    protected void onThrownHit(LivingEntity target) {
        this.hitThisThrow = true;

        // ウジンコを頭上から倒したとき(PikminEntity.stompSheargrub): 頭上の一撃はせず、地面に着いたら衝撃波を出す
        // (チャッピーの幼生を頭上から倒したときも同じ)
        if ((target instanceof SheargrubMaleEntity || target instanceof BulborbLarvaEntity) && target.isDeadOrDying()) {
            this.stompShockTicks = STOMP_SHOCK_WAIT_TICKS;
            return;
        }

        boolean fromAbove = this.phase == Phase.DIVE
                && this.getY() >= target.getY() + target.getBbHeight() * 0.6D;
        if (!fromAbove || !(this.level() instanceof ServerLevel serverLevel)) {
            return;   // 横から当たったときは、一撃なし
        }

        // 衝撃波(範囲)は出さない。当たった敵1体だけに、ダメージと硬直と振動
        PurpleShockwave.applyTo(serverLevel, this, target, HEAD_DAMAGE, HEAD_STUN_TICKS, true);
        serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                PikminSounds.PURPLE_SHOCK_HIT.get(), SoundSource.NEUTRAL, 1.0F, 1.0F);
    }

    @Override
    public void aiStep() {
        if (!this.level().isClientSide && this.phase != Phase.NONE) {
            if (!this.isThrown()) {
                // 敵に当たった・着地した・笛で呼ばれた: 投げの動きを終える
                this.phase = Phase.NONE;
                this.homingTarget = null;
            } else {
                this.applyPhaseVelocity();
            }
        }

        super.aiStep();

        if (this.level().isClientSide) {
            return;
        }

        // 山なりに飛んでいる最中に、壁や天井にぶつかったら、そこで止まって、急降下に入る
        if (this.phase == Phase.ARC && this.isThrown() && (this.horizontalCollision || this.verticalCollision)) {
            this.phase = Phase.HOVER;
            this.phaseTicks = HOVER_TICKS;
        }

        // 地面に着地した瞬間(敵に当たっていないとき)、衝撃波を出す
        boolean thrownNow = this.isThrown();
        if (this.wasThrown && !thrownNow && !this.hitThisThrow && this.onGround()
                && this.level() instanceof ServerLevel serverLevel) {
            this.emitGroundShock(serverLevel);
        }
        // ウジンコを頭上から倒したあと: 地面に着いた瞬間に、衝撃波を出す(水に入ったら・時間切れなら、出さない)
        if (this.stompShockTicks > 0 && !thrownNow) {
            if (this.isInWater() || this.isLatched()) {
                this.stompShockTicks = 0;
            } else if (this.onGround() && this.level() instanceof ServerLevel serverLevel) {
                this.stompShockTicks = 0;
                this.emitGroundShock(serverLevel);
            } else {
                this.stompShockTicks--;
            }
        }
        // 着地した瞬間(地面でも、敵に当たったあとでも)、ほかのピクミンと重なっていたら、少し跳ねて散らばる
        // (同じ場所に投げ続けても、山のように重なって圧死しないように)
        // (敵にくっついたときは、跳ねない)
        if (this.wasThrown && !thrownNow && !this.isLatched()) {
            this.scatterFromCrowd();
        }
        // 飛んでいる間に笛で呼ばれていたら、衝撃波を出したあとで、連れ歩きに戻る
        if (this.pendingWhistle && !thrownNow && this.phase == Phase.NONE) {
            this.pendingWhistle = false;
            super.callByWhistle();
        }

        this.wasThrown = thrownNow;
    }

    // 着地の衝撃波: まわりの敵を硬直させ(ウジンコは一撃で倒す)、紫の輪と音を出す
    private void emitGroundShock(ServerLevel serverLevel) {
        Vec3 center = this.position();
        PurpleShockwave.emit(serverLevel, this, center, SHOCK_RADIUS, 0.0F, GROUND_STUN_TICKS, false);
        ShockwaveRings.spawn(serverLevel, center.x, this.getY() + 0.1D, center.z, SHOCK_RADIUS, RING_COLOR);
        serverLevel.playSound(null, center.x, center.y, center.z,
                PikminSounds.PURPLE_SHOCK_GROUND.get(), SoundSource.NEUTRAL, 1.0F, 1.0F);
    }

    // まわり SCATTER_CHECK_RADIUS にほかのピクミンがいたら、そのピクミンたちから離れる向き
    // (真上に重なっていて向きが決まらなければ、ランダムな向き)へ、小さく跳ねる
    private void scatterFromCrowd() {
        List<PikminEntity> crowd = this.level().getEntitiesOfClass(PikminEntity.class,
                this.getBoundingBox().inflate(SCATTER_CHECK_RADIUS),
                p -> p != this && p.isAlive() && !p.isPassenger());
        if (crowd.isEmpty()) {
            return;
        }
        double ax = 0.0D;
        double az = 0.0D;
        for (PikminEntity p : crowd) {
            ax += this.getX() - p.getX();
            az += this.getZ() - p.getZ();
        }
        double len = Math.sqrt(ax * ax + az * az);
        if (len < 0.05D) {
            double angle = this.random.nextDouble() * Math.PI * 2.0D;
            ax = Math.cos(angle);
            az = Math.sin(angle);
            len = 1.0D;
        }
        this.getNavigation().stop();
        this.setDeltaMovement(ax / len * SCATTER_SPEED, SCATTER_UP, az / len * SCATTER_SPEED);
        this.hasImpulse = true;
    }

    // 投げて重なったときの圧死(エンティティが詰まりすぎたダメージ)は受けない(散らばるまでの間の、念のため)
    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        if (source.is(DamageTypes.CRAMMING)) {
            return true;
        }
        return super.isInvulnerableTo(source);
    }

    // 段階ごとに、速度を決めて、段階を進める
    private void applyPhaseVelocity() {
        // 山なり: 上に上がっている間は、赤ピクミンと同じく重力まかせ。上がりきった(頂点)ら、そこで止まる
        if (this.phase == Phase.ARC) {
            if (this.getDeltaMovement().y > 0.0D) {
                return;
            }
            this.phase = Phase.HOVER;
            this.phaseTicks = HOVER_TICKS;
        }
        switch (this.phase) {
            case HOVER -> {
                // 空中に止まる。敵が動いたら、真上に合わせ続ける
                LivingEntity t = this.validTarget();
                this.setDeltaMovement(t != null ? this.horizontalToward(t, HOVER_ADJUST) : Vec3.ZERO);
                if (--this.phaseTicks <= 0) {
                    this.phase = Phase.DIVE;
                }
            }
            case DIVE -> {
                // 真下に降下する。敵がいれば、その真上に合わせながら
                LivingEntity t = this.validTarget();
                Vec3 h = (t != null) ? this.horizontalToward(t, DIVE_ADJUST) : Vec3.ZERO;
                double dy = -DIVE_SPEED;
                if (t != null) {
                    // 横に動いたあと、敵の真上にいるなら、頭のてっぺんでぴったり止まる(埋まらない)
                    double rx = t.getX() - (this.getX() + h.x);
                    double rz = t.getZ() - (this.getZ() + h.z);
                    double gap = this.getY() - (t.getY() + t.getBbHeight());
                    if (rx * rx + rz * rz < 0.4D * 0.4D && gap > -0.05D) {
                        // 頭までの距離だけ降りる。最低でも0.05は降りて、止まりきらないようにする
                        dy = -Math.min(DIVE_SPEED, Math.max(gap, 0.05D));
                    }
                }
                this.setDeltaMovement(h.x, dy, h.z);
            }
            default -> { }
        }
        this.phaseVelocity = this.getDeltaMovement();
        this.hurtMarked = true;
    }
}