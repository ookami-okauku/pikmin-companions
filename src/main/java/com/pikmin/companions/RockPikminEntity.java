package com.pikmin.companions;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;

import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;

// 岩ピクミン(投げて当たるとダメージが大きい・投げるとガラスを割る・赤ピクミンと同じ山なりに飛ぶ・頭突きで戦う)
public class RockPikminEntity extends PikminEntity {

    // 投げて当たったときのダメージ(通常の殴りは基本1.0)
    private static final float THROW_DAMAGE = 3.0F;

    // ガラスを割るときの、まわりを調べる範囲(ブロック)
    private static final double BREAK_REACH = 0.25D;

    // ガラスを抜けるときに、ぶつかる前の勢いをどれだけ残すか(1.0で全部)
    private static final double BREAK_THROUGH_SPEED = 0.8D;

    // ---- 頭突き攻撃(突進 → 頭突き → ふっとぶ → 倒れる → 起き上がる) ----

    // ★頭突きのダメージ = 攻撃力 × この倍率
    private static final float HEADBUTT_DAMAGE_MULT = 2.5F;
    // ★頭突きが当たった音(軽い小キック)の大きさ
    private static final float HEADBUTT_VOLUME = 0.7F;

    // ★突進の速さ(歩く速さの何倍か)
    private static final double RUSH_SPEED = 2.0D;

    // 頭突きに入る距離(体の当たり判定どうしが、横にこの距離以内)
    private static final double HEADBUTT_REACH = 0.3D;

    // ★ふっとぶ強さ(横・上)。横を大きくすると遠くまで、上を大きくすると長く飛ぶ
    private static final double KNOCKBACK_HORIZONTAL = 0.3D;
    private static final double KNOCKBACK_UP = 0.5D;

    // 各段階の長さ(tick。20tick = 1秒)。アニメの長さに合わせてある
    private static final int HEADBUTT_TICKS = 5;     // 頭突き 0.25秒
    private static final int HEADBUTT_HIT_TICK = 2;  // 頭突きが当たる瞬間(頭突き開始から)
    private static final int KNOCKBACK_TICKS = 20;   // ふっとぶ 1秒
    private static final int DOWN_TICKS = 24;        // 倒れている 1.2秒
    private static final int GETUP_TICKS = 8;        // 起き上がる 約0.4秒(アニメは0.375秒)

    // ★起き上がる瞬間の、ジャンプの強さ。大きいほど高く跳ぶ(0.25 で、ちょっと跳ぶくらい)
    private static final double GETUP_HOP = 0.25D;

    // 戦いの段階(画面側にも伝える)
    private static final int PHASE_NONE = 0;
    private static final int PHASE_RUSH = 1;
    private static final int PHASE_HEADBUTT = 2;
    private static final int PHASE_KNOCKBACK = 3;
    private static final int PHASE_DOWN = 4;
    private static final int PHASE_GETUP = 5;

    private static final EntityDataAccessor<Integer> RAM_PHASE =
            SynchedEntityData.defineId(RockPikminEntity.class, EntityDataSerializers.INT);

    // ふっとぶ・倒れる間、体の向きを固定するための記録
    private float lockedYaw = 0.0F;

