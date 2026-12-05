package com.pikmin.companions;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.RegistryObject;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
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
import net.minecraft.util.Mth;

// チャッピー。Monster の仲間にしているので、解散中のピクミンが、自動で戦いを挑む
public class BulborbEntity extends Monster implements GeoEntity {

    // ---- 睡眠の設定 ----
    private static final double WAKE_RANGE_PLAYER = 8.0D;    // プレイヤーがこの距離以内に来ると起きる(スニーク中は半分)
    private static final double WAKE_RANGE_FRIEND = 6.0D;    // ピクミン・オッチンがこの距離以内に来ると起きる
    private static final double SLEEP_BLIND_HALF_ANGLE = 90.0D;   // 寝ているとき、真後ろから左右にこの角度までは、気づかない(90 で、後ろ半分)
    private static final double QUIET_RANGE = 16.0D;         // この範囲に誰もいない状態が続くと、眠くなる
    private static final int QUIET_TICKS_TO_SLEEP = 200;     // 眠くなるまでの時間(tick。200 = 10秒)

    // 各段階の長さ(tick)。アニメの長さに合わせてある
    private static final int FALLING_ASLEEP_TICKS = 35;      // 睡眠スタート 1.75秒
    private static final int WAKING_TICKS = 25;              // 起きる 1.25秒

    // 目を閉じる・開けるタイミング(tick)。アニメの目の動きに合わせてある
    private static final int CLOSE_EYES_AT = 25;             // 睡眠スタートの、この時点から目を閉じる
    private static final int OPEN_EYES_AT = 5;               // 起きるの、この時点で目を開ける

    // ---- 攻撃の設定 ----
    private static final double BITE_START_DIST = 3.4D;      // この距離まで近づいたら、攻撃を始める(ブロック)
    private static final double LUNGE_SPEED = 0.45D;         // 飛びかかる速さ(ブロック/tick)
    private static final int ATTACK_TICKS = 10;              // 攻撃(構え→飛びかかり→噛む) 0.5秒
    private static final int LUNGE_START_TICK = 5;           // 飛びかかり始める時点(構えは0.25秒)
    private static final int HIT_TICKS = 25;                 // ヒット(飲み込む) 1.25秒
    private static final int MISS_TICKS = 60;                // ミス(顔から突っ込んで動けない) 3秒
    private static final int ATTACK_COOLDOWN = 20;           // 攻撃が終わってから、次の攻撃までの間(tick)
    private static final int BITE_MAX_TARGETS = 4;           // 1回の噛みつきで、食べる・噛む最大数
    private static final double BITE_REACH_FORWARD = 1.9D;   // 口先までの距離(ブロック)
    private static final double BITE_HALF_WIDTH = 1.5D;      // 噛める範囲の、横の半分の幅(ブロック)
    private static final float MISS_DAMAGE_MULT = 1.5F;      // ミスして動けない間に受けるダメージの倍率(1.0 で、なし)

    // ---- 音の設定 ----
    private static final int SNORE_LOOP_TICKS = 190;         // いびきのくり返し間隔(tick。音の長さ約9.5秒)
    private static final int SNORE_START_DELAY = 70;         // 「眠くなる音」が終わるまで、いびきを待つ時間(tick)
    private static final int STEP_INTERVAL_TICKS = 10;       // 足音の間隔(tick。10 = 0.5秒)
    private static final float VOICE_VOLUME = 1.5F;          // 鳴き声の大きさ(1.0 で16ブロック、1.5 で24ブロックまで届く)
    private static final float SNORE_VOLUME = 1.0F;          // いびきの大きさ
    private static final int DEATH_FALL_DELAY_TICKS = 22;    // 死んでから、倒れ始めるまで(tick。うめき声の間は、立ったまま)
    private static final int DEATH_TOTAL_TICKS = 70;         // 死んでから、体が消えるまで(tick。音の長さに合わせてある)

