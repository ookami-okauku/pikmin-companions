package com.pikmin.companions;

import java.util.EnumSet;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

// イモガエル(yellow_wollyhop)。ユーザーの指定:
// ・ふだんは 待機(idle)・毛づくろい(idle_groom)・跳ねて歩く(walk)
// ・ねらう相手が近づくと、飛び上がって、最高点で袋をふくらませてから、落ちて踏みつぶす(jump_stomp)
// ・ピクミンが SHAKE_LATCH_COUNT 匹以上くっつく、または まわりに SHAKE_CROWD_COUNT 匹以上いると、1〜2回じたばた(turn のアニメ)してから振り払って(shake_off)、1秒ほど止まる
// ・体力60・ダメージ10
// 飛ぶ高さは、プログラムが本当に体を持ち上げる(当たり判定もいっしょに動く)。時間はアニメ(jump_stomp)に合わせてある。
// 上がる間に相手の真上(跳んだときの位置)まで進み、最高点では位置を固定して、そこから急降下する(ユーザーの指定)
public class YellowWollyhopEntity extends Monster implements GeoEntity {

    // ---- ★ステータス ----
    private static final double MAX_HEALTH = 80.0D;           // 体力(ユーザーの指定。60 → 80)
    private static final float STOMP_DAMAGE = 10.0F;          // 踏みつぶしのダメージ(プレイヤー・オッチン・見張り砲台。ユーザーの指定)
    private static final float PIKMIN_CRUSH_DAMAGE = 1000.0F; // ピクミンはつぶれる(岩ピクミンは平気)
    private static final double WALK_SPEED = 0.2D;            // 歩く速さ
    private static final double WANDER_SPEED_MULT = 0.7D;     // うろうろ歩くときの速さの倍率
    private static final double CHASE_SPEED_MULT = 1.1D;      // 相手に近づくときの速さの倍率
    private static final double FOLLOW_RANGE = 16.0D;         // ねらう相手を見つける距離(ブロック)
    private static final double KNOCKBACK_RESIST = 1.0D;      // ノックバックのされにくさ(1.0 = ノックバックしない。ユーザーの指定)

    // ---- ★ジャンプして踏みつぶす(時間はアニメ jump_stomp に合わせた。アニメを直したらここも直す) ----
    private static final double JUMP_RANGE = 8.0D;            // 相手がこの距離に来たら跳ぶ(ブロック)
    private static final int JUMP_COOLDOWN = 50;              // 着地してから次に跳べるまで(tick)
    private static final int JUMP_CROUCH_TICK = 6;            // しゃがみ終わり(0.3秒)= 跳び上がる
    private static final int JUMP_TOP_TICK = 14;              // 最高点に着く(0.7秒)
    private static final int JUMP_PUFF_TICK = 15;             // 袋をふくらませ始める(音)
    private static final int JUMP_DEFLATE_TICK = 39;          // 袋をへこませ始める(音、1.95秒)
    private static final int JUMP_FALL_TICK = 46;             // 落ち始め(2.3秒)
    private static final double JUMP_LAND_TIME = 2.52D;       // 着地(秒。アニメの J_LAND)
    private static final int JUMP_TOTAL_TICKS = 66;           // アニメの長さ(3.32秒)
    private static final int JUMP_MAX_FALL_TICKS = 40;        // 地面が低くて着かないとき、ふつうに落ちて待つ最大の時間(tick)
    private static final double JUMP_HEIGHT_PX = 96.0D;       // 最高点(px = 6ブロック。ユーザーの指定: ジャンプで攻撃しても届かないくらい)
    private static final double STOMP_RADIUS = 1.6D;          // 踏みつぶしの範囲(体の真ん中から、ブロック)
    private static final double STOMP_HIT_HEIGHT = 1.5D;      // 踏みつぶしの範囲の高さ(ブロック)
    private static final int STOMP_DUST = 30;                 // 着地の土けむりの数

