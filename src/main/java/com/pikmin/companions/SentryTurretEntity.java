package com.pikmin.companions;

import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

// 見張り砲台(砲撃の証をビーグル号に渡すと交換できる。モデル・絵・アニメはユーザーの依頼で作った sentry_turret)。
// 置くと動かない。まわりの敵を自動で撃つ(ねらう相手はピクミンと同じ: 敵 + 置いた人の設定で中立・友好mob。PikminSettings.isTargetFor)。
// 弾は無限。体力があり、敵に攻撃されると壊れる(アイテムは残らない)。撃たれた敵は、砲台に向かってくる(マイクラのしくみ)。
// 置いた人(とクリエイティブ)が殴ると、アイテムに戻る。ほかのプレイヤーは壊せない
public class SentryTurretEntity extends Mob implements GeoEntity {

    // ---- ★ステータス(ユーザーの指定: 弾は無限、少し弱め) ----
    public static final double MAX_HEALTH = 20.0D;             // 体力(ユーザーの指定で40 → 20。ボス戦で強すぎたので)
    public static final float WIDTH = 0.8F;
    public static final float HEIGHT = 1.0F;
    private static final double RANGE = 16.0D;                 // ねらう半径(ブロック)
    private static final int FIRE_INTERVAL = 10;               // 撃つ間かく(tick。10 = 0.5秒)
    private static final int SEARCH_INTERVAL = 10;             // ねらう相手を探し直す間かく(tick)
    private static final float TURN_SPEED = 12.0F * Mth.DEG_TO_RAD;    // 頭を回す速さ(1tick に12度)
    private static final float FIRE_ANGLE = 6.0F * Mth.DEG_TO_RAD;     // ねらいがこれ以内に合ったら撃つ
    private static final float MIN_PITCH = -35.0F * Mth.DEG_TO_RAD;    // 下に向けられる限り
    private static final float MAX_PITCH = 60.0F * Mth.DEG_TO_RAD;     // 上に向けられる限り
    private static final double BULLET_SPEED = 1.5D;           // 弾の速さ(ブロック/tick)
    // 砲身の回る中心(モデルの y11)と、そこから銃口の先まで(モデルの 14px)
    private static final double GUN_HEIGHT = 11.0D / 16.0D;
    private static final double MUZZLE_LENGTH = 14.0D / 16.0D;
    private static final int DEPLOY_TICKS = 12;                // 置いてから撃ち始めるまで(deploy のアニメ 0.6秒)
    // 相手がいないとき: 頭を左右にゆっくり見回す
    private static final float SCAN_ANGLE = 45.0F * Mth.DEG_TO_RAD;
    private static final float SCAN_SPEED = 0.03F;             // 見回す速さ(1tick に進む位相、ラジアン)
    // 音
    private static final float SHOT_VOLUME = 0.6F;
    private static final float SHOT_PITCH = 1.7F;
    // ★ヒビ(ユーザーの指定): 体力の割合がこれより下で、ヒビの絵が1・2・3段階(textures/entity/sentry_turret_damage1〜3.png)
    private static final float[] CRACK_RATIOS = {0.75F, 0.5F, 0.25F};
    // ★こわれかけ(ヒビ3段階目)のとき: 黒い煙と火花を出す間かく(tick)
    private static final int SMOKE_INTERVAL = 4;
    private static final int SPARK_INTERVAL = 15;
    // ★まわりの敵を、砲台へ引きつける(ユーザーの指定: まわりの mob は砲台を優先してねらう)
    public static final double LURE_RANGE = 16.0D;             // 引きつける半径(ブロック。見えている敵だけ)
    private static final int LURE_INTERVAL = 20;               // 引きつけ直す間かく(tick。20 = 1秒)

