package com.pikmin.companions;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

// 洞窟のギミック「火を吹く穴」「毒を吹き出す穴」(ユーザーの指定: 動かない生き物として作る)。1×1・高さ0.5の低い穴。
// 決まった間かくで吹き出す(予告 WARN_TICKS → 吹き出す ACTIVE_TICKS → 止まる REST_TICKS)。吹き出している間、
//   火の穴: 上の火の柱(高さ FIRE_HEIGHT)に入った、赤以外のピクミンは燃える(パニックになる)。プレイヤー・オッチンも燃える。
//   毒の穴: まわりの毒ガス(半径 GAS_RADIUS)に入った、白以外のピクミンは毒になる(パニックになる)。プレイヤー・オッチンも毒。
// どの色のピクミンでも攻撃すると壊れる(ユーザーの指定。平気な色(火=赤・毒=白)なら安全)。バクダン岩なら一発。ほかの攻撃は、はじかれる
public class HazardVentEntity extends Mob implements PikminObstacle, GeoEntity {

    // ★穴の大きさ(ブロック): 横・高さ
    public static final float VENT_WIDTH = 1.0F;
    public static final float VENT_HEIGHT = 0.5F;
    // ★吹き出す間かく(tick): 予告・吹き出す・止まる
    private static final int WARN_TICKS = 20;
    private static final int ACTIVE_TICKS = 60;
    private static final int REST_TICKS = 60;
    private static final int CYCLE_TICKS = WARN_TICKS + ACTIVE_TICKS + REST_TICKS;
    // ★火の柱の高さと太さ(穴の真ん中からの半分の幅)・毒ガスの半径と高さ
    private static final double FIRE_HEIGHT = 3.0D;
    private static final double FIRE_HALF_WIDTH = 0.6D;
    private static final double GAS_RADIUS = 1.8D;
    private static final double GAS_HEIGHT = 2.0D;
    // ★当たったときの効果: 燃える秒数(ピクミン・ほか)、毒の時間(tick、ピクミン・ほか)
    private static final int FIRE_SECONDS_PIKMIN = 4;
    private static final int FIRE_SECONDS_OTHER = 3;
    private static final int POISON_TICKS_PIKMIN = 100;
    private static final int POISON_TICKS_OTHER = 60;
    // ★吹き出す音の大きさ・壊せない攻撃の音の間かく(tick)
    private static final float SPOUT_VOLUME = 1.0F;
    private static final int DENY_SOUND_INTERVAL = 6;
    // ★かけらのパーティクルの数(当たったとき・壊れたとき)
    private static final int HIT_PARTICLES = 6;
    private static final int BREAK_PARTICLES = 40;
    // 毒ガスの色(紫がかった緑)と大きさ
    private static final DustParticleOptions GAS_DUST = new DustParticleOptions(new Vector3f(0.55F, 0.75F, 0.2F), 2.0F);

    // 穴の種類(体力・仮の見た目のブロック)。★体力はここ
    public enum Kind {
        FIRE("fire_vent", "fire_geyser", 20.0D, Blocks.MAGMA_BLOCK),    // 火を吹く穴(体力20)
        POISON("poison_vent", "poison_geyser", 20.0D, Blocks.SCULK);    // 毒を吹き出す穴(体力20)

        public final String id;
        // ユーザー作のモデル・アニメ・絵の名前(geo/<model>・animations/<model>・textures/entity/<model>.png)
        public final String model;
        public final double health;
        private final net.minecraft.world.level.block.Block look;   // かけら・音に使うブロック

        Kind(String id, String model, double health, net.minecraft.world.level.block.Block look) {
            this.id = id;
            this.model = model;
            this.health = health;
            this.look = look;
        }

        public BlockState lookState() {
            return this.look.defaultBlockState();
        }
    }

    private static final String OFFSET_KEY = "VentOffset";

    private final Kind kind;
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    // ★壊れるアニメ(destroy、1秒)の長さ(tick)。このあと消える
    private static final int DESTROY_TICKS = 20;
    // 吹き出すタイミングのずれ(穴ごとにちがう。いっせいに吹き出さないように)
    private int cycleOffset;
    private long lastDenyTime = Long.MIN_VALUE / 2;

    public HazardVentEntity(EntityType<? extends HazardVentEntity> type, Level level, Kind kind) {
        super(type, level);
        this.kind = kind;
        this.setNoGravity(true);
        this.setPersistenceRequired();
        this.xpReward = 0;
        this.cycleOffset = this.random.nextInt(CYCLE_TICKS);
    }

    public static AttributeSupplier.Builder createAttributes(Kind kind) {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, kind.health)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    public Kind getKind() {
        return this.kind;
    }

    // 吹き出しのどこにいるか(0〜CYCLE_TICKS-1)。サーバーと画面で同じになるように、世界の時刻から決める
    private int phase() {
        return (int) Math.floorMod(this.level().getGameTime() + this.cycleOffset, (long) CYCLE_TICKS);
    }