    // ---- ★向きを変える(turn。跳ぶ前に相手のほうを向く) ----
    private static final float TURN_DEGREES_PER_ANIM = 40.0F;  // 方向転換のアニメ1回(0.8秒)で向きを変える角度(度。ユーザーの指定で20から40に)
    private static final float TURN_SPEED = TURN_DEGREES_PER_ANIM / 16.0F;   // 1tick ぶん(turn のアニメ1回 = 16tick)
    private static final float WALK_TURN_START_ANGLE = 10.0F;  // 歩く向きがこの角度よりずれたら、止まって方向転換する(度。ユーザーの指定: 方向転換と移動を一緒にしない)
    private static final float WALK_TURN_DONE_ANGLE = 2.0F;
    // ★跳ねて歩く(ユーザーの指定: 跳ねていないのに進んでいた)。歩くアニメ1回 = 一跳ね(0.9秒)ごとに区切り、
    // 体が浮いている間(アニメの root が上がっている 0.05〜0.75秒)だけ前へ進む。しゃがむ・着地の間は止まる
    private static final int HOP_PERIOD = 18;                 // 一跳ねの長さ(tick。歩くアニメ walk の長さ 0.9秒)
    private static final int HOP_AIR_START = 1;               // この tick から進む
    private static final int HOP_AIR_END = 15;                // この tick まで進む(着地 0.76秒)
    private static final float HOP_AIR_SPEED_MULT = 18.0F / 15.0F;   // 進む間だけ少し速くして、平均の速さを前と同じにする    // 歩くための方向転換は、ここまで向いたら終わる(度)
    private static final float JUMP_FACE_SPEED = 9.0F;        // ジャンプのしゃがみ(止まっている間)に、着地点へ向く速さ(度/tick)。飛んでいる間は向きを変えない
    private static final float TURN_DONE_ANGLE = 10.0F;       // この角度まで向いたら跳ぶ(度)
    private static final int TURN_MAX_TICKS = 160;            // 向きを変える最大の時間(tick。8秒 = 約200度)
    private static final int TURN_ANIM_TICKS = 16;            // turn アニメ1回(0.8秒)

    // ---- ★振り払い ----
    private static final int SHAKE_LATCH_COUNT = 5;           // くっついたピクミンがこの数以上で振り払う(ユーザーの指定: 一定量)
    private static final int SHAKE_CROWD_COUNT = 8;           // まわりのピクミン(くっついている子もふくむ)がこの数以上でも振り払う(ユーザーの指定)
    private static final double SHAKE_CROWD_RANGE = 1.5D;     // 「まわり」= 体の当たり判定からこの距離(ブロック)以内。振り払いで吹き飛ばすのも同じ範囲
    private static final int STRUGGLE_MIN_TIMES = 1;          // 振り払う前に、じたばた(turn のアニメ)する回数(ユーザーの指定: 1〜2回。ダメージの代わり)
    private static final int STRUGGLE_MAX_TIMES = 2;
    private static final float STRUGGLE_TURN_SPEED = TURN_SPEED;    // じたばたしながら向きを変える速さ(度/tick)
    private static final int STRUGGLE_WAIT_TICKS = 10;        // じたばた1回ごとの待ち時間(0.5秒、待機のアニメ。ユーザーの指定)
    private static final int SHAKE_TICKS = 17;                // shake_off アニメの長さ(0.85秒)
    private static final int SHAKE_FLING_TICK = 3;            // 体をふり始めたとき(0.15秒)に吹き飛ばす
    private static final int SHAKE_PAUSE_TICKS = 20;          // 振り払ったあと止まる時間(1秒。ユーザーの指定)
    private static final int SHAKE_STAND_UP_TICKS = 100;      // 吹き飛ばされたピクミンが起き上がるまで(5秒)
    private static final double SHAKE_FLING_SPEED = 0.45D;    // 横へ飛ぶ速さ
    private static final double SHAKE_FLING_UP = 0.35D;       // 上へ飛ぶ速さ

    // ---- ★毛づくろい ----
    private static final int GROOM_TICKS = 80;                // idle_groom アニメ1回(4秒)
    private static final int GROOM_CHANCE = 300;              // 止まっているとき、1tick に 1/この数 で毛づくろいを始める
    private static final int GROOM_COOLDOWN = 200;            // 毛づくろいのあと、次まで最低この時間(tick)

    // ---- ★音(WollyhopSounds。合成した音) ----
    private static final float STOMP_VOLUME = 2.0F;           // 着地「ドスン!」(遠くまで聞こえる)
    private static final float PUFF_VOLUME = 1.0F;            // 膨らむ・しぼむ
    private static final float VOICE_VOLUME = 1.0F;           // 鳴き声・じたばた・ダメージ・倒される
    private static final float HOP_VOLUME = 0.6F;             // 跳ねる足音
    private static final float SHAKE_VOLUME = 1.0F;           // 振り払い
    private static final int HOP_SOUND_TICK = 15;             // 一跳ねの中で足音を鳴らす(着地 0.76秒)
    private static final int HURT_SOUND_COOLDOWN = 20;        // ダメージの声は1秒に1回まで(ピクミンが殴るたびに鳴らないように)
    private int hurtSoundCooldown = 0;

    // 画面側へ送る、いまの動き
    public enum Action { NONE, TURN, JUMP, SHAKE, GROOM, STRUGGLE, STRUGGLE_WAIT }