    // ---- 振り払いの設定 ----
    private static final int SHAKE_MIN_PIKMIN = 5;           // 近くのピクミンが、この数以上で、振り払う
    private static final double SHAKE_RADIUS = 4.0D;         // 「近く」の範囲と、吹き飛ばす範囲(ブロック)
    private static final int SHAKE_TICKS = 40;               // 振り払い 2秒
    private static final int SHAKE_SOUND_TICK = 12;          // 震える音を出す時点
    private static final int SHAKE_FLING_TICK = 20;          // ピクミンを吹き飛ばす時点(1秒)
    private static final int SHAKE_COOLDOWN = 0;           // 振り払いが終わってから、次に出せるまでの時間(0秒)
    private static final double SHAKE_FLING_SPEED = 0.65D;   // 吹き飛ばす強さ(横。大きいほど遠くへ。0.65 で約5ブロック)
    private static final double SHAKE_FLING_UP = 0.5D;       // 吹き飛ばす強さ(上)
    private static final float SHAKE_DAMAGE = 0.0F;          // 吹き飛ばされたピクミンが受けるダメージ(0 で、ダメージなし)
    private static final int SHAKE_STAND_UP_TICKS = 100;     // 吹き飛ばされたピクミンが、自動で起き上がるまでの時間(tick。100 = 5秒)
    private static final int SHAKE_RECOVER_TICKS = 40;       // 振り払いが終わってから、動き出すまでの立ち止まる時間(tick。40 = 2秒)

    // 状態(睡眠も、攻撃も、この番号で管理する)
    public static final int STATE_AWAKE = 0;
    public static final int STATE_FALLING_ASLEEP = 1;
    public static final int STATE_SLEEPING = 2;
    public static final int STATE_WAKING = 3;
    public static final int STATE_ATTACK = 4;
    public static final int STATE_HIT = 5;
    public static final int STATE_MISS = 6;
    public static final int STATE_SHAKE = 7;

    // 状態(画面側にも伝える)。新しく出したときは、眠った状態
    private static final EntityDataAccessor<Integer> SLEEP_STATE =
            SynchedEntityData.defineId(BulborbEntity.class, EntityDataSerializers.INT);