    public boolean isWarning() {
        return this.phase() < WARN_TICKS;
    }

    public boolean isSpouting() {
        int p = this.phase();
        return p >= WARN_TICKS && p < WARN_TICKS + ACTIVE_TICKS;
    }

    @Override
    public boolean isSafeFor(PikminEntity pikmin) {
        return pikmin.getPikminColor() == (this.kind == Kind.FIRE ? PikminColor.RED : PikminColor.WHITE);
    }

    // ---- 毎tick ----

    @Override
    public void tick() {
        super.tick();
        this.setDeltaMovement(0.0D, 0.0D, 0.0D);
        // 向きを変えない(置いたときの向きのまま。モデルが回らないように)
        float yaw = this.getYRot();
        this.yRotO = yaw;
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
        this.yHeadRot = yaw;
        this.yHeadRotO = yaw;
        if (this.level().isClientSide || !this.isAlive()) {
            return;
        }
        ServerLevel server = (ServerLevel) this.level();
        int p = this.phase();
        if (p == WARN_TICKS) {
            this.playSound(this.kind == Kind.FIRE ? SoundEvents.FIRECHARGE_USE : EmpressSounds.POISON_VENT.get(),
                    SPOUT_VOLUME, 0.9F + this.random.nextFloat() * 0.2F);
        }
        if (this.isWarning()) {
            // 予告: 穴から少し煙
            if (this.tickCount % 4 == 0) {
                server.sendParticles(this.kind == Kind.FIRE ? ParticleTypes.SMOKE : GAS_DUST,
                        this.getX(), this.getY() + VENT_HEIGHT, this.getZ(), 2, 0.15D, 0.05D, 0.15D, 0.01D);
            }
            return;
        }
        if (!this.isSpouting()) {
            return;
        }
        if (this.kind == Kind.FIRE) {
            this.tickFire(server);
        } else {
            this.tickPoison(server);
        }
    }

    // 火の柱: 炎のパーティクルと、柱の中の生き物を燃やす
    private void tickFire(ServerLevel server) {
        for (int i = 0; i < 4; i++) {
            double h = this.random.nextDouble() * FIRE_HEIGHT;
            server.sendParticles(ParticleTypes.FLAME, this.getX(), this.getY() + VENT_HEIGHT + h, this.getZ(),
                    1, 0.15D, 0.05D, 0.15D, 0.02D);
        }
        if (this.tickCount % 5 == 0) {
            server.sendParticles(ParticleTypes.LAVA, this.getX(), this.getY() + VENT_HEIGHT, this.getZ(),
                    1, 0.1D, 0.0D, 0.1D, 0.0D);
        }
        AABB column = new AABB(this.getX() - FIRE_HALF_WIDTH, this.getY(), this.getZ() - FIRE_HALF_WIDTH,
                this.getX() + FIRE_HALF_WIDTH, this.getY() + VENT_HEIGHT + FIRE_HEIGHT, this.getZ() + FIRE_HALF_WIDTH);
        for (LivingEntity e : server.getEntitiesOfClass(LivingEntity.class, column, LivingEntity::isAlive)) {
            if (e instanceof PikminEntity pikmin) {
                if (pikmin.getPikminColor() != PikminColor.RED) {
                    pikmin.setSecondsOnFire(FIRE_SECONDS_PIKMIN);   // 燃える → パニック
                }
            } else if (isAffectedOther(e)) {
                e.setSecondsOnFire(FIRE_SECONDS_OTHER);
            }
        }
    }

    // 毒ガス: 毒のもや と、ガスの中の生き物を毒にする
    private void tickPoison(ServerLevel server) {
        if (this.tickCount % 2 == 0) {
            server.sendParticles(GAS_DUST, this.getX(), this.getY() + VENT_HEIGHT + GAS_HEIGHT * 0.4D, this.getZ(),
                    6, GAS_RADIUS * 0.45D, GAS_HEIGHT * 0.3D, GAS_RADIUS * 0.45D, 0.01D);
        }
        AABB cloud = new AABB(this.getX() - GAS_RADIUS, this.getY(), this.getZ() - GAS_RADIUS,
                this.getX() + GAS_RADIUS, this.getY() + VENT_HEIGHT + GAS_HEIGHT, this.getZ() + GAS_RADIUS);
        for (LivingEntity e : server.getEntitiesOfClass(LivingEntity.class, cloud, LivingEntity::isAlive)) {
            if (e.distanceToSqr(this.getX(), e.getY(), this.getZ()) > GAS_RADIUS * GAS_RADIUS) {
                continue;   // 丸いガスの外
            }
            if (e instanceof PikminEntity pikmin) {
                if (pikmin.getPikminColor() != PikminColor.WHITE && !pikmin.hasEffect(MobEffects.POISON)) {
                    pikmin.addEffect(new MobEffectInstance(MobEffects.POISON, POISON_TICKS_PIKMIN));   // 毒 → パニック
                }
            } else if (isAffectedOther(e) && !e.hasEffect(MobEffects.POISON)) {
                e.addEffect(new MobEffectInstance(MobEffects.POISON, POISON_TICKS_OTHER));
            }
        }
    }