    private static final EntityDataAccessor<Integer> ACTION =
            SynchedEntityData.defineId(YellowWollyhopEntity.class, EntityDataSerializers.INT);
    // 跳ねて歩いている途中か(画面側で歩くアニメを出す。アニメの始まりと一跳ねの始まりがそろう)
    private static final EntityDataAccessor<Boolean> HOPPING =
            SynchedEntityData.defineId(YellowWollyhopEntity.class, EntityDataSerializers.BOOLEAN);
    private int hopTicks = -1;   // 一跳ねの中の時間(-1 = 跳ねていない。サーバー)

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int actionTicks = 0;
    private int jumpCooldown = 0;
    private int pauseTicks = 0;
    private int groomCooldown = 0;
    private boolean jumpAfterShake = false;   // 振り払って止まったあと、すぐ跳ぶ
    private int struggleLeft = 0;      // あと何回じたばたするか
    private float struggleDir = 1.0F;  // じたばたで回る向き
    private boolean landed = false;
    private double jumpGroundY;
    private Vec3 jumpStart = Vec3.ZERO;
    private Vec3 landTarget = Vec3.ZERO;

    public YellowWollyhopEntity(EntityType<? extends YellowWollyhopEntity> type, Level level) {
        super(type, level);
        this.xpReward = 8;
        this.moveControl = new FrogMoveControl(this);
    }

    // 方向転換の行き先(ジャンプの相手へ向くときは、相手の位置を毎tick入れ直す)
    private double turnX;
    private double turnZ;
    private boolean turnForJump;

    private void startTurn(double x, double z, boolean forJump) {
        this.getNavigation().stop();
        this.turnX = x;
        this.turnZ = z;
        this.turnForJump = forJump;
        this.setAction(Action.TURN);
    }

    private float angleToPoint(double x, double z) {
        float want = (float) (Mth.atan2(z - this.getZ(), x - this.getX()) * Mth.RAD_TO_DEG) - 90.0F;
        return Mth.wrapDegrees(want - this.getYRot());
    }

    // 歩く: 行き先の向きがずれていたら、進まずに止まって方向転換してから進む(ユーザーの指定: 方向転換と移動を一緒にしない)
    private static class FrogMoveControl extends net.minecraft.world.entity.ai.control.MoveControl {
        private final YellowWollyhopEntity frog;

        FrogMoveControl(YellowWollyhopEntity frog) {
            super(frog);
            this.frog = frog;
        }

        @Override
        public void tick() {
            if (this.frog.getAction() != Action.NONE) {
                this.frog.stopHopping();
                super.tick();
                return;
            }
            if (this.operation == Operation.MOVE_TO) {
                double dx = this.wantedX - this.frog.getX();
                double dz = this.wantedZ - this.frog.getZ();
                if (dx * dx + dz * dz > 0.01D
                        && Math.abs(this.frog.angleToPoint(this.wantedX, this.wantedZ)) > WALK_TURN_START_ANGLE) {
                    this.frog.setZza(0.0F);
                    this.frog.setSpeed(0.0F);
                    this.frog.stopHopping();
                    this.frog.startTurnInPlace(this.wantedX, this.wantedZ);
                    return;
                }
            }
            this.tickHop();
        }

        // 一跳ねずつ進む: 浮いている間だけ、ふつうの歩き(super.tick)で進み、ほかの間は止まる
        private void tickHop() {
            YellowWollyhopEntity f = this.frog;
            boolean wantsMove = this.operation == Operation.MOVE_TO;
            if (f.hopTicks < 0) {
                if (!wantsMove || !f.onGround()) {
                    super.tick();
                    return;
                }
                f.hopTicks = 0;
                f.entityData.set(HOPPING, true);
            }
            int phase = f.hopTicks;
            if (wantsMove && phase >= HOP_AIR_START && phase <= HOP_AIR_END) {
                super.tick();
                f.setSpeed(f.getSpeed() * HOP_AIR_SPEED_MULT);
            } else {
                f.setSpeed(0.0F);
                f.setZza(0.0F);
                if (phase > HOP_AIR_END || phase < HOP_AIR_START) {
                    // 着地・しゃがみの間は、すべらない
                    f.setDeltaMovement(0.0D, f.getDeltaMovement().y, 0.0D);
                }
            }
            if (phase == HOP_SOUND_TICK) {
                f.playSound(WollyhopSounds.HOP.get(), HOP_VOLUME, 0.95F + f.random.nextFloat() * 0.1F);
            }
            if (++f.hopTicks >= HOP_PERIOD) {
                // 一跳ねが終わった: まだ進むなら次の一跳ね、そうでなければ止まる
                if (wantsMove || this.operation == Operation.MOVE_TO) {
                    f.hopTicks = 0;
                } else {
                    f.stopHopping();
                }
            }
        }
    }

    private void stopHopping() {
        this.hopTicks = -1;
        if (this.entityData.get(HOPPING)) {
            this.entityData.set(HOPPING, false);
        }
    }

    // 歩くための方向転換(道は止めずに、向き終わったら続きを歩く)
    private void startTurnInPlace(double x, double z) {
        this.turnX = x;
        this.turnZ = z;
        this.turnForJump = false;
        this.setAction(Action.TURN);
    }