    public RockPikminEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(RAM_PHASE, PHASE_NONE);
    }

    @Override
    protected String getPikminName() {
        return "岩ピクミン";
    }

    // ★追加: アニメ名の前の部分(animation.rock_pikmin.walk など)
    @Override
    protected String getAnimationPrefix() {
        return "rock_pikmin";
    }

    @Override
    public PikminColor getPikminColor() {
        return PikminColor.ROCK;
    }

    // つぼみ・花の絵があるので、花になれる
    @Override
    public boolean supportsGrowth() {
        return true;
    }

    // ---- 頭突き攻撃 ----

    // 解散中の攻撃は、共通の殴りではなく、頭突きで行う
    @Override
    protected boolean usesCustomAttack() {
        return true;
    }

    // 頭突きの動きの間は、歩き・待機のアニメを止める
    @Override
    protected boolean isSpecialAnimActive() {
        return this.getRamPhase() != PHASE_NONE;
    }

    public int getRamPhase() {
        return this.entityData.get(RAM_PHASE);
    }

    private void setRamPhase(int phase) {
        this.entityData.set(RAM_PHASE, phase);
        if (phase == PHASE_KNOCKBACK) {
            this.lockedYaw = this.getYRot();   // 飛んでいる間は、この向きのまま
        }
    }

    // 頭突き・ふっとび・倒れる・起き上がる、の間は、自分では歩かない
    @Override
    public void travel(Vec3 travelVector) {
        int phase = this.getRamPhase();
        if (phase == PHASE_HEADBUTT || phase == PHASE_KNOCKBACK
                || phase == PHASE_DOWN || phase == PHASE_GETUP) {
            super.travel(Vec3.ZERO);
        } else {
            super.travel(travelVector);
        }
    }

    // 倒されたら、頭突きの動きをやめる
    @Override
    protected void onKnockedDown() {
        this.setRamPhase(PHASE_NONE);
    }

    // 頭突きが当たった瞬間: ダメージ・音・火花。
    // 岩ピクミンの通常攻撃なので、ほかのピクミンの殴る攻撃と同じく、無敵時間を無視して、NORMAL_ATTACK_SCALE をかける
    private void headbuttHit(LivingEntity target) {
        float damage = (float) (this.getAttributeValue(Attributes.ATTACK_DAMAGE) * HEADBUTT_DAMAGE_MULT * NORMAL_ATTACK_SCALE
                * PikminCrowdDamage.recordAndGetFactor(this, target));   // 大勢で殴っているときは小さく
        target.invulnerableTime = 0;
        target.hurt(this.damageSources().mobAttack(this), damage);

        // ノックバックはなし(ユーザーの指定: ピクミンの攻撃はノックバックなし。PikminNoKnockback)

        this.level().playSound(null, target.getX(), target.getY(), target.getZ(),
                PikminSounds.ROCK_HEADBUTT.get(), SoundSource.NEUTRAL, HEADBUTT_VOLUME,
                0.9F + this.random.nextFloat() * 0.2F);   // 軽い小キック(前はマイクラの金床の音)
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.CRIT,
                    target.getX(), target.getY() + target.getBbHeight() * 0.5D, target.getZ(),
                    10, 0.3D, 0.3D, 0.3D, 0.2D);
        }
    }

    // 敵と反対の方向へ、はね飛ばされる
    private void launchBack(LivingEntity target) {
        double ax;
        double az;
        if (target != null) {
            ax = this.getX() - target.getX();
            az = this.getZ() - target.getZ();
        } else {
            Vec3 look = this.getLookAngle();
            ax = -look.x;
            az = -look.z;
        }
        double len = Math.sqrt(ax * ax + az * az);
        if (len < 1.0E-4D) {
            Vec3 look = this.getLookAngle();
            ax = -look.x;
            az = -look.z;
            len = Math.max(Math.sqrt(ax * ax + az * az), 1.0E-4D);
        }
        this.setDeltaMovement(ax / len * KNOCKBACK_HORIZONTAL, KNOCKBACK_UP, az / len * KNOCKBACK_HORIZONTAL);
        this.hurtMarked = true;
        this.hasImpulse = true;
        // (はね返されたときの音は、ユーザーの指定で鳴らさない)
    }

    // アニメ: 戦いの段階に合わせて切り替える
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        super.registerControllers(controllers);

        RawAnimation rush = RawAnimation.begin().thenLoop("animation.rock_pikmin.rush");
        RawAnimation headbutt = RawAnimation.begin().thenPlay("animation.rock_pikmin.headbutt");
        RawAnimation knockback = RawAnimation.begin().thenPlayAndHold("animation.rock_pikmin.knockback");
        RawAnimation down = RawAnimation.begin().thenLoop("animation.rock_pikmin.down");
        RawAnimation getup = RawAnimation.begin().thenPlay("animation.rock_pikmin.getup");

        controllers.add(new AnimationController<>(this, "ram_controller", 0, state -> {
            switch (this.getRamPhase()) {
                case PHASE_RUSH:
                    return state.setAndContinue(rush);
                case PHASE_HEADBUTT:
                    return state.setAndContinue(headbutt);
                case PHASE_KNOCKBACK:
                    return state.setAndContinue(knockback);
                case PHASE_DOWN:
                    return state.setAndContinue(down);
                case PHASE_GETUP:
                    return state.setAndContinue(getup);
                default:
                    return software.bernie.geckolib.core.object.PlayState.STOP;
            }
        }));
    }

    // 頭突きで戦うGoal(解散中で、敵がいるときだけ)
    private static class RamGoal extends Goal {
        private final RockPikminEntity rock;
        private int phaseTicks;
        private int recalcTimer;

        public RamGoal(RockPikminEntity rock) {
            this.rock = rock;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (!this.rock.isDismissed() || this.rock.isThrown() || this.rock.isCharging()) {
                return false;
            }
            LivingEntity target = this.rock.getTarget();
            return target != null && target.isAlive();
        }

        @Override
        public boolean canContinueToUse() {
            if (!this.rock.isDismissed()) {
                return false;   // 笛で呼ばれたら、そこでやめる
            }
            int phase = this.rock.getRamPhase();
            if (phase == PHASE_HEADBUTT || phase == PHASE_KNOCKBACK
                    || phase == PHASE_DOWN || phase == PHASE_GETUP) {
                return true;    // 敵が倒れても、起き上がるまでは続ける
            }
            LivingEntity target = this.rock.getTarget();
            return target != null && target.isAlive();
        }

        @Override
        public void start() {
            this.enter(PHASE_RUSH);
            this.recalcTimer = 0;
            this.rock.setAggressive(true);
        }

        @Override
        public void stop() {
            this.rock.setRamPhase(PHASE_NONE);
            this.rock.setAggressive(false);
            this.rock.getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        private void enter(int phase) {
            this.rock.setRamPhase(phase);
            this.phaseTicks = 0;
        }

        @Override
        public void tick() {
            LivingEntity target = this.rock.getTarget();
            this.phaseTicks++;

            switch (this.rock.getRamPhase()) {
                case PHASE_RUSH -> this.tickRush(target);
                case PHASE_HEADBUTT -> this.tickHeadbutt(target);
                case PHASE_KNOCKBACK -> {
                    if (this.phaseTicks >= KNOCKBACK_TICKS) {
                        this.enter(PHASE_DOWN);
                        this.rock.spawnLandingDust();
                        this.rock.level().playSound(null, this.rock.getX(), this.rock.getY(), this.rock.getZ(),
                                SoundEvents.STONE_FALL, SoundSource.NEUTRAL, 0.8F, 0.9F);
                    }
                }
                case PHASE_DOWN -> {
                    if (this.phaseTicks >= DOWN_TICKS) {
                        this.enter(PHASE_GETUP);
                        // 起き上がる瞬間に、ちょっと跳ぶ
                        if (this.rock.onGround()) {
                            this.rock.setDeltaMovement(0.0D, GETUP_HOP, 0.0D);
                            this.rock.hurtMarked = true;
                            this.rock.hasImpulse = true;
                        }
                    }
                }
                case PHASE_GETUP -> {
                    if (this.phaseTicks >= GETUP_TICKS) {
                        if (target != null && target.isAlive() && this.rock.distanceToSqr(target) <= 256.0D) {
                            this.enter(PHASE_RUSH);
                            this.recalcTimer = 0;
                        } else {
                            this.enter(PHASE_NONE);
                        }
                    }
                }
                default -> { }
            }
        }

        // 敵に向かって、走る
        private void tickRush(LivingEntity target) {
            if (target == null) {
                return;
            }
            this.rock.getLookControl().setLookAt(target, 30.0F, 30.0F);

            if (--this.recalcTimer <= 0 || this.rock.getNavigation().isDone()) {
                this.recalcTimer = 4 + this.rock.getRandom().nextInt(7);
                this.rock.getNavigation().moveTo(target, RUSH_SPEED);
            }

            boolean inReach = this.rock.getBoundingBox()
                    .inflate(HEADBUTT_REACH, 0.3D, HEADBUTT_REACH)
                    .intersects(target.getBoundingBox());

            // 道探しが終わっているのに届かないときは、敵の方へ直接走る
            if (!inReach && this.rock.getNavigation().isDone()
                    && this.rock.distanceToSqr(target) <= 16.0D) {
                this.rock.getMoveControl().setWantedPosition(
                        target.getX(), target.getY(), target.getZ(), RUSH_SPEED);
            }

            if (inReach) {
                this.rock.getNavigation().stop();
                this.rock.setDeltaMovement(0.0D, this.rock.getDeltaMovement().y, 0.0D);
                this.rock.hurtMarked = true;
                this.enter(PHASE_HEADBUTT);
            }
        }

        // 頭突き: 途中でダメージ、終わったらふっとぶ
        private void tickHeadbutt(LivingEntity target) {
            this.rock.getNavigation().stop();
            if (target != null) {
                this.rock.getLookControl().setLookAt(target, 30.0F, 30.0F);
            }

            if (this.phaseTicks == HEADBUTT_HIT_TICK && target != null && target.isAlive()
                    && this.rock.getBoundingBox().inflate(0.9D, 0.5D, 0.9D)
                    .intersects(target.getBoundingBox())) {
                this.rock.headbuttHit(target);
            }

            if (this.phaseTicks >= HEADBUTT_TICKS) {
                this.enter(PHASE_KNOCKBACK);
                this.rock.launchBack(target);
            }
        }
    }

    @Override
    protected void registerGoals() {
        super.registerGoals();
        this.goalSelector.addGoal(2, new RamGoal(this));
    }

    // ★岩ピクミンは、投げて敵に当たっても、くっつかない(ぶつかって落ちる)
    @Override
    protected boolean canLatch() {
        return false;
    }

    // ★投げて敵に当たった瞬間: 大きなダメージを与える
    @Override
    protected void onThrownHit(LivingEntity target) {
        target.invulnerableTime = 0;   // 攻撃を受けた直後の無敵時間を無視して、必ずダメージを入れる
        target.hurt(this.damageSources().mobAttack(this), THROW_DAMAGE);

        // 頭突きと同じ、軽い小キックの音(ユーザーの指定。前はマイクラの金床の音)
        this.level().playSound(null, target.getX(), target.getY(), target.getZ(),
                PikminSounds.ROCK_HEADBUTT.get(), SoundSource.NEUTRAL, HEADBUTT_VOLUME,
                0.9F + this.random.nextFloat() * 0.2F);
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.CRIT,
                    target.getX(), target.getY() + target.getBbHeight() * 0.5D, target.getZ(),
                    10, 0.3D, 0.3D, 0.3D, 0.2D);
        }
    }

    // ★毎tick: 投げられて飛んでいる間は、ガラスを割る(割ったら、そのまま抜ける)
    @Override
    public void aiStep() {
        Vec3 before = this.getDeltaMovement();   // ぶつかる前の勢い
        super.aiStep();

        if (!this.level().isClientSide && this.isThrown()) {
            this.breakGlassAround(before);
        }

        // ふっとぶ・倒れる・起き上がる間は、体の向きを動かさない
        if (!this.level().isClientSide) {
            int phase = this.getRamPhase();
            if (phase == PHASE_KNOCKBACK || phase == PHASE_DOWN || phase == PHASE_GETUP) {
                this.setYRot(this.lockedYaw);
                this.yRotO = this.lockedYaw;
                this.yBodyRot = this.lockedYaw;
                this.yBodyRotO = this.lockedYaw;
                this.yHeadRot = this.lockedYaw;
                this.yHeadRotO = this.lockedYaw;
            }
        }
    }

    // まわりのガラスを割る。割ったら true を返す
    private boolean breakGlassAround(Vec3 motionBefore) {
        AABB box = this.getBoundingBox().inflate(BREAK_REACH);
        BlockPos min = BlockPos.containing(box.minX, box.minY, box.minZ);
        BlockPos max = BlockPos.containing(box.maxX, box.maxY, box.maxZ);

        boolean broke = false;
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            BlockState state = this.level().getBlockState(pos);
            if (!state.is(Tags.Blocks.GLASS) && !state.is(Tags.Blocks.GLASS_PANES)) {
                continue;
            }
            // 壊せないブロック(硬さがマイナス)は、割らない
            if (state.getDestroySpeed(this.level(), pos) < 0.0F) {
                continue;
            }
            this.level().destroyBlock(pos.immutable(), false);
            broke = true;
        }

        // 割ったら、ぶつかる前の勢いを戻して、穴を抜けるようにする
        if (broke) {
            this.setDeltaMovement(
                    motionBefore.x * BREAK_THROUGH_SPEED,
                    motionBefore.y,
                    motionBefore.z * BREAK_THROUGH_SPEED);
            this.hurtMarked = true;
        }
        return broke;
    }

    // 突進(トツゲキ笛)で敵に当たったら、投げて当たったときと同じ演出(ダメージ・音・火花)
    @Override
    protected void onChargeHit(LivingEntity target) {
        this.onThrownHit(target);
    }

    // PikminEntities.java から呼ばれる。今は赤・青・黄と同じステータス
    public static AttributeSupplier.Builder createAttributes() {
        return PikminEntity.createBaseAttributes();
    }
}