    // ピクミン以外で、火・毒が効く相手(プレイヤー(サバイバル)・オッチン。ユーザーの指定: 少しダメージ)
    private static boolean isAffectedOther(LivingEntity e) {
        return (e instanceof Player p && !p.isCreative() && !p.isSpectator()) || e instanceof OatchiEntity;
    }

    // ---- 動かない・消えない ----

    @Override
    public boolean canBeCollidedWith() {
        return this.isAlive();
    }

    // 動かない(バクダン岩の爆発・ピストン・水などで押されても、その場から動かない。前は爆発で浮かんでいた)
    @Override
    public void move(net.minecraft.world.entity.MoverType type, net.minecraft.world.phys.Vec3 movement) {
        this.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void pushEntities() {
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public boolean canBeLeashed(Player player) {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean isAffectedByPotions() {
        return false;
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    // ---- ダメージ ----

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide || this.isRemoved() || this.isDeadOrDying()) {
            return false;
        }
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.hurt(source, amount);
        }
        Entity attacker = source.getEntity();
        // (直接殴ったときだけ。クリエイティブの人が投げたバクダン岩は、ふつうのバクダン岩としてあつかう)
        if (attacker instanceof Player player && player.getAbilities().instabuild && source.getDirectEntity() == player) {
            return super.hurt(source, Float.MAX_VALUE);   // クリエイティブで殴ると、すぐ壊れる(かたづけ用)
        }
        float damage;
        if (source.getDirectEntity() instanceof BombRockEntity) {
            damage = Float.MAX_VALUE;   // バクダン岩なら一発
        } else if (attacker instanceof PikminEntity) {
            damage = amount;            // どの色のピクミンでも(ユーザーの指定。平気でない色は、燃える・毒になるかもしれない)
        } else {
            damage = 0.0F;
        }
        if (damage <= 0.0F) {
            if (attacker != null) {
                this.playDeny();
            }
            return false;
        }
        this.invulnerableTime = 0;   // ピクミンが何匹で殴っても、毎回ダメージが入る
        boolean hurt = super.hurt(source, damage);
        if (hurt && this.isAlive()) {
            this.triggerAnim("action_controller", "damage");
            this.spawnChips(HIT_PARTICLES);
        }
        return hurt;
    }

    // 壊せない攻撃がはじかれた(壊す壁と同じ カツン)
    private void playDeny() {
        long now = this.level().getGameTime();
        if (now - this.lastDenyTime < DENY_SOUND_INTERVAL && now >= this.lastDenyTime) {
            return;
        }
        this.lastDenyTime = now;
        this.playSound(EmpressSounds.WALL_DENY.get(), 0.8F, 0.9F + this.random.nextFloat() * 0.2F);
    }

    // 壊れたら、destroy のアニメ(DESTROY_TICKS)が終わってから消える。その間は、もう吹き出さない
    @Override
    protected void tickDeath() {
        if (this.level().isClientSide || this.isRemoved()) {
            return;
        }
        if (this.deathTime == 0) {
            this.spawnChips(BREAK_PARTICLES);
        }
        if (++this.deathTime >= DESTROY_TICKS) {
            this.remove(Entity.RemovalReason.KILLED);
        }
    }

    // ---- アニメ(ユーザー作の animations/fire_geyser・poison_geyser) ----

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        RawAnimation idle = RawAnimation.begin().thenLoop("animation." + this.kind.model + ".idle");
        RawAnimation destroy = RawAnimation.begin().thenPlayAndHold("animation." + this.kind.model + ".destroy");
        RawAnimation damage = RawAnimation.begin().thenPlay("animation." + this.kind.model + ".damage");
        // いつもは idle、壊れたら destroy
        controllers.add(new AnimationController<>(this, "main_controller", 0,
                state -> state.setAndContinue(this.isDeadOrDying() ? destroy : idle)));
        // 平気な色のピクミンに攻撃された(damage)
        controllers.add(new AnimationController<>(this, "action_controller", 0, state -> PlayState.STOP)
                .triggerableAnim("damage", damage));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    private void spawnChips(int count) {
        if (this.level() instanceof ServerLevel server) {
            server.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, this.kind.lookState()),
                    this.getX(), this.getY() + VENT_HEIGHT * 0.5D, this.getZ(), count, 0.3D, 0.2D, 0.3D, 0.1D);
        }
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return this.kind.lookState().getSoundType().getHitSound();
    }

    @Override
    protected SoundEvent getDeathSound() {
        return this.kind.lookState().getSoundType().getBreakSound();
    }

    @Nullable
    @Override
    public SoundEvent getAmbientSound() {
        return null;
    }

    // ---- 保存 ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt(OFFSET_KEY, this.cycleOffset);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains(OFFSET_KEY)) {
            this.cycleOffset = tag.getInt(OFFSET_KEY);
        }
    }
}