    private static final EntityDataAccessor<Float> AIM_YAW =
            SynchedEntityData.defineId(SentryTurretEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> AIM_PITCH =
            SynchedEntityData.defineId(SentryTurretEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DEPLOYED =
            SynchedEntityData.defineId(SentryTurretEntity.class, EntityDataSerializers.BOOLEAN);
    // 置いたときの向き(土台の向き。変えない)。画面側にも伝える(伝えないと、画面側では向き0のまま描かれて、頭が逆を向いて見えた)
    private static final EntityDataAccessor<Float> PLACED_YAW =
            SynchedEntityData.defineId(SentryTurretEntity.class, EntityDataSerializers.FLOAT);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private UUID ownerId;
    private int age = 0;                 // 置いてからの経過tick(サーバー側)
    private int fireCooldown = 0;
    @Nullable
    private LivingEntity target;
    private float scanPhase = 0.0F;
    // 画面側: 頭の向き(前の tick と、いまの tick)
    private float aimYawO, aimYawC, aimPitchO, aimPitchC;

    public SentryTurretEntity(EntityType<? extends SentryTurretEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, MAX_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(AIM_YAW, 0.0F);
        this.entityData.define(AIM_PITCH, 0.0F);
        this.entityData.define(DEPLOYED, false);
        this.entityData.define(PLACED_YAW, 0.0F);
    }

    // 置くとき(SentryTurretItem): 置いた人と向き
    public void setup(Player owner, float yaw) {
        this.ownerId = owner.getUUID();
        this.entityData.set(PLACED_YAW, yaw);
        this.lockRotation();
    }

    @Nullable
    public Player getOwner() {
        return this.ownerId == null ? null : this.level().getPlayerByUUID(this.ownerId);
    }

    public boolean isDeployed() {
        return this.entityData.get(DEPLOYED);
    }

    @Override
    protected void registerGoals() {
    }

    // ---- 動かない ----

    private float placedYaw() {
        return this.entityData.get(PLACED_YAW);
    }

    private void lockRotation() {
        float yaw = this.placedYaw();
        this.setYRot(yaw);
        this.yRotO = yaw;
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
        this.yHeadRot = yaw;
        this.yHeadRotO = yaw;
        this.setXRot(0.0F);
    }

    @Override
    protected float tickHeadTurn(float yaw, float amount) {
        this.lockRotation();
        return amount;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(Entity entity) {
    }

    @Override
    public void push(double x, double y, double z) {
    }

    @Override
    public void knockback(double strength, double x, double z) {
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected float getStandingEyeHeight(Pose pose, EntityDimensions dimensions) {
        return (float) GUN_HEIGHT;
    }

    @Override
    public void travel(Vec3 input) {
        Vec3 v = this.getDeltaMovement();
        this.setDeltaMovement(0.0D, v.y, 0.0D);   // 横に動かない(落ちるのはふつうどおり)
        super.travel(Vec3.ZERO);
    }

    // ---- 毎tick ----

    @Override
    public void tick() {
        super.tick();
        this.lockRotation();
        if (this.level().isClientSide) {
            this.aimYawO = this.aimYawC;
            this.aimPitchO = this.aimPitchC;
            this.aimYawC = this.entityData.get(AIM_YAW);
            this.aimPitchC = this.entityData.get(AIM_PITCH);
            this.tickBrokenEffects();
            return;
        }
        if (this.isDeadOrDying()) {
            return;
        }
        this.age++;
        if (!this.isDeployed()) {
            if (this.age >= DEPLOY_TICKS) {
                this.entityData.set(DEPLOYED, true);
            }
            return;
        }
        if (this.fireCooldown > 0) {
            this.fireCooldown--;
        }
        if (this.age % LURE_INTERVAL == 0) {
            this.lureNearbyEnemies();
        }
        if (this.age % SEARCH_INTERVAL == 0 || (this.target != null && !this.canShoot(this.target))) {
            this.target = this.findTarget();
        }
        if (this.target == null) {
            // 見回す
            this.scanPhase += SCAN_SPEED;
            this.turnTo(Mth.sin(this.scanPhase) * SCAN_ANGLE, 0.0F);
            return;
        }
        Vec3 gun = this.gunPos();
        // (ダマグモインフェルノは本体の箱が頭の下の地面なので、頭をねらう)
        Vec3 aimAt = this.target instanceof GroovyLongLegsEntity groovy ? groovy.headCenter()
                : this.target instanceof ManAtLegsEntity mal ? mal.headCenter()   // ダマグモキャノンも頭をねらう
                : this.target.position().add(0.0D, this.target.getBbHeight() * 0.5D, 0.0D);
        Vec3 d = this.worldToModel(aimAt.subtract(gun).normalize());
        float yaw = (float) Mth.atan2(-d.x, -d.z);
        float pitch = (float) Math.asin(Mth.clamp(d.y, -1.0D, 1.0D));
        boolean aligned = this.turnTo(yaw, Mth.clamp(pitch, MIN_PITCH, MAX_PITCH));
        if (aligned && this.fireCooldown <= 0) {
            this.fire();
            this.fireCooldown = FIRE_INTERVAL;
        }
    }

    // 撃ってよい相手か: ピクミンと同じ決まり(置いた人がいなければ、ふつうの敵だけ)・範囲の中・見えている
    public boolean canShoot(Entity e) {
        if (e == this || !e.isAlive() || e instanceof SentryTurretEntity || e instanceof PikminObstacle) {
            return false;
        }
        if (!PikminSettings.isTargetFor(this.getOwner(), e, false)) {
            return false;
        }
        return e.distanceToSqr(this) <= RANGE * RANGE && this.hasLineOfSight(e);
    }

    // ---- まわりの敵を引きつける(SentryTurretAggro も使う) ----

    // 砲台へ引きつけてよい mob か: 敵(Enemy)だけ。中立mob(怒っているときだけ敵になる)・ボス(ねらいは自分で決める)・
    // おとなしいウジンコ♀・壁や穴・砲台はのぞく
    public static boolean canBeLured(Mob mob) {
        return mob.isAlive() && !mob.isNoAi() && mob instanceof Enemy && !(mob instanceof NeutralMob)
                && !(mob instanceof SentryTurretEntity) && !(mob instanceof PikminObstacle)
                && !(mob instanceof ManAtLegsEntity) && !(mob instanceof EmpressBulblaxEntity)
                && !(mob instanceof SheargrubFemaleEntity);
    }

    // 眠っている・地面の下にいる敵は起こさない(チャッピーが眠っている・ウジンコ♂が潜っている)
    private static boolean isDormant(Mob mob) {
        if (mob instanceof BulborbEntity bulborb) {
            return bulborb.getSleepState() != BulborbEntity.STATE_AWAKE;
        }
        if (mob instanceof SheargrubMaleEntity grub) {
            return !grub.isActive();
        }
        return false;
    }

    // 引きつけられる砲台か: 置き終わって、生きている
    public boolean canLure() {
        return this.isAlive() && !this.isRemoved() && this.isDeployed();
    }

    // この mob を引きつける、いちばん近い砲台(半径 LURE_RANGE・mob から見えている。なければ null)
    @Nullable
    public static SentryTurretEntity findLure(Entity from, double range) {
        SentryTurretEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (SentryTurretEntity t : from.level().getEntitiesOfClass(SentryTurretEntity.class,
                from.getBoundingBox().inflate(range), SentryTurretEntity::canLure)) {
            double dist = t.distanceToSqr(from);
            if (dist > range * range) {
                continue;
            }
            if (from instanceof LivingEntity living && !living.hasLineOfSight(t)) {
                continue;
            }
            if (dist < bestDist) {
                bestDist = dist;
                best = t;
            }
        }
        return best;
    }

    // まわりの敵のねらいを、この砲台に向ける(ほかの砲台をねらっている敵は、そのまま)
    private void lureNearbyEnemies() {
        for (Mob mob : this.level().getEntitiesOfClass(Mob.class, this.getBoundingBox().inflate(LURE_RANGE),
                SentryTurretEntity::canBeLured)) {
            if (mob.getTarget() instanceof SentryTurretEntity || isDormant(mob)
                    || mob.distanceToSqr(this) > LURE_RANGE * LURE_RANGE || !mob.hasLineOfSight(this)) {
                continue;
            }
            mob.setTarget(this);
        }
    }

    @Nullable
    private LivingEntity findTarget() {
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity e : this.level().getEntitiesOfClass(LivingEntity.class, this.getBoundingBox().inflate(RANGE),
                this::canShoot)) {
            double dist = e.distanceToSqr(this);
            if (dist < bestDist) {
                bestDist = dist;
                best = e;
            }
        }
        return best;
    }

    // 頭の向きを、目標へ1tick ぶん近づける。ねらいが合ったら true
    private boolean turnTo(float targetYaw, float targetPitch) {
        float yaw = this.entityData.get(AIM_YAW);
        float pitch = this.entityData.get(AIM_PITCH);
        float dYaw = Mth.wrapDegrees((targetYaw - yaw) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        float dPitch = targetPitch - pitch;
        float newYaw = yaw + Mth.clamp(dYaw, -TURN_SPEED, TURN_SPEED);
        newYaw = Mth.wrapDegrees(newYaw * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        this.entityData.set(AIM_YAW, newYaw);
        this.entityData.set(AIM_PITCH, pitch + Mth.clamp(dPitch, -TURN_SPEED, TURN_SPEED));
        return Math.abs(dYaw) <= FIRE_ANGLE && Math.abs(dPitch) <= FIRE_ANGLE;
    }

    private Vec3 gunPos() {
        return this.position().add(0.0D, GUN_HEIGHT, 0.0D);
    }

    // いまの砲身の向き(ワールド)。モデルの中では、前が -z、頭の左右 = Y の回転、砲身の上下 = X の回転(上が +)
    private Vec3 barrelDirection() {
        float yaw = this.entityData.get(AIM_YAW);
        float pitch = this.entityData.get(AIM_PITCH);
        Vec3 m = new Vec3(-Mth.sin(yaw) * Mth.cos(pitch), Mth.sin(pitch), -Mth.cos(yaw) * Mth.cos(pitch));
        return rotateY(m, (180.0F - this.placedYaw()) * Mth.DEG_TO_RAD);
    }

    private Vec3 worldToModel(Vec3 w) {
        return rotateY(w, -(180.0F - this.placedYaw()) * Mth.DEG_TO_RAD);
    }

    private static Vec3 rotateY(Vec3 v, float a) {
        double c = Mth.cos(a);
        double s = Mth.sin(a);
        return new Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
    }

    private void fire() {
        Vec3 dir = this.barrelDirection();
        Vec3 muzzle = this.gunPos().add(dir.scale(MUZZLE_LENGTH));
        this.level().addFreshEntity(new SentryBulletEntity(this.level(), this, muzzle, dir.scale(BULLET_SPEED)));
        this.triggerAnim("action_controller", "fire");
        this.level().playSound(null, muzzle.x, muzzle.y, muzzle.z, ManAtLegsSounds.SHOT.get(), SoundSource.NEUTRAL,
                SHOT_VOLUME, SHOT_PITCH + this.random.nextFloat() * 0.1F);
        if (this.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SMOKE, muzzle.x, muzzle.y, muzzle.z, 2, 0.03D, 0.03D, 0.03D, 0.01D);
        }
    }

    // 画面側: 頭・砲身の向き(フレームの間をなめらかに。ラジアン)
    public float getAimYaw(float partialTick) {
        return Mth.rotLerp(partialTick, this.aimYawO * Mth.RAD_TO_DEG, this.aimYawC * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
    }

    public float getAimPitch(float partialTick) {
        return Mth.lerp(partialTick, this.aimPitchO, this.aimPitchC);
    }

    // ---- ダメージ・壊れる ----

    // ヒビの段階(0 = なし、1〜3)。体力の割合で決まる(体力は画面側にも伝わる)
    public int getCrackStage() {
        float ratio = this.getHealth() / this.getMaxHealth();
        int stage = 0;
        for (float r : CRACK_RATIOS) {
            if (ratio < r) {
                stage++;
            }
        }
        return stage;
    }

    // 画面側: こわれかけ(ヒビ3段階目)なら、頭から黒い煙と、ときどき火花
    private void tickBrokenEffects() {
        if (this.isDeadOrDying() || this.getCrackStage() < CRACK_RATIOS.length) {
            return;
        }
        double x = this.getX() + (this.random.nextDouble() - 0.5D) * 0.4D;
        double y = this.getY() + 0.85D;
        double z = this.getZ() + (this.random.nextDouble() - 0.5D) * 0.4D;
        if (this.tickCount % SMOKE_INTERVAL == 0) {
            this.level().addParticle(ParticleTypes.LARGE_SMOKE, x, y, z, 0.0D, 0.03D, 0.0D);
        }
        if (this.tickCount % SPARK_INTERVAL == 0) {
            for (int i = 0; i < 3; i++) {
                this.level().addParticle(ParticleTypes.ELECTRIC_SPARK, x, y, z,
                        (this.random.nextDouble() - 0.5D) * 0.3D, 0.1D, (this.random.nextDouble() - 0.5D) * 0.3D);
            }
        }
    }

    // 置いた人(とクリエイティブ)が殴ると、アイテムに戻る。ほかのプレイヤーの攻撃は効かない
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide || this.isRemoved()) {
            return false;
        }
        if (source.getEntity() instanceof Player player && source.getDirectEntity() == player) {
            if (player.getAbilities().instabuild || player.getUUID().equals(this.ownerId)) {
                this.spawnAtLocation(new ItemStack(ManAtLegs.SENTRY_TURRET_ITEM.get()));
                this.playSound(ManAtLegsSounds.CLOSE.get(), 0.8F, 1.5F);
                this.discard();
            }
            return false;
        }
        if (source.getEntity() instanceof Player) {
            return false;   // プレイヤーの矢など
        }
        return super.hurt(source, amount);
    }

    @Override
    @Nullable
    protected net.minecraft.sounds.SoundEvent getHurtSound(DamageSource source) {
        return ManAtLegsSounds.HURT.get();
    }

    @Override
    public float getVoicePitch() {
        return 1.6F + this.random.nextFloat() * 0.2F;
    }

    @Override
    @Nullable
    protected net.minecraft.sounds.SoundEvent getDeathSound() {
        return null;
    }

    // 壊れた: 鉄のかけらと音を出して、すぐ消える(アイテムは残らない)
    @Override
    protected void tickDeath() {
        if (this.level().isClientSide || this.isRemoved()) {
            return;
        }
        if (this.level() instanceof ServerLevel level) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    this.getX(), this.getY() + 0.5D, this.getZ(), 30, 0.3D, 0.3D, 0.3D, 0.1D);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, this.getX(), this.getY() + 0.5D, this.getZ(),
                    6, 0.2D, 0.2D, 0.2D, 0.02D);
        }
        this.playSound(ManAtLegsSounds.HURT.get(), 1.2F, 0.7F);
        this.remove(RemovalReason.KILLED);
    }

