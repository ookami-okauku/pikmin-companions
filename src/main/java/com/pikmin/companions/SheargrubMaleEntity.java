package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.Difficulty;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;
import java.util.List;

// ウジンコ♂。普段は地面の下にいて、近くに誰かが来ると出てくる。
// ピクミンをハサミで挟んで、5秒後に食べる(倒すと放す)
public class SheargrubMaleEntity extends Monster implements GeoEntity {

    // ---- 状態 ----
    public static final int STATE_UNDERGROUND = 0; // 地面の下(見えない)
    public static final int STATE_RUMBLE = 1;      // 地面が揺れる
    public static final int STATE_EMERGE = 2;      // 掘って出てくる
    public static final int STATE_ACTIVE = 3;      // 地上で活動
    public static final int STATE_BURROW = 4;      // 地面に潜る

    // ★調整できる数字(tick。20tick = 1秒)
    private static final double TRIGGER_RANGE = 6.0D;      // 出てくる距離(ブロック)
    private static final int RUMBLE_TICKS = 10;            // 揺れる時間
    private static final int EMERGE_TICKS = 30;            // 出てくる時間
    private static final int BURROW_TICKS = 30;            // 潜る時間
    private static final int BURROW_WAIT_TICKS = 100;      // 誰もいなくなってから潜るまで(5秒)
    private static final int CHECK_INTERVAL = 10;          // 近くに誰かいるか調べる間隔

    // ★かみつき
    private static final int ATTACK_TOTAL_TICKS = 20;      // かみつきの長さ(アニメ1秒に合わせている)
    private static final int ATTACK_HIT_TICK = 10;         // かみつきが当たる瞬間(0.5秒)
    private static final int ATTACK_COOLDOWN_TICKS = 20;   // かみついたあと、次までの間隔
    private static final double ATTACK_START_DISTANCE = 1.4D; // かみつきを始める距離
    private static final int EAT_TICKS = 100;              // 挟んでから、食べて死ぬまで(5秒)
    private static final int EAT_ANIM_TICKS = 40;          // 食べるアニメの長さ(2秒)
    private static final int EAT_KILL_TICK = 33;           // 食べるアニメの中で、ピクミンが死ぬ瞬間(1.625秒)
    private static final double HOLD_DISTANCE = 0.7D;      // 挟んだピクミンの、前に出す距離
    private static final double HOLD_HEIGHT = 0.15D;       // 挟んだピクミンの、高さ

    // ★音の大きさ(1.0 が普通)
    private static final float EMERGE_VOLUME = 1.0F;       // 出る
    private static final float BURROW_VOLUME = 0.8F;       // 潜る
    private static final float BITE_VOLUME = 1.0F;         // 噛む
    private static final float EAT_VOLUME = 1.0F;          // 食べる
    private static final float STEP_VOLUME = 0.25F;        // 歩く
    private static final float GRABBED_VOICE_VOLUME = 1.0F; // ピクミンが挟まれたときの、ピクミンの声
    private static final int EMERGE_SOUND_TICK = 6;        // 出る音を鳴らす瞬間(土を突き破るところ)
    private static final int BURROW_SOUND_TICK = 4;        // 潜る音を鳴らす瞬間