    // いびきの拍(いびきを鳴らすたびに増える。画面側が、はなちょうちんの動きを合わせるのに使う)
    private static final EntityDataAccessor<Integer> SNORE_PULSE =
            SynchedEntityData.defineId(BulborbEntity.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    // いまの状態になってからの経過tick(両側で数える)
    private int stateTicks = 0;

    // 誰もいない状態が続いた時間(tick)
    private int quietTicks = 0;
    private boolean somebodyNearCached = false;

    // 攻撃の間の待ち時間と、攻撃中に向きを固定するための記録
    private int attackCooldown = 0;
    private float lockedYaw = 0.0F;

    private int shakeCooldown = 0;
    private int snoreTimer = 0;      // 次のいびきまでの時間
    private int snoreDelay = 0;      // 眠り始めてから、いびきが始まるまでの待ち時間
    private int lastStepTick = -100; // 最後に足音を鳴らした時刻
    private int snoreClock = -1;     // 最後のいびきの拍からの経過tick(画面側用。-1 は、まだ始まっていない)
    private int deathTicks = 0;      // 死んでからの経過tick
    private int recoverTicks = 0;   // 振り払いのあと、立ち止まっている残りの時間(tick)

    public BulborbEntity(EntityType<? extends BulborbEntity> type, Level level) {
        super(type, level);
        this.xpReward = 10;
    }

    // ★ステータス(あとで調整できる)
    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 80.0D)           // 体力
                .add(Attributes.MOVEMENT_SPEED, 0.22D)       // 歩く速さ
                .add(Attributes.ATTACK_DAMAGE, 6.0D)         // 攻撃力(噛みつき)
                .add(Attributes.FOLLOW_RANGE, 24.0D)         // 敵を見つける範囲
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D); // ノックバックの効きにくさ(1.0 で、ノックバックなし)
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(SLEEP_STATE, STATE_SLEEPING);
        this.entityData.define(SNORE_PULSE, 0);
    }

    public int getSleepState() {
        return this.entityData.get(SLEEP_STATE);
    }

    private void setSleepState(int state) {
        this.entityData.set(SLEEP_STATE, state);
    }

    // 状態が変わったら、経過時間を数え直す(サーバー・クライアント両方)
    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (SLEEP_STATE.equals(key)) {
            this.stateTicks = 0;
            this.snoreClock = -1;
        }
        if (SNORE_PULSE.equals(key)) {
            this.snoreClock = 0;   // いびきの拍が来たので、はなちょうちんの動きを最初に戻す
        }
    }

    // 夜か(ゲーム内の時間。空のないディメンション(ネザー・エンド)や、時間が固定のところは、夜にならない)
    public static boolean isNightTime(Level level) {
        if (!level.dimensionType().hasSkyLight() || level.dimensionType().hasFixedTime()) {
            return false;
        }
        long t = level.getDayTime() % 24000L;
        return t >= 13000L && t < 23000L;
    }

    // 夜用のテクスチャ(目が光る)を使うか
    public boolean isNightLook() {
        return isNightTime(this.level());
    }

    // 目を閉じた絵を使うか(睡眠スタートの後半 〜 睡眠中 〜 起きるの最初)
    public boolean areEyesClosed() {
        int state = this.getSleepState();
        if (state == STATE_SLEEPING) {
            return true;
        }
        if (state == STATE_FALLING_ASLEEP) {
            return this.stateTicks >= CLOSE_EYES_AT;
        }
        if (state == STATE_WAKING) {
            return this.stateTicks < OPEN_EYES_AT;
        }
        return false;
    }

    // 起きている以外の間は、動かない(AIも止まる)
    @Override
    protected boolean isImmobile() {
        return this.getSleepState() != STATE_AWAKE || this.recoverTicks > 0 || super.isImmobile();
    }

    // 襲う相手: プレイヤー(クリエイティブ・スペクテイター以外)、持ち主のいるピクミン、オッチン、見張り砲台(ユーザーの指定)
    public static boolean isValidTarget(LivingEntity e) {
        if (!e.isAlive()) {
            return false;
        }
        if (e instanceof SentryTurretEntity) {
            return true;
        }
        if (e instanceof Player player) {
            return !player.isCreative() && !player.isSpectator();
        }
        if (e instanceof PikminEntity pikmin) {
            return pikmin.getOwnerUUID() != null && !pikmin.isBuried();   // 埋まっている子はねらわない
        }
        return e instanceof OatchiEntity;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new FloatGoal(this));
        this.goalSelector.addGoal(2, new ChaseGoal(this, 1.2D));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8D));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(
                this, LivingEntity.class, 10, true, false, BulborbEntity::isValidTarget));
    }

    // 敵に向かって、歩いて追いかけるGoal(起きている間だけ)
    private static class ChaseGoal extends Goal {
        private final BulborbEntity mob;
        private final double speed;
        private int recalcTimer;

        ChaseGoal(BulborbEntity mob, double speed) {
            this.mob = mob;
            this.speed = speed;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity target = this.mob.getTarget();
            return this.mob.getSleepState() == STATE_AWAKE && target != null && target.isAlive();
        }

        @Override
        public boolean canContinueToUse() {
            return this.canUse();
        }

        @Override
        public void start() {
            this.recalcTimer = 0;
        }

        @Override
        public void stop() {
            this.mob.getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity target = this.mob.getTarget();
            if (target == null) {
                return;
            }
            this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (--this.recalcTimer <= 0 || this.mob.getNavigation().isDone()) {
                this.recalcTimer = 4 + this.mob.getRandom().nextInt(7);
                this.mob.getNavigation().moveTo(target, this.speed);
            }
        }
    }

    // ---- はなちょうちん ----

    // いびきの音(約9.5秒)の中の、3回の呼吸の始まりの時刻(秒)
    private static final float[] SNORE_CYCLE_START = {0.0F, 3.08F, 6.16F};
    private static final float SNORE_LOOP_SECONDS = 9.49F;

    // はなちょうちんの大きさ(0 = なし、1 = いちばん大きい)。寝ている間だけ。画面側が毎フレーム呼ぶ
    public float getSnotBubbleSize(float partialTick) {
        if (this.getSleepState() != STATE_SLEEPING || this.snoreClock < 0) {
            return 0.0F;
        }
        return snotBubbleCurve((this.snoreClock + partialTick) / 20.0F);
    }

    // はなちょうちんの大きさを、いびきの始まりからの時間(秒)で決める(クイーンチャッピーでも使う)
    public static float snotBubbleCurve(float seconds) {
        float t = seconds % SNORE_LOOP_SECONDS;
        int c = t >= SNORE_CYCLE_START[2] ? 2 : (t >= SNORE_CYCLE_START[1] ? 1 : 0);
        float tau = t - SNORE_CYCLE_START[c];

        // 吸う(縮む) → 少し間 → 吐く(ふくらむ) → ふくらんだまま
        float from = (c == 0) ? 0.35F : 1.0F;
        float s;
        if (tau < 1.25F) {
            s = Mth.lerp(smooth(tau / 1.25F), from, 0.35F);
        } else if (tau < 1.33F) {
            s = 0.35F;
        } else if (tau < 2.73F) {
            s = Mth.lerp(smooth((tau - 1.33F) / 1.4F), 0.35F, 1.0F);
        } else {
            s = 1.0F;
        }

        // 3回目は、最後の大きい鼻息で、割れて、小さいところから、また始まる
        if (c == 2) {
            if (tau >= 3.0F) {
                s = Mth.lerp(smooth((tau - 3.0F) / 0.33F), 0.0F, 0.35F);
            } else if (tau >= 2.78F) {
                s = 0.0F;
            }
        }
        return s;
    }

    private static float smooth(float x) {
        x = Mth.clamp(x, 0.0F, 1.0F);
        return x * x * (3.0F - 2.0F * x);
    }

    // ---- 死ぬとき ----

    // 標準の死んだ音は、使わない
    @Override
    @javax.annotation.Nullable
    protected SoundEvent getDeathSound() {
        return null;
    }

    // 死んだ瞬間: いびきなどを止めて、死ぬ音を鳴らす
    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!this.level().isClientSide) {
            this.stopSleepSounds();
            this.playVoice(BulborbSounds.DEATH, VOICE_VOLUME, 1.0F);
        }
    }

    // 死んだあとの動き: うめいている間は立ったまま → 倒れる → 音が終わるまで倒れたまま → 消える
    @Override
    protected void tickDeath() {
        this.deathTicks++;
        if (this.deathTicks <= DEATH_FALL_DELAY_TICKS) {
            return;   // 立ったまま
        }
        if (this.deathTime >= 19 && this.deathTicks < DEATH_TOTAL_TICKS) {
            return;   // 倒れたまま(標準では、ここで消えてしまう)
        }
        super.tickDeath();
    }
    // ---- 音 ----

    private void playVoice(RegistryObject<SoundEvent> sound, float volume, float pitch) {
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                sound.get(), SoundSource.HOSTILE, volume, pitch);
    }

    // 鳴っている「いびき」と「眠くなる音」を、近くのプレイヤーの側で止める
    private void stopSleepSounds() {
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        for (ServerPlayer player : serverLevel.players()) {
            if (player.distanceToSqr(this) <= 64.0D * 64.0D) {
                player.connection.send(new ClientboundStopSoundPacket(
                        BulborbSounds.SNORE.getId(), SoundSource.HOSTILE));
                player.connection.send(new ClientboundStopSoundPacket(
                        BulborbSounds.SLEEPY.getId(), SoundSource.HOSTILE));
            }
        }
    }

    // 標準の足音は使わない(下の tickSteps で、決まった間隔で鳴らす)
    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
    }

    // 起きて歩いている間、決まった間隔で、重い足音を鳴らす
    private void tickSteps() {
        if (this.getSleepState() != STATE_AWAKE || !this.onGround() || this.isInWaterOrBubble()) {
            return;
        }
        Vec3 v = this.getDeltaMovement();
        if (v.x * v.x + v.z * v.z < 0.0004D) {
            return;   // ほぼ止まっている
        }
        if (this.tickCount - this.lastStepTick < STEP_INTERVAL_TICKS) {
            return;
        }
        this.lastStepTick = this.tickCount;
        this.playVoice(BulborbSounds.STEP, VOICE_VOLUME, 0.92F + this.random.nextFloat() * 0.16F);
    }

    // ---- 毎tickの処理(睡眠・起床・攻撃) ----

    @Override
    public void tick() {
        super.tick();
        this.stateTicks++;

        if (this.snoreClock >= 0) {
            this.snoreClock++;
        }

        // 死んでいる間は、攻撃・睡眠などの動きをしない
        if (this.isDeadOrDying()) {
            return;
        }

        if (this.level().isClientSide) {
            return;
        }

        this.tickSteps();

        // 硬直した(紫の一撃・氷で凍る・ヒカリのフラッシュ)ら、振り払いの途中でも、やめる(ピクミンを飛ばさない)
        if (this.getSleepState() == STATE_SHAKE && this.isStunned()) {
            this.setSleepState(STATE_AWAKE);
        }

        switch (this.getSleepState()) {
            case STATE_AWAKE -> this.tickAwake();
            case STATE_FALLING_ASLEEP -> {
                if (isNightTime(this.level())) {
                    this.wakeUp();
                } else if (this.stateTicks >= FALLING_ASLEEP_TICKS) {
                    this.setSleepState(STATE_SLEEPING);
                }
            }
            case STATE_SLEEPING -> {
                // 10tickごとに、まわりを調べる
                if (this.tickCount % 10 == 0 && (isNightTime(this.level()) || this.shouldWakeUp())) {
                    this.wakeUp();
                } else if (this.snoreDelay > 0) {
                    this.snoreDelay--;
                } else if (--this.snoreTimer <= 0) {
                    this.snoreTimer = SNORE_LOOP_TICKS;
                    this.playVoice(BulborbSounds.SNORE, SNORE_VOLUME, 1.0F);
                    this.entityData.set(SNORE_PULSE, this.entityData.get(SNORE_PULSE) + 1);
                }
            }
            case STATE_WAKING -> {
                if (this.stateTicks >= WAKING_TICKS) {
                    this.setSleepState(STATE_AWAKE);
                    this.quietTicks = 0;
                }
            }
            case STATE_ATTACK -> this.tickAttack();
            case STATE_HIT -> {
                this.lockFacing();
                if (this.stateTicks >= HIT_TICKS) {
                    this.endAttack();
                }
            }
            case STATE_SHAKE -> this.tickShake();
            case STATE_MISS -> {
                this.lockFacing();
                if (this.stateTicks >= MISS_TICKS) {
                    this.endAttack();
                }
            }
            default -> { }
        }
    }

    // 起きている間: 敵がいれば噛みつきに行く。誰もいない状態が続いたら、眠くなる
    private void tickAwake() {
        // 硬直している間(紫の一撃・氷で凍る・ヒカリのフラッシュ)は、攻撃も振り払いも始めない
        if (this.isStunned()) {
            this.getNavigation().stop();
            return;
        }
        if (this.attackCooldown > 0) {
            this.attackCooldown--;
        }

        // 振り払いのあと、しばらく立ち止まる(噛みつきも、振り払いも、しない)
        if (this.recoverTicks > 0) {
            this.recoverTicks--;
            this.quietTicks = 0;
            return;
        }

        // 近くにピクミンが多いときは、振り払う(10tickごとに調べる)
        if (this.shakeCooldown > 0) {
            this.shakeCooldown--;
        } else if (this.tickCount % 10 == 0 && this.countPikminNear() >= SHAKE_MIN_PIKMIN) {
            this.quietTicks = 0;
            this.startShake();
            return;
        }

        LivingEntity target = this.getTarget();
        if (target != null && target.isAlive()) {
            this.quietTicks = 0;
            if (this.attackCooldown <= 0 && this.canBite(target)) {
                this.startAttack(target);
            }
            return;
        }

        // 夜は、眠らない
        if (isNightTime(this.level())) {
            this.quietTicks = 0;
            return;
        }

        if (this.tickCount % 10 == 0) {
            this.somebodyNearCached = this.somebodyNear(QUIET_RANGE);
        }
        if (this.somebodyNearCached) {
            this.quietTicks = 0;
            return;
        }
        if (++this.quietTicks >= QUIET_TICKS_TO_SLEEP) {
            this.getNavigation().stop();
            this.setSleepState(STATE_FALLING_ASLEEP);
            this.snoreDelay = SNORE_START_DELAY;
            this.snoreTimer = 0;
            this.playVoice(BulborbSounds.SLEEPY, VOICE_VOLUME, 1.0F);
        }
    }

    // 硬直しているか: 紫ピクミンの頭上の一撃・着地の衝撃波・オッチンの突進(PurpleShockwave.isStunned)、
    // 氷ピクミンで凍る(IceFreeze)、ヒカリピクミンのフラッシュバースト(FlashBurst)
    private boolean isStunned() {
        return PurpleShockwave.isStunned(this) || IceFreeze.isFrozen(this) || FlashBurst.isStunned(this);
    }

    // ---- 攻撃 ----

    // 噛みつきを始められる距離か
    private boolean canBite(LivingEntity target) {
        double dx = target.getX() - this.getX();
        double dz = target.getZ() - this.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        return dist <= BITE_START_DIST + target.getBbWidth() * 0.5D
                && Math.abs(target.getY() - this.getY()) <= 2.0D;
    }

    private void startAttack(LivingEntity target) {
        this.getNavigation().stop();
        double dx = target.getX() - this.getX();
        double dz = target.getZ() - this.getZ();
        this.lockedYaw = (float) (Math.atan2(-dx, dz) * (180.0D / Math.PI));
        this.lockFacing();
        this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
        this.setSleepState(STATE_ATTACK);
        this.playVoice(BulborbSounds.ATTACK, VOICE_VOLUME, 1.0F);
    }

    // 攻撃中・ヒット・ミスの間は、体の向きを動かさない
    private void lockFacing() {
        this.setYRot(this.lockedYaw);
        this.yRotO = this.lockedYaw;
        this.yBodyRot = this.lockedYaw;
        this.yBodyRotO = this.lockedYaw;
        this.yHeadRot = this.lockedYaw;
        this.yHeadRotO = this.lockedYaw;
    }

    private Vec3 forward() {
        return Vec3.directionFromRotation(0.0F, this.lockedYaw);
    }

    // 攻撃: 構え → 飛びかかり → 噛む
    private void tickAttack() {
        this.lockFacing();

        if (this.stateTicks >= LUNGE_START_TICK && this.stateTicks < ATTACK_TICKS) {
            Vec3 dir = this.forward();
            this.setDeltaMovement(dir.x * LUNGE_SPEED, this.getDeltaMovement().y, dir.z * LUNGE_SPEED);
            this.hurtMarked = true;
        }

        if (this.stateTicks >= ATTACK_TICKS) {
            this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
            this.hurtMarked = true;
            this.resolveBite();
        }
    }

    // 口が閉じた瞬間: 口先にいる相手を噛む
    private void resolveBite() {
        Vec3 dir = this.forward();
        double mx = this.getX() + dir.x * BITE_REACH_FORWARD;
        double mz = this.getZ() + dir.z * BITE_REACH_FORWARD;
        AABB box = new AABB(mx - BITE_HALF_WIDTH, this.getY() - 0.2D, mz - BITE_HALF_WIDTH,
                mx + BITE_HALF_WIDTH, this.getY() + 2.0D, mz + BITE_HALF_WIDTH);

        List<LivingEntity> victims = this.level().getEntitiesOfClass(
                LivingEntity.class, box, e -> e != this && isValidTarget(e));
        victims.sort(Comparator.comparingDouble(e -> this.distanceToSqr(e)));

        if (victims.isEmpty()) {
            // ミス: 顔から地面に突っ込む
            this.setSleepState(STATE_MISS);
            this.playVoice(BulborbSounds.MISS, VOICE_VOLUME, 1.0F);
            this.spawnDust(mx, mz);
            return;
        }

        // ヒット: ピクミンは食べられて死に、ほかはダメージ
        int count = 0;
        for (LivingEntity victim : victims) {
            if (count++ >= BITE_MAX_TARGETS) {
                break;
            }
            if (victim instanceof PikminEntity eaten) {
                eaten.markEaten();   // 食べる攻撃(白ピクミンの毒返しが働く)
                victim.hurt(this.damageSources().mobAttack(this), 1000.0F);
                eaten.clearEaten();
            } else {
                victim.hurt(this.damageSources().mobAttack(this),
                        (float) this.getAttributeValue(Attributes.ATTACK_DAMAGE));
            }
        }
        this.setSleepState(STATE_HIT);
        this.playVoice(BulborbSounds.HIT, VOICE_VOLUME, 1.0F);
    }

    private void spawnDust(double x, double z) {
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        BlockState state = serverLevel.getBlockState(BlockPos.containing(x, this.getY() - 0.5D, z));
        if (state.isAir()) {
            return;
        }
        serverLevel.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                x, this.getY() + 0.1D, z, 20, 0.5D, 0.1D, 0.5D, 0.1D);
    }

    private void endAttack() {
        this.setSleepState(STATE_AWAKE);
        this.attackCooldown = ATTACK_COOLDOWN;
        this.quietTicks = 0;
    }

    // ---- 振り払い ----

    // 近くにいる、持ち主のいるピクミンの数(オッチンに乗っているものは数えない)
    private int countPikminNear() {
        return this.level().getEntitiesOfClass(PikminEntity.class,
                this.getBoundingBox().inflate(SHAKE_RADIUS, 1.0D, SHAKE_RADIUS),
                p -> p.isAlive() && p.getOwnerUUID() != null && !p.isPassenger() && !p.isDowned()).size();
    }

    private void startShake() {
        this.getNavigation().stop();
        this.lockedYaw = this.getYRot();
        this.lockFacing();
        this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
        this.setSleepState(STATE_SHAKE);
        this.playVoice(BulborbSounds.SHAKE, VOICE_VOLUME, 1.0F);
    }

    // 振り払い: 震える → ピクミンを吹き飛ばす → 元に戻る
    private void tickShake() {
        this.lockFacing();

        if (this.stateTicks == SHAKE_FLING_TICK) {
            this.flingPikmin();
        }
        if (this.stateTicks >= SHAKE_TICKS) {
            this.setSleepState(STATE_AWAKE);
            this.shakeCooldown = SHAKE_COOLDOWN;
            this.recoverTicks = SHAKE_RECOVER_TICKS;
            this.attackCooldown = ATTACK_COOLDOWN;
            this.quietTicks = 0;
        }
    }

    // まわりのピクミンを、外へ吹き飛ばす
    private void flingPikmin() {
        List<PikminEntity> list = this.level().getEntitiesOfClass(PikminEntity.class,
                this.getBoundingBox().inflate(SHAKE_RADIUS, 1.0D, SHAKE_RADIUS),
                p -> p.isAlive() && p.getOwnerUUID() != null && !p.isPassenger() && !p.isDowned());

        for (PikminEntity pikmin : list) {
            double dx = pikmin.getX() - this.getX();
            double dz = pikmin.getZ() - this.getZ();
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len < 1.0E-3D) {
                double angle = this.random.nextDouble() * Math.PI * 2.0D;
                dx = Math.cos(angle);
                dz = Math.sin(angle);
                len = 1.0D;
            }
            if (SHAKE_DAMAGE > 0.0F) {
                pikmin.hurt(this.damageSources().mobAttack(this), SHAKE_DAMAGE);
                if (!pikmin.isAlive()) {
                    continue;
                }
            }
            pikmin.knockDown(SHAKE_STAND_UP_TICKS, this);
            pikmin.setDeltaMovement(dx / len * SHAKE_FLING_SPEED, SHAKE_FLING_UP, dz / len * SHAKE_FLING_SPEED);
            pikmin.hurtMarked = true;
            pikmin.hasImpulse = true;
        }

        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.HOSTILE, 1.2F, 0.7F);
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.CLOUD,
                    this.getX(), this.getY() + 1.0D, this.getZ(), 20, 1.0D, 0.5D, 1.0D, 0.1D);
        }
    }

    // ---- 睡眠・起床 ----

    // 眠っている間に、起きる理由があるか
    private boolean shouldWakeUp() {
        return this.playerSeenNear(WAKE_RANGE_PLAYER) || this.friendSeenNear(WAKE_RANGE_FRIEND);
    }

    // 寝ているとき、後ろ(死角)に気づかないか。赤いチャッピーは気づかない。
    // テンテンチャッピー(オレンジ)は死角がなく、後ろから近づいても起きる(ユーザーの指定)
    private boolean hasSleepBlindSpot() {
        return this.getType() != Bulborbs.ORANGE_BULBORB.get();
    }

    // 相手が、チャッピーの後ろ(死角)にいるか
    private boolean isInBlindSpot(net.minecraft.world.entity.Entity e) {
        if (!this.hasSleepBlindSpot()) {
            return false;
        }
        double dx = e.getX() - this.getX();
        double dz = e.getZ() - this.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-3D) {
            return false;   // ほぼ真上・真下は、気づく
        }
        Vec3 forward = Vec3.directionFromRotation(0.0F, this.yBodyRot);
        double dot = (forward.x * dx + forward.z * dz) / len;
        return dot < -Math.cos(Math.toRadians(SLEEP_BLIND_HALF_ANGLE));
    }

    // 死角にいないプレイヤーが、range 以内にいるか(スニーク中は半分の距離)
    private boolean playerSeenNear(double range) {
        for (Player player : this.level().players()) {
            if (player.isSpectator() || !player.isAlive() || this.isInBlindSpot(player)) {
                continue;
            }
            double r = player.isShiftKeyDown() ? range * 0.5D : range;
            if (this.distanceToSqr(player) <= r * r) {
                return true;
            }
        }
        return false;
    }

    // 死角にいないピクミン・オッチンが、range 以内にいるか
    private boolean friendSeenNear(double range) {
        AABB box = this.getBoundingBox().inflate(range);
        return !this.level().getEntitiesOfClass(PikminEntity.class, box,
                e -> e.isAlive() && !this.isInBlindSpot(e)).isEmpty()
                || !this.level().getEntitiesOfClass(OatchiEntity.class, box,
                e -> e.isAlive() && !this.isInBlindSpot(e)).isEmpty();
    }

    private void wakeUp() {
        this.setSleepState(STATE_WAKING);
        this.stopSleepSounds();
        this.playVoice(BulborbSounds.WAKE, VOICE_VOLUME, 1.0F);
    }

    // プレイヤーが、range 以内にいるか(sneakHalves が true なら、スニーク中は半分の距離)
    private boolean playerNear(double range, boolean sneakHalves) {
        for (Player player : this.level().players()) {
            if (player.isSpectator() || !player.isAlive()) {
                continue;
            }
            double r = (sneakHalves && player.isShiftKeyDown()) ? range * 0.5D : range;
            if (this.distanceToSqr(player) <= r * r) {
                return true;
            }
        }
        return false;
    }

    // ピクミン・オッチンが、range 以内にいるか
    private boolean friendsNear(double range) {
        AABB box = this.getBoundingBox().inflate(range);
        return !this.level().getEntitiesOfClass(PikminEntity.class, box, e -> e.isAlive()).isEmpty()
                || !this.level().getEntitiesOfClass(OatchiEntity.class, box, e -> e.isAlive()).isEmpty();
    }

    private boolean somebodyNear(double range) {
        return this.playerNear(range, false) || this.friendsNear(range);
    }

    // ほかの生き物に、体で押されない(近づいても、動かない)
    @Override
    public boolean isPushable() {
        return false;
    }

    // モンスターの「暗い場所を好む」性質を、なくす(昼の地上にも、出られる。歩き回る場所の好みも、なくなる)
    @Override
    public float getWalkTargetValue(BlockPos pos, LevelReader level) {
        return 0.0F;
    }

    // 眠っている間は、遠く離れても、消えない(見つける前に消えてしまわないように)
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return this.getSleepState() != STATE_SLEEPING;
    }

    // ダメージを受けたら、眠っていても起きる。ミスして動けない間は、ダメージが大きくなる
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.getSleepState() == STATE_MISS) {
            amount *= MISS_DAMAGE_MULT;
        }
        boolean hurt = super.hurt(source, amount);
        if (hurt && !this.level().isClientSide && this.isAlive()) {
            int state = this.getSleepState();
            if (state == STATE_SLEEPING || state == STATE_FALLING_ASLEEP) {
                this.wakeUp();
            }
        }
        return hurt;
    }

    // 保存: 途中の状態は、安定した状態に直して保存する
    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        int state = this.getSleepState();
        if (state == STATE_FALLING_ASLEEP) {
            state = STATE_SLEEPING;
        } else if (state != STATE_SLEEPING) {
            state = STATE_AWAKE;
        }
        tag.putInt("BulborbSleep", state);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // 古いデータ(この項目がない)は、眠った状態のまま
        if (tag.contains("BulborbSleep")) {
            this.setSleepState(tag.getInt("BulborbSleep"));
        }
    }

    // ---- アニメ ----

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        RawAnimation walk = RawAnimation.begin().thenLoop("animation.bulborb.walk");
        RawAnimation idle = RawAnimation.begin().thenLoop("animation.bulborb.idle");
        RawAnimation sleepStart = RawAnimation.begin().thenPlayAndHold("animation.bulborb.sleep_start");
        RawAnimation sleep = RawAnimation.begin().thenLoop("animation.bulborb.sleep");
        RawAnimation wakeUp = RawAnimation.begin().thenPlay("animation.bulborb.wake_up");
        RawAnimation attack = RawAnimation.begin().thenPlayAndHold("animation.bulborb.attack");
        RawAnimation attackHit = RawAnimation.begin().thenPlay("animation.bulborb.attack_hit");
        RawAnimation attackMiss = RawAnimation.begin().thenPlay("animation.bulborb.attack_miss");
        RawAnimation shakeOff = RawAnimation.begin().thenPlay("animation.bulborb.shake_off");

        controllers.add(new AnimationController<>(this, "move_controller", 3, state -> {
            switch (this.getSleepState()) {
                case STATE_FALLING_ASLEEP:
                    return state.setAndContinue(sleepStart);
                case STATE_SLEEPING:
                    return state.setAndContinue(sleep);
                case STATE_WAKING:
                    return state.setAndContinue(wakeUp);
                case STATE_ATTACK:
                    return state.setAndContinue(attack);
                case STATE_HIT:
                    return state.setAndContinue(attackHit);
                case STATE_MISS:
                    return state.setAndContinue(attackMiss);
                case STATE_SHAKE:
                    return state.setAndContinue(shakeOff);
                default:
                    return state.isMoving() ? state.setAndContinue(walk) : state.setAndContinue(idle);
            }
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}