    // 体と頭の向きは、いつも yRot と同じ(マイクラの「頭の向きに体がゆっくりついていく」で、勝手に回らないように)
    @Override
    protected net.minecraft.world.entity.ai.control.BodyRotationControl createBodyControl() {
        return new net.minecraft.world.entity.ai.control.BodyRotationControl(this) {
            @Override
            public void clientTick() {
                YellowWollyhopEntity.this.yBodyRot = YellowWollyhopEntity.this.getYRot();
                YellowWollyhopEntity.this.yHeadRot = YellowWollyhopEntity.this.getYRot();
            }
        };
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, MAX_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, WALK_SPEED)
                .add(Attributes.ATTACK_DAMAGE, STOMP_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, FOLLOW_RANGE)
                .add(Attributes.KNOCKBACK_RESISTANCE, KNOCKBACK_RESIST);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(ACTION, Action.NONE.ordinal());
        this.entityData.define(HOPPING, false);
    }

    public Action getAction() {
        int i = this.entityData.get(ACTION);
        return i >= 0 && i < Action.values().length ? Action.values()[i] : Action.NONE;
    }

    private void setAction(Action action) {
        this.entityData.set(ACTION, action.ordinal());
        this.actionTicks = 0;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new FloatGoal(this));
        this.goalSelector.addGoal(2, new ApproachGoal(this));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, WANDER_SPEED_MULT));

        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(
                this, LivingEntity.class, 10, true, false, BulborbEntity::isValidTarget));
    }

    // 動き(ジャンプ・振り払いなど)の間と、振り払ったあと止まっている間は、AI(歩く・ねらう)を止める
    @Override
    protected boolean isImmobile() {
        return super.isImmobile() || (!this.level().isClientSide
                && (this.getAction() != Action.NONE || this.pauseTicks > 0));
    }

    // ---- 毎tick ----

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide || this.isDeadOrDying()) {
            return;
        }
        if (this.getAction() != Action.JUMP && this.isNoGravity()) {
            this.setNoGravity(false);   // ジャンプの途中で保存されたときなど
        }
        if (this.jumpCooldown > 0) {
            this.jumpCooldown--;
        }
        if (this.groomCooldown > 0) {
            this.groomCooldown--;
        }
        if (this.hurtSoundCooldown > 0) {
            this.hurtSoundCooldown--;
        }
        switch (this.getAction()) {
            case NONE -> this.tickFree();
            case TURN -> this.tickTurn();
            case JUMP -> this.tickJump();
            case SHAKE -> this.tickShake();
            case GROOM -> this.tickGroom();
            case STRUGGLE -> this.tickStruggle();
            case STRUGGLE_WAIT -> this.tickStruggleWait();
        }
    }

    private void tickFree() {
        if (this.pauseTicks > 0) {
            this.pauseTicks--;
            this.getNavigation().stop();
            return;
        }
        if (this.jumpAfterShake) {
            // 振り払ったあとは、ピクミンが多くても、まず跳ぶ(ユーザーの指定)
            this.jumpAfterShake = false;
            if (this.onGround()) {
                this.startJump(this.jumpTargetAfterShake());
                return;
            }
        }
        if (this.countLatched() >= SHAKE_LATCH_COUNT || this.crowdPikmin().size() >= SHAKE_CROWD_COUNT) {
            this.startStruggle();
            return;
        }
        LivingEntity target = this.getTarget();
        if (target != null && this.canJumpAt(target)) {
            if (Math.abs(this.angleTo(target)) > TURN_DONE_ANGLE) {
                this.startTurn(target.getX(), target.getZ(), true);
            } else {
                this.startJump(target);
            }
            return;
        }
        // 止まっていて、相手もいないとき、ときどき毛づくろい
        if (target == null && this.groomCooldown <= 0 && this.onGround() && this.getNavigation().isDone()
                && this.random.nextInt(GROOM_CHANCE) == 0) {
            this.setAction(Action.GROOM);
        }
    }

    // 跳んでよい相手か: 近い・見えている・地面にいる・クールダウンが終わっている
    private boolean canJumpAt(LivingEntity target) {
        return this.jumpCooldown <= 0 && this.onGround() && target.isAlive() && BulborbEntity.isValidTarget(target)
                && this.distanceToSqr(target) <= JUMP_RANGE * JUMP_RANGE && this.hasLineOfSight(target);
    }

    // 相手の方向と、いまの向きの差(度)
    private float angleTo(LivingEntity target) {
        float want = (float) (Mth.atan2(target.getZ() - this.getZ(), target.getX() - this.getX()) * Mth.RAD_TO_DEG) - 90.0F;
        return Mth.wrapDegrees(want - this.getYRot());
    }

    private void faceToward(double x, double z, float maxTurn) {
        float want = (float) (Mth.atan2(z - this.getZ(), x - this.getX()) * Mth.RAD_TO_DEG) - 90.0F;
        float diff = Mth.clamp(Mth.wrapDegrees(want - this.getYRot()), -maxTurn, maxTurn);
        float yaw = this.getYRot() + diff;
        this.setYRot(yaw);
        this.yBodyRot = yaw;
        this.yHeadRot = yaw;
    }

    // ---- 向きを変える ----

    // 方向転換: その場で止まって、turn のアニメ1回(0.8秒)で TURN_DEGREES_PER_ANIM ずつ向きを変える
    private void tickTurn() {
        this.actionTicks++;
        this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
        LivingEntity target = this.getTarget();
        if (this.turnForJump) {
            if (target == null || !target.isAlive()) {
                this.setAction(Action.NONE);
                return;
            }
            this.turnX = target.getX();
            this.turnZ = target.getZ();
        }
        this.faceToward(this.turnX, this.turnZ, TURN_SPEED);
        float done = this.turnForJump ? TURN_DONE_ANGLE : WALK_TURN_DONE_ANGLE;
        if (Math.abs(this.angleToPoint(this.turnX, this.turnZ)) <= done || this.actionTicks >= TURN_MAX_TICKS) {
            if (this.turnForJump && target != null && this.canJumpAt(target)) {
                this.startJump(target);
            } else {
                this.setAction(Action.NONE);
            }
        }
    }

    // ---- ジャンプして踏みつぶす ----

    // 振り払ったあとに跳ぶ相手: ねらっている相手が跳べる距離にいればその相手、いなければ いちばん近いねらえる相手(なければ null = その場で跳ぶ)
    @javax.annotation.Nullable
    private LivingEntity jumpTargetAfterShake() {
        LivingEntity target = this.getTarget();
        if (target != null && target.isAlive() && BulborbEntity.isValidTarget(target)
                && this.distanceToSqr(target) <= JUMP_RANGE * JUMP_RANGE) {
            return target;
        }
        LivingEntity best = null;
        double bestDist = JUMP_RANGE * JUMP_RANGE;
        for (LivingEntity e : this.level().getEntitiesOfClass(LivingEntity.class, this.getBoundingBox().inflate(JUMP_RANGE),
                e -> e != this && BulborbEntity.isValidTarget(e))) {
            double d = this.distanceToSqr(e);
            if (d <= bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    private void startJump(@javax.annotation.Nullable LivingEntity target) {
        this.getNavigation().stop();
        this.setAction(Action.JUMP);
        this.landed = false;
        this.jumpGroundY = this.getY();
        this.jumpStart = this.position();
        this.landTarget = this.clampLanding(target != null ? target.position() : this.position());
    }

    // 着地点は、跳び始めた場所から JUMP_RANGE まで
    private Vec3 clampLanding(Vec3 want) {
        Vec3 d = new Vec3(want.x - this.jumpStart.x, 0.0D, want.z - this.jumpStart.z);
        if (d.length() > JUMP_RANGE) {
            d = d.normalize().scale(JUMP_RANGE);
        }
        return new Vec3(this.jumpStart.x + d.x, this.jumpGroundY, this.jumpStart.z + d.z);
    }

    // アニメ jump_stomp の高さ(px)と同じ線(秒 t)
    private static double jumpHeightPx(double t) {
        double crouch = JUMP_CROUCH_TICK / 20.0D, top = JUMP_TOP_TICK / 20.0D, fall = JUMP_FALL_TICK / 20.0D;
        if (t <= crouch) {
            return 0.0D;   // しゃがむ(体は地面のまま)
        }
        if (t <= top) {
            double k = (t - crouch) / (top - crouch);
            return JUMP_HEIGHT_PX * (1.0D - (1.0D - k) * (1.0D - k));
        }
        if (t <= fall) {
            double k = (t - top) / (fall - top);
            return JUMP_HEIGHT_PX + 2.0D * Math.sin(k * Math.PI);   // 最高点でふわっと止まる
        }
        if (t <= JUMP_LAND_TIME) {
            double k = (t - fall) / (JUMP_LAND_TIME - fall);
            return JUMP_HEIGHT_PX * (1.0D - k * k);                  // だんだん速く落ちる
        }
        return 0.0D;
    }

    private void tickJump() {
        this.actionTicks++;
        int t = this.actionTicks;
        if (t == JUMP_PUFF_TICK) {
            this.playSound(WollyhopSounds.PUFF.get(), PUFF_VOLUME, 1.0F);
        } else if (t == JUMP_DEFLATE_TICK) {
            this.playSound(WollyhopSounds.DEFLATE.get(), PUFF_VOLUME, 1.0F);
        }

        if (this.landed) {
            // 着地したあと: アニメが終わるまで、その場で元の形にもどる
            this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
            if (t >= JUMP_TOTAL_TICKS) {
                this.setAction(Action.NONE);
            }
            return;
        }

        if (t <= JUMP_CROUCH_TICK) {
            this.setDeltaMovement(Vec3.ZERO);
            this.faceToward(this.landTarget.x, this.landTarget.z, JUMP_FACE_SPEED);
            return;
        }

        double sec = t / 20.0D;
        boolean pastLand = sec > JUMP_LAND_TIME;
        Vec3 here = this.position();
        Vec3 flat = new Vec3(this.landTarget.x - here.x, 0.0D, this.landTarget.z - here.z);
        double remain = flat.length();
        double step;
        if (t <= JUMP_TOP_TICK) {
            // 上がる: 跳んだときの相手の位置の真上まで、上がる間に進む
            double total = Math.hypot(this.landTarget.x - this.jumpStart.x, this.landTarget.z - this.jumpStart.z);
            step = total / (JUMP_TOP_TICK - JUMP_CROUCH_TICK);
        } else {
            step = 0.0D;   // 最高点からは位置を固定して、まっすぐ急降下(ユーザーの指定)
        }
        Vec3 horiz = remain < 1.0E-4D ? Vec3.ZERO : flat.scale(Math.min(step, remain) / remain);
        // 飛んでいる間は向きを変えない(ユーザーの指定: 方向転換と移動を一緒にしない)

        if (!pastLand) {
            this.setNoGravity(true);
            this.setDeltaMovement(Vec3.ZERO);
            double wantY = this.jumpGroundY + jumpHeightPx(sec) / 16.0D;
            this.move(MoverType.SELF, new Vec3(horiz.x, wantY - this.getY(), horiz.z));
            this.fallDistance = 0.0F;
            if (t >= JUMP_FALL_TICK && this.onGround()) {
                this.land();   // 地面が高くて、早く着いた
            }
            return;
        }
        // 予定の着地の時間をすぎた: ふつうに落ちて、地面に着いたら着地
        this.setNoGravity(false);
        if (this.onGround()) {
            this.land();
        } else if (t > JUMP_LAND_TIME * 20.0D + JUMP_MAX_FALL_TICKS) {
            this.land();
        } else if (this.getDeltaMovement().y > -0.6D) {
            this.setDeltaMovement(0.0D, -0.6D, 0.0D);
        }
    }

    private void land() {
        this.landed = true;
        this.setNoGravity(false);
        this.fallDistance = 0.0F;
        this.jumpCooldown = JUMP_COOLDOWN;
        // アニメの着地より遅れて着いたときは、ここから元の形にもどる時間をとる
        int landTick = (int) Math.round(JUMP_LAND_TIME * 20.0D);
        if (this.actionTicks > landTick) {
            this.actionTicks = landTick;
        }
        this.stompImpact();
        this.flingLatched();   // 着地の衝撃で、くっついているピクミンも吹き飛ばす(ユーザーの指定)
    }

    // 着地: 体の下とまわりの相手を踏みつぶす
    private void stompImpact() {
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                WollyhopSounds.LAND.get(), SoundSource.HOSTILE, STOMP_VOLUME, 1.0F);
        if (this.level() instanceof ServerLevel level) {
            BlockState ground = level.getBlockState(BlockPos.containing(this.getX(), this.getY() - 0.5D, this.getZ()));
            if (!ground.isAir()) {
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground),
                        this.getX(), this.getY() + 0.1D, this.getZ(), STOMP_DUST, STOMP_RADIUS * 0.5D, 0.1D, STOMP_RADIUS * 0.5D, 0.15D);
            }
            level.sendParticles(ParticleTypes.POOF, this.getX(), this.getY() + 0.2D, this.getZ(), 8, 0.8D, 0.1D, 0.8D, 0.05D);
        }
        AABB box = new AABB(this.getX() - STOMP_RADIUS, this.getY() - 0.5D, this.getZ() - STOMP_RADIUS,
                this.getX() + STOMP_RADIUS, this.getY() + STOMP_HIT_HEIGHT, this.getZ() + STOMP_RADIUS);
        for (LivingEntity e : this.level().getEntitiesOfClass(LivingEntity.class, box, this::canStomp)) {
            double dx = e.getX() - this.getX(), dz = e.getZ() - this.getZ();
            if (dx * dx + dz * dz > (STOMP_RADIUS + e.getBbWidth() * 0.5D) * (STOMP_RADIUS + e.getBbWidth() * 0.5D)) {
                continue;
            }
            if (e instanceof RockPikminEntity rock) {
                rock.bury(this);   // 岩ピクミンはつぶれずに地面に埋まる(芽の見た目。ユーザーの指定)
                continue;
            }
            e.hurt(this.damageSources().mobAttack(this), e instanceof PikminEntity ? PIKMIN_CRUSH_DAMAGE : STOMP_DAMAGE);
        }
    }

    // 踏みつぶしが当たる相手: プレイヤー(クリエイティブ・スペクテイター以外)・オッチン・ピクミン(くっついている子・埋まっている子はのぞく)・見張り砲台
    private boolean canStomp(LivingEntity e) {
        if (e == this || !e.isAlive()) {
            return false;
        }
        if (e instanceof Player player) {
            return !player.isCreative() && !player.isSpectator();
        }
        if (e instanceof PikminEntity pikmin) {
            return pikmin.getLatchTarget() != this && !pikmin.isBuried();
        }
        return e instanceof OatchiEntity || e instanceof SentryTurretEntity;
    }

    // ---- 振り払い ----

    private int countLatched() {
        return this.latchedPikmin().size();
    }

    private List<PikminEntity> latchedPikmin() {
        return this.level().getEntitiesOfClass(PikminEntity.class, this.getBoundingBox().inflate(2.0D),
                p -> p.isAlive() && p.getLatchTarget() == this);
    }

    // ピクミンがたくさんくっついた: 1〜2回じたばた(turn のアニメ)して、向きを変えてから振り払う。
    // じたばた1回ごとに STRUGGLE_WAIT_TICKS 待つ(じたばた → 待つ → じたばた → 待つ → 振り払い)
    private void startStruggle() {
        this.getNavigation().stop();
        this.setAction(Action.STRUGGLE);
        this.playSound(WollyhopSounds.STRUGGLE.get(), VOICE_VOLUME, 0.95F + this.random.nextFloat() * 0.1F);
        this.struggleLeft = STRUGGLE_MIN_TIMES + this.random.nextInt(STRUGGLE_MAX_TIMES - STRUGGLE_MIN_TIMES + 1);
        this.struggleDir = this.random.nextBoolean() ? 1.0F : -1.0F;
    }

    private void tickStruggleWait() {
        this.actionTicks++;
        this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
        if (this.actionTicks >= STRUGGLE_WAIT_TICKS) {
            if (this.struggleLeft > 0) {
                this.setAction(Action.STRUGGLE);
                this.playSound(WollyhopSounds.STRUGGLE.get(), VOICE_VOLUME, 1.0F + this.random.nextFloat() * 0.1F);
            } else {
                this.startShake();
            }
        }
    }

    private void tickStruggle() {
        this.actionTicks++;
        this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
        float yaw = this.getYRot() + STRUGGLE_TURN_SPEED * this.struggleDir;
        this.setYRot(yaw);
        this.yBodyRot = yaw;
        this.yHeadRot = yaw;
        if (this.actionTicks >= TURN_ANIM_TICKS) {
            this.struggleLeft--;
            this.setAction(Action.STRUGGLE_WAIT);
        }
    }

    private void startShake() {
        this.getNavigation().stop();
        this.setAction(Action.SHAKE);
        this.playSound(WollyhopSounds.SHAKE.get(), SHAKE_VOLUME, 1.0F);
    }

    private void tickShake() {
        this.actionTicks++;
        this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
        if (this.actionTicks == SHAKE_FLING_TICK) {
            this.flingCrowd();
        }
        if (this.actionTicks >= SHAKE_TICKS) {
            this.setAction(Action.NONE);
            this.pauseTicks = SHAKE_PAUSE_TICKS;   // 振り払ったあと、1秒止まる
            this.jumpAfterShake = true;            // そのあと跳ぶ
        }
    }

    // くっついているピクミンを、体の真ん中から外へ吹き飛ばして倒す(SHAKE_STAND_UP_TICKS で起き上がって、また戦う)
    // まわりのピクミン(くっついている子・地面にいる子。倒れている・乗っている・投げられて飛んでいる子はのぞく)
    private List<PikminEntity> crowdPikmin() {
        return this.level().getEntitiesOfClass(PikminEntity.class, this.getBoundingBox().inflate(SHAKE_CROWD_RANGE, 1.0D, SHAKE_CROWD_RANGE),
                p -> p.isAlive() && p.getOwnerUUID() != null && !p.isDowned() && !p.isBuried() && !p.isPassenger()
                        && (p.getLatchTarget() == this || p.onGround()));
    }

    // 着地: くっついているピクミンだけ吹き飛ばす(ほかの子は踏みつぶしが当たる)
    private void flingLatched() {
        this.fling(this.latchedPikmin());
    }

    // 振り払い: くっついている子と、まわりの子を吹き飛ばす
    private void flingCrowd() {
        java.util.Set<PikminEntity> set = new java.util.LinkedHashSet<>(this.latchedPikmin());
        set.addAll(this.crowdPikmin());
        this.fling(new java.util.ArrayList<>(set));
    }

    private void fling(List<PikminEntity> list) {
        for (PikminEntity p : list) {
            double dx = p.getX() - this.getX();
            double dz = p.getZ() - this.getZ();
            double dist = Math.sqrt(dx * dx + dz * dz);
            double angle = dist < 0.01D ? this.random.nextDouble() * Math.PI * 2.0D : Math.atan2(dz, dx);
            p.knockDown(SHAKE_STAND_UP_TICKS, this);   // くっつきも、ここではなれる
            p.setDeltaMovement(Math.cos(angle) * SHAKE_FLING_SPEED, SHAKE_FLING_UP, Math.sin(angle) * SHAKE_FLING_SPEED);
            p.hurtMarked = true;
            p.hasImpulse = true;
        }
        if (!list.isEmpty()) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.HOSTILE, 2.0F, 0.7F);
        }
    }

    // ---- 毛づくろい ----

    private void tickGroom() {
        this.actionTicks++;
        this.getNavigation().stop();
        if (this.getTarget() != null || this.actionTicks >= GROOM_TICKS) {
            this.setAction(Action.NONE);
            this.groomCooldown = GROOM_COOLDOWN;
        }
    }

    // 攻撃されたら毛づくろいをやめる(ねらう相手は HurtByTargetGoal が決める)
    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !this.level().isClientSide && this.isAlive() && this.hurtSoundCooldown <= 0) {
            this.hurtSoundCooldown = HURT_SOUND_COOLDOWN;
            this.playSound(WollyhopSounds.HURT.get(), VOICE_VOLUME, 0.95F + this.random.nextFloat() * 0.1F);
        }
        if (hurt && !this.level().isClientSide && this.getAction() == Action.GROOM) {
            this.setAction(Action.NONE);
            this.groomCooldown = GROOM_COOLDOWN;
        }
        return hurt;
    }

    // ---- その他 ----

    // ふつうの足音は鳴らさない(跳ねる足音は FrogMoveControl.tickHop)
    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
    }

    // ダメージの声は hurt で(1秒に1回まで)。マイクラのダメージ音は使わない
    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return null;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return WollyhopSounds.DEATH.get();
    }

    @Override
    protected float getSoundVolume() {
        return VOICE_VOLUME;
    }

    // 自分のジャンプの落下ではダメージを受けない
    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    // 暗い場所を好む性質をなくす(昼の地上にも出られる)
    @Override
    public float getWalkTargetValue(BlockPos pos, LevelReader level) {
        return 0.0F;
    }

    // ---- 相手に近づく(跳べる距離まで。跳ねて歩く) ----

    private static class ApproachGoal extends Goal {
        private final YellowWollyhopEntity frog;
        private int repath = 0;

        ApproachGoal(YellowWollyhopEntity frog) {
            this.frog = frog;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = this.frog.getTarget();
            return t != null && t.isAlive();
        }

        @Override
        public void start() {
            this.repath = 0;
        }

        @Override
        public void stop() {
            this.frog.getNavigation().stop();
        }

        @Override
        public void tick() {
            LivingEntity t = this.frog.getTarget();
            if (t == null) {
                return;
            }
            this.frog.getLookControl().setLookAt(t, 30.0F, 30.0F);
            if (--this.repath <= 0) {
                this.repath = 10;
                this.frog.getNavigation().moveTo(t, CHASE_SPEED_MULT);
            }
        }
    }

    // ---- アニメ ----

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.yellow_wollyhop.idle");
    private static final RawAnimation GROOM = RawAnimation.begin().thenLoop("animation.yellow_wollyhop.idle_groom");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("animation.yellow_wollyhop.walk");
    private static final RawAnimation TURN = RawAnimation.begin().thenLoop("animation.yellow_wollyhop.turn");
    private static final RawAnimation JUMP = RawAnimation.begin().thenPlayAndHold("animation.yellow_wollyhop.jump_stomp");
    private static final RawAnimation SHAKE = RawAnimation.begin().thenPlayAndHold("animation.yellow_wollyhop.shake_off");

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        AnimationController<YellowWollyhopEntity> main = new AnimationController<>(this, "main_controller", 3, state -> switch (this.getAction()) {
            case JUMP -> state.setAndContinue(JUMP);
            case SHAKE -> state.setAndContinue(SHAKE);
            case TURN, STRUGGLE -> state.setAndContinue(TURN);
            case GROOM -> state.setAndContinue(GROOM);
            default -> state.setAndContinue(this.entityData.get(HOPPING) ? WALK : IDLE);
        });
        // 待機のアニメで袋が膨らむとき「ゲコッ」(ユーザーの指定。アニメのファイルの sound_effects "croak" で、画面側で鳴らす)
        main.setSoundKeyframeHandler(event -> {
            if ("croak".equals(event.getKeyframeData().getSound())) {
                this.level().playLocalSound(this.getX(), this.getY(), this.getZ(), WollyhopSounds.CROAK.get(),
                        SoundSource.HOSTILE, VOICE_VOLUME, 0.95F + this.random.nextFloat() * 0.1F, false);
            }
        });
        controllers.add(main);
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