    private static final EntityDataAccessor<Integer> STATE =
            SynchedEntityData.defineId(SheargrubMaleEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> ATTACKING =
            SynchedEntityData.defineId(SheargrubMaleEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> EATING =
            SynchedEntityData.defineId(SheargrubMaleEntity.class, EntityDataSerializers.BOOLEAN);

    private int stateTicks = 0;      // 今の状態になってからの時間
    private int noNearTicks = 0;     // 近くに誰もいない時間
    private int attackTicks = 0;     // かみつき中の時間
    private int attackCooldown = 0;  // 次のかみつきまでの時間
    private PikminEntity heldPikmin = null; // 挟んでいるピクミン
    private int heldTicks = 0;       // 挟んでからの時間
    private int eatTicks = 0;        // 食べるアニメが始まってからの時間

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public SheargrubMaleEntity(EntityType<? extends SheargrubMaleEntity> type, Level level) {
        super(type, level);
        this.xpReward = 3;
    }

    // ★ステータス(あとで調整できる)
    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 10.0D)       // 体力
                .add(Attributes.MOVEMENT_SPEED, 0.23D)   // 歩く速さ
                .add(Attributes.ATTACK_DAMAGE, 2.0D)     // 攻撃力
                .add(Attributes.FOLLOW_RANGE, 16.0D);    // 敵を見つける範囲
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(STATE, STATE_UNDERGROUND);
        this.entityData.define(ATTACKING, false);
        this.entityData.define(EATING, false);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new FloatGoal(this));
        this.goalSelector.addGoal(2, new ClampAttackGoal(this));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8D));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 6.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));

        // 襲う相手: プレイヤーと、ピクミン(挟まれているピクミンは除く)と、オッチン
        // (数字が小さいほど優先: プレイヤー → ピクミン → オッチン)
        // オッチンは挟めないので、プレイヤーと同じように噛んでダメージを与える
        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, true));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, PikminEntity.class,
                10, true, false, e -> !e.isPassenger()));
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, OatchiEntity.class, true));
    }

    // モンスターの「暗い場所を好む」性質を、なくす(明るさに関係なく、歩き回れる)
    @Override
    public float getWalkTargetValue(BlockPos pos, LevelReader level) {
        return 0.0F;
    }

    // 自然に出現できる場所: 明るさ・時間は関係なし。足元が、普通にモンスターが立てるブロックで、
    // 平和な難易度ではない
    public static boolean checkSpawnRules(EntityType<SheargrubMaleEntity> type, ServerLevelAccessor level,
                                          MobSpawnType spawnType, BlockPos pos, RandomSource random) {
        return level.getDifficulty() != Difficulty.PEACEFUL
                && Mob.checkMobSpawnRules(type, level, spawnType, pos, random);
    }

    // 1回の出現で、最大5匹の群れ(これがないと、4匹までになる)
    @Override
    public int getMaxSpawnClusterSize() {
        return 5;
    }

    // ---- 状態の管理 ----

    public int getState() {
        return this.entityData.get(STATE);
    }

    private void setState(int state) {
        this.entityData.set(STATE, state);
        this.stateTicks = 0;
        this.noNearTicks = 0;
        endAttack();
    }

    public boolean isAttacking() {
        return this.entityData.get(ATTACKING);
    }

    public boolean isEating() {
        return this.entityData.get(EATING);
    }

    // 地面の下にいる間(揺れている間も含む)は、触れない・狙われない
    public boolean isUntouchable() {
        int s = getState();
        return s == STATE_UNDERGROUND || s == STATE_RUMBLE;
    }

    // 地面の下から出てきて、歩き回れる状態か
    public boolean isActive() {
        return getState() == STATE_ACTIVE;
    }

    // 潜ってよい状態か(ピクミンを挟んでいる間は潜らない)
    protected boolean canBurrow() {
        return this.heldPikmin == null;
    }

    // 出てくるきっかけになる相手か(プレイヤー・ピクミン・オッチン)
    private boolean isTrigger(LivingEntity e) {
        if (!e.isAlive()) return false;
        if (e instanceof Player p) return !p.isSpectator();
        return e instanceof PikminEntity || e instanceof OatchiEntity;
    }

    private boolean someoneNear() {
        List<LivingEntity> list = this.level().getEntitiesOfClass(LivingEntity.class,
                this.getBoundingBox().inflate(TRIGGER_RANGE),
                e -> e != this && isTrigger(e) && e.distanceToSqr(this) <= TRIGGER_RANGE * TRIGGER_RANGE);
        return !list.isEmpty();
    }

    // ★水の中にいる間のダメージ(ユーザーの指定): この間かく(tick。20 = 1秒)ごとに、このダメージ
    private static final int WATER_DAMAGE_INTERVAL = 20;
    private static final float WATER_DAMAGE = 1.0F;
    private int waterTicks = 0;

    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide) {
            tickHeld();
            tickState();
            tickWaterDamage();
        }
    }

    // 水の中にいる間、少しずつダメージを受ける(♀も同じ)
    private void tickWaterDamage() {
        if (!this.isAlive() || !this.isInWater()) {
            this.waterTicks = 0;
            return;
        }
        if (++this.waterTicks >= WATER_DAMAGE_INTERVAL) {
            this.waterTicks = 0;
            this.hurt(this.damageSources().drown(), WATER_DAMAGE);
        }
    }

    private void tickState() {
        this.stateTicks++;
        if (this.attackCooldown > 0) this.attackCooldown--;

        switch (getState()) {
            case STATE_UNDERGROUND -> {
                if (this.stateTicks % CHECK_INTERVAL == 0 && someoneNear()) {
                    setState(STATE_RUMBLE);
                    digEffects(true);
                }
            }
            case STATE_RUMBLE -> {
                if (this.stateTicks % 3 == 0) digParticles(2);
                if (this.stateTicks % 5 == 0) digEffects(true);
                if (this.stateTicks >= RUMBLE_TICKS) {
                    setState(STATE_EMERGE);
                }
            }
            case STATE_EMERGE -> {
                // 地面を突き破るあたり(0.25〜0.7秒)で、土を飛ばす
                if (this.stateTicks >= 5 && this.stateTicks <= 14 && this.stateTicks % 2 == 0) {
                    digParticles(6);
                }
                if (this.stateTicks == 6) digEffects(false);
                if (this.stateTicks == EMERGE_SOUND_TICK) {
                    this.playSound(SheargrubSounds.EMERGE.get(), EMERGE_VOLUME, randomPitch());
                }
                if (this.stateTicks >= EMERGE_TICKS) {
                    setState(STATE_ACTIVE);
                }
            }
            case STATE_ACTIVE -> {
                tickAttack();
                tickEat();
                if (this.tickCount % CHECK_INTERVAL == 0) {
                    if (someoneNear()) {
                        this.noNearTicks = 0;
                    } else {
                        this.noNearTicks += CHECK_INTERVAL;
                    }
                }
                if (this.noNearTicks >= BURROW_WAIT_TICKS && canBurrow()) {
                    this.getNavigation().stop();
                    setState(STATE_BURROW);
                }
            }
            case STATE_BURROW -> {
                if (this.stateTicks <= 18 && this.stateTicks % 2 == 0) digParticles(5);
                if (this.stateTicks == 4) digEffects(false);
                if (this.stateTicks == BURROW_SOUND_TICK) {
                    this.playSound(SheargrubSounds.BURROW.get(), BURROW_VOLUME, randomPitch());
                }
                if (this.stateTicks >= BURROW_TICKS) {
                    setState(STATE_UNDERGROUND);
                }
            }
            default -> setState(STATE_UNDERGROUND);
        }
    }

    // ---- かみつき ----

    // かみつきを始める(ClampAttackGoal から呼ばれる)
    private void startAttack() {
        this.attackTicks = 0;
        this.entityData.set(ATTACKING, true);
    }

    private void endAttack() {
        this.attackTicks = 0;
        if (this.entityData.get(ATTACKING)) {
            this.entityData.set(ATTACKING, false);
            this.attackCooldown = ATTACK_COOLDOWN_TICKS;
        }
    }

    private void tickAttack() {
        if (!isAttacking()) return;
        this.attackTicks++;
        this.getNavigation().stop();

        if (this.attackTicks == ATTACK_HIT_TICK) {
            doBite();
        }
        if (this.attackTicks >= ATTACK_TOTAL_TICKS) {
            endAttack();
        }
    }

    // かみつきが当たる瞬間
    private void doBite() {
        LivingEntity target = this.getTarget();
        if (target == null || !target.isAlive()) return;
        // ハサミの届く範囲に、相手がいるか
        if (!this.getBoundingBox().inflate(1.0D, 0.3D, 1.0D).intersects(target.getBoundingBox())) return;

        this.playSound(SheargrubSounds.BITE.get(), BITE_VOLUME, randomPitch());

        if (target instanceof PikminEntity pikmin) {
            if (this.heldPikmin == null && !pikmin.isPassenger()) {
                grab(pikmin);
            }
        } else {
            target.hurt(this.damageSources().mobAttack(this),
                    (float) this.getAttributeValue(Attributes.ATTACK_DAMAGE));
        }
    }

    // ---- ピクミンを挟む・食べる・放す ----

    private void grab(PikminEntity pikmin) {
        pikmin.setTarget(null);
        pikmin.getNavigation().stop();
        pikmin.setNoAi(true); // 挟まれている間は、勝手に動かない
        if (pikmin.startRiding(this, true)) {
            this.heldPikmin = pikmin;
            this.heldTicks = 0;
            this.setTarget(null);
            // 挟まれたピクミンの、ダメージの声(色ごとの音)。パニック中は、パニックの声だけにする
            if (!pikmin.isPanicking()) {
                pikmin.playSound(PikminSounds.DAMAGE.get(pikmin.getPikminColor()).get(),
                        GRABBED_VOICE_VOLUME, 1.0F);
            }
        } else {
            pikmin.setNoAi(false);
        }
    }

    // 挟んでいる間の処理(5秒たったら、食べる)
    private void tickHeld() {
        // セーブから読み込んだあとなど、挟んでいる記録がないのに乗っているピクミンは放す
        for (Entity passenger : this.getPassengers()) {
            if (passenger instanceof PikminEntity p && p != this.heldPikmin) {
                releasePikmin(p);
            }
        }

        if (this.heldPikmin == null) return;
        PikminEntity p = this.heldPikmin;

        // 挟んでいるピクミンが、いなくなったり、放れたりしたとき
        if (!p.isAlive() || p.getVehicle() != this) {
            if (p.isAlive()) releasePikmin(p);
            this.heldPikmin = null;
            endEat();
            return;
        }

        // 食べるアニメは、ピクミンが死ぬ瞬間(EAT_KILL_TICK)が、挟んでから5秒になるように始める
        this.heldTicks++;
        if (this.heldTicks >= EAT_TICKS - EAT_KILL_TICK && !isEating()) {
            startEat();
        }
    }

    private void startEat() {
        this.eatTicks = 0;
        this.entityData.set(EATING, true);
        this.getNavigation().stop();
    }

    private void endEat() {
        this.eatTicks = 0;
        if (isEating()) {
            this.entityData.set(EATING, false);
        }
    }

    // 食べるアニメの間の処理(アニメの中で、ピクミンが死ぬ)
    private void tickEat() {
        if (!isEating()) return;
        this.eatTicks++;
        this.getNavigation().stop();

        if (this.eatTicks == EAT_KILL_TICK && this.heldPikmin != null) {
            eat(this.heldPikmin);
        }
        if (this.eatTicks >= EAT_ANIM_TICKS) {
            endEat();
        }
    }

    private void eat(PikminEntity p) {
        this.heldPikmin = null;
        releasePikmin(p);
        this.playSound(SheargrubSounds.EAT.get(), EAT_VOLUME, randomPitch());
        // 食べられて、死ぬ。「ウジンコ♂に倒された」ことが分かる倒し方にする
        // (白ピクミンの、倒した敵に毒とダメージを返す効果が働くように)
        p.invulnerableTime = 0;
        p.markEaten();   // 食べる攻撃(白ピクミンの毒返しは、食べられたときだけ)
        p.hurt(this.damageSources().mobAttack(this), Float.MAX_VALUE);
        if (p.isAlive()) {
            p.kill(); // 念のため(それでも死ななかったとき。この倒し方では毒返しは働かない)
        }
        p.clearEaten();
    }

    private void releasePikmin(PikminEntity p) {
        p.stopRiding();
        p.setNoAi(false);
    }

    // 倒されたとき・いなくなるときは、挟んでいるピクミンを放す
    private void releaseHeld() {
        if (this.level().isClientSide) return;
        endEat();
        for (Entity passenger : this.getPassengers()) {
            if (passenger instanceof PikminEntity p) {
                releasePikmin(p);
            }
        }
        this.heldPikmin = null;
    }

    @Override
    public void die(DamageSource source) {
        releaseHeld();
        super.die(source);
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        if (reason.shouldDestroy()) {
            releaseHeld();
        }
        super.remove(reason);
    }

    // 挟んだピクミンを、ウジンコ♂の前(ハサミの位置)に置く
    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction move) {
        if (!this.hasPassenger(passenger)) return;
        Vec3 forward = Vec3.directionFromRotation(0.0F, this.yBodyRot);
        move.accept(passenger,
                this.getX() + forward.x * HOLD_DISTANCE,
                this.getY() + HOLD_HEIGHT,
                this.getZ() + forward.z * HOLD_DISTANCE);
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return this.getPassengers().isEmpty() && passenger instanceof PikminEntity;
    }

    // ---- 鳴き声・足音 ----

    // 毎回すこしだけ高さを変えて、同じ音に聞こえにくくする
    private float randomPitch() {
        return 0.92F + this.random.nextFloat() * 0.16F;
    }

    // ダメージを受けたときは、マイクラの普通のダメージ音(ウジンコの鳴き声は出さない)
    // 倒されたときは、音なし(null = 音なし)
    // ※鳴き声に戻したくなったら、SheargrubSounds.HURT / DEATH を返す(音ファイルは残してある)
    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return net.minecraft.sounds.SoundEvents.HOSTILE_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return null;
    }

    // 歩く音(地面の下にいる間は鳴らさない)
    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        if (!isActive()) return;
        this.playSound(SheargrubSounds.STEP.get(), STEP_VOLUME, randomPitch());
    }

    // ---- 掘る演出 ----

    // 足元のブロックの、土のつぶ
    private void digParticles(int count) {
        if (!(this.level() instanceof ServerLevel server)) return;
        BlockState below = this.getBlockStateOn();
        if (below.isAir()) return;
        server.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, below),
                this.getX(), this.getY() + 0.1D, this.getZ(),
                count, 0.3D, 0.1D, 0.3D, 0.05D);
    }

    // 足元のブロックの音(揺れるときは小さな音、掘るときは壊れる音)
    private void digEffects(boolean small) {
        BlockState below = this.getBlockStateOn();
        if (below.isAir()) return;
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                small ? below.getSoundType().getHitSound() : below.getSoundType().getBreakSound(),
                SoundSource.HOSTILE, small ? 0.5F : 0.8F, 0.7F);
        digParticles(small ? 3 : 8);
    }

    // ---- 地面の下にいる間の性質 ----

    // 地面の下では、攻撃されない・ピクミンの攻撃対象にもならない
    @Override
    public boolean isInvulnerable() {
        return isUntouchable() || super.isInvulnerable();
    }

    // 地面の下では、殴ろうとしても、当たらない
    @Override
    public boolean isPickable() {
        return !isUntouchable() && super.isPickable();
    }

    // 出てくるまで・潜るときは、押されない
    @Override
    public boolean isPushable() {
        return isActive() && super.isPushable();
    }

    // 歩き回れるのは、地上で活動している間だけ(それ以外は、AIが止まる)
    @Override
    protected boolean isImmobile() {
        return !isActive() || isEating() || super.isImmobile();
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
    }

    // セーブから読み込んだときは、必ず地面の下から始める
    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.entityData.set(STATE, STATE_UNDERGROUND);
    }

    // ---- 攻撃の行動(近づいて、かみつく) ----

    private static class ClampAttackGoal extends Goal {
        private final SheargrubMaleEntity mob;

        ClampAttackGoal(SheargrubMaleEntity mob) {
            this.mob = mob;
            this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity target = mob.getTarget();
            return target != null && target.isAlive() && mob.isActive() && mob.heldPikmin == null;
        }

        @Override
        public boolean canContinueToUse() {
            return canUse() || mob.isAttacking();
        }

        @Override
        public void stop() {
            mob.getNavigation().stop();
        }

        @Override
        public void tick() {
            LivingEntity target = mob.getTarget();
            if (target == null) return;
            mob.getLookControl().setLookAt(target, 30.0F, 30.0F);

            // かみつき中は、その場から動かない
            if (mob.isAttacking()) {
                mob.getNavigation().stop();
                return;
            }

            double dist = mob.distanceTo(target);
            if (dist <= ATTACK_START_DISTANCE) {
                mob.getNavigation().stop();
                if (mob.attackCooldown <= 0) {
                    mob.startAttack();
                }
            } else {
                mob.getNavigation().moveTo(target, 1.0D);
            }
        }
    }

    // ---- アニメ ----

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        RawAnimation underground = RawAnimation.begin().thenLoop("animation.sheargrub_male.underground");
        RawAnimation rumble = RawAnimation.begin().thenLoop("animation.sheargrub_male.rumble");
        RawAnimation emerge = RawAnimation.begin().thenPlayAndHold("animation.sheargrub_male.emerge");
        RawAnimation burrow = RawAnimation.begin().thenPlayAndHold("animation.sheargrub_male.burrow");
        RawAnimation attack = RawAnimation.begin().thenPlayAndHold("animation.sheargrub_male.attack");
        RawAnimation eat = RawAnimation.begin().thenPlayAndHold("animation.sheargrub_male.eat");
        RawAnimation walk = RawAnimation.begin().thenLoop("animation.sheargrub_male.walk");
        RawAnimation idle = RawAnimation.begin().thenLoop("animation.sheargrub_male.idle");

        // 切り替わるときの補間は0(ぐるっと回る見た目の崩れを防ぐ)
        controllers.add(new AnimationController<>(this, "move_controller", 0, state -> {
            SheargrubMaleEntity e = state.getAnimatable();
            return switch (e.getState()) {
                case STATE_UNDERGROUND -> state.setAndContinue(underground);
                case STATE_RUMBLE -> state.setAndContinue(rumble);
                case STATE_EMERGE -> state.setAndContinue(emerge);
                case STATE_BURROW -> state.setAndContinue(burrow);
                default -> {
                    if (e.isEating()) yield state.setAndContinue(eat);
                    if (e.isAttacking()) yield state.setAndContinue(attack);
                    yield state.isMoving() ? state.setAndContinue(walk) : state.setAndContinue(idle);
                }
            };
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}