    // ---- 保存 ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (this.ownerId != null) {
            tag.putUUID("TurretOwner", this.ownerId);
        }
        tag.putFloat("TurretYaw", this.placedYaw());
        tag.putBoolean("TurretDeployed", this.isDeployed());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("TurretOwner")) {
            this.ownerId = tag.getUUID("TurretOwner");
        }
        this.entityData.set(PLACED_YAW, tag.getFloat("TurretYaw"));
        this.entityData.set(DEPLOYED, tag.getBoolean("TurretDeployed"));
        // 前に置いた砲台(体力40で保存されている)も、いまの体力に合わせる
        net.minecraft.world.entity.ai.attributes.AttributeInstance maxHealth = this.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null && maxHealth.getBaseValue() != MAX_HEALTH) {
            maxHealth.setBaseValue(MAX_HEALTH);
            this.setHealth(Math.min(this.getHealth(), (float) MAX_HEALTH));
        }
        this.lockRotation();
    }

    // ---- アニメ ----

    private static final String ANIM = "animation.sentry_turret.";
    private static final RawAnimation DEPLOY_ANIM = RawAnimation.begin().thenPlay(ANIM + "deploy").thenLoop(ANIM + "idle");
    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop(ANIM + "idle");
    private static final RawAnimation FIRE_ANIM = RawAnimation.begin().thenPlay(ANIM + "fire");

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // 置いたばかり(まだ撃てない間)は deploy → idle。前から置いてあった(あとから見に来た・入り直した)ときは idle
        controllers.add(new AnimationController<>(this, "main_controller", 0, state -> {
            boolean deploying = state.getController().getCurrentRawAnimation() == DEPLOY_ANIM;
            return state.setAndContinue(!this.isDeployed() || deploying ? DEPLOY_ANIM : IDLE_ANIM);
        }));
        controllers.add(new AnimationController<>(this, "action_controller", 0, state -> PlayState.STOP)
                .triggerableAnim("fire", FIRE_ANIM));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
