package com.pikmin.companions;

import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;
import net.minecraft.core.particles.ParticleTypes;

// 投げられたバクダン岩: 地面を転がって、数秒後に爆発する
public class BombRockEntity extends Entity implements GeoEntity {
    public static final int FUSE_TICKS = 60;                // 爆発までの時間(60tick = 3秒)
    private static final double DAMAGE_RADIUS = 3.0D;       // 敵にダメージを与える範囲(ブロック)
    private static final double BLOCK_RADIUS = 2.5D;        // ブロックを壊す範囲(ブロック。BREAKS_BLOCKS が true のときだけ)
    // ★まわりのブロックを壊すか(ユーザーの指定で false = 壊さない。true にすると bomb_breakable のブロックを壊す)
    private static final boolean BREAKS_BLOCKS = false;
    private static final float DAMAGE = 12.0F;              // 敵へのダメージ(12 = ハート6個)
    private static final double KNOCKBACK = 0.8D;           // 敵を吹き飛ばす強さ

    // 壊れやすいブロック(data/.../tags/blocks/bomb_breakable.json で決める)
    private static final TagKey<Block> BREAKABLE =
            TagKey.create(Registries.BLOCK, new ResourceLocation(BombRocks.MOD, "bomb_breakable"));

    // 爆発までの残り時間。絵の点滅のために、クライアントにも送る
    private static final EntityDataAccessor<Integer> DATA_FUSE =
            SynchedEntityData.defineId(BombRockEntity.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private UUID ownerUUID;

    public BombRockEntity(EntityType<? extends BombRockEntity> type, Level level) {
        super(type, level);
    }

    public void setOwner(@Nullable Player player) {
        this.ownerUUID = player == null ? null : player.getUUID();
    }

    public int getFuse() {
        return this.entityData.get(DATA_FUSE);
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(DATA_FUSE, FUSE_TICKS);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        this.entityData.set(DATA_FUSE, tag.getInt("Fuse"));
        if (tag.hasUUID("Owner")) {
            this.ownerUUID = tag.getUUID("Owner");
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Fuse", this.getFuse());
        if (this.ownerUUID != null) {
            tag.putUUID("Owner", this.ownerUUID);
        }
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();

        if (this.level().isClientSide) {
            this.spawnFuseEffects();
        }

        // ---- 動き(重力・転がる・水に浮く) ----
        double vyBefore = this.getDeltaMovement().y;
        Vec3 motion = this.getDeltaMovement();
        if (this.isInWater()) {
            // 水の中: 動きが遅くなって、ゆっくり沈む
            motion = new Vec3(motion.x * 0.8D, motion.y * 0.8D - 0.02D, motion.z * 0.8D);
        } else {
            motion = motion.add(0.0D, -0.04D, 0.0D);
        }
        this.setDeltaMovement(motion);
        this.move(MoverType.SELF, this.getDeltaMovement());

        Vec3 after = this.getDeltaMovement();
        if (this.onGround()) {
            // 地面: 少しだけ跳ねて、すべって止まる
            double bounce = vyBefore < -0.15D ? -vyBefore * 0.4D : 0.0D;
            this.setDeltaMovement(after.x * 0.7D, bounce, after.z * 0.7D);
        } else {
            this.setDeltaMovement(after.x * 0.99D, after.y * 0.98D, after.z * 0.99D);
        }

        // ---- 導火線 ----
        if (this.level().isClientSide) {
            this.level().addParticle(ParticleTypes.SMOKE,
                    this.getX(), this.getY() + 0.6D, this.getZ(), 0.0D, 0.03D, 0.0D);
            return;
        }

        if (this.tickCount == 1) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.TNT_PRIMED, SoundSource.NEUTRAL, 1.0F, 1.0F);
        }

        int fuse = this.getFuse() - 1;
        this.entityData.set(DATA_FUSE, fuse);
        if (fuse <= 0) {
            this.explode();
            this.discard();
        }
    }

    /** 爆発に近づくほど、オレンジの火花が増える(クライアント側のみ) */
    private void spawnFuseEffects() {
        float p = Math.min(1.0F, this.tickCount / (float) FUSE_TICKS);
        float scale = 1.0F + 0.6F * p;
        int count = p < 0.3F ? (this.tickCount % 3 == 0 ? 1 : 0) : (p < 0.7F ? 1 : 3);
        for (int i = 0; i < count; i++) {
            double x = this.getX() + (this.random.nextDouble() - 0.5D) * 0.8D * scale;
            double y = this.getY() + 0.1D + this.random.nextDouble() * 0.8D * scale;
            double z = this.getZ() + (this.random.nextDouble() - 0.5D) * 0.8D * scale;
            this.level().addParticle(ParticleTypes.FLAME, x, y, z,
                    (this.random.nextDouble() - 0.5D) * 0.03D,
                    0.02D + this.random.nextDouble() * 0.03D,
                    (this.random.nextDouble() - 0.5D) * 0.03D);
        }
    }

    // ---- 爆発 ----
    private void explode() {
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 center = this.position().add(0.0D, 0.25D, 0.0D);
        Entity owner = this.ownerUUID == null ? null : level.getPlayerByUUID(this.ownerUUID);

        // 敵・プレイヤー・ピクミン・オッチンに、ダメージ
        // (大きな敵は体の一部にとどいても入る。ダマグモインフェルノは、頭と足の箱までの距離で見る)
        for (LivingEntity target : EmpressBulblaxEntity.hitsIn(level, LivingEntity.class,
                this.getBoundingBox().inflate(DAMAGE_RADIUS),
                e -> e.isAlive() && !e.isSpectator())) {
            double distSqr = target instanceof GroovyLongLegsEntity groovy ? groovy.distanceToBodySqr(center)
                    : target instanceof ManAtLegsEntity mal ? mal.distanceToBodySqr(center)   // ダマグモキャノンは頭までの距離
                    : target.distanceToSqr(center);
            if (distSqr > DAMAGE_RADIUS * DAMAGE_RADIUS) {
                continue;
            }
            target.hurt(level.damageSources().explosion(this, owner), DAMAGE);
            Vec3 dir = target.position().subtract(center).multiply(1.0D, 0.0D, 1.0D);
            dir = dir.lengthSqr() < 1.0E-4D ? new Vec3(0.0D, 0.0D, 0.0D) : dir.normalize();
            target.setDeltaMovement(target.getDeltaMovement().add(dir.x * KNOCKBACK, 0.4D, dir.z * KNOCKBACK));
            target.hurtMarked = true;
        }

        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS,
                3.0F, (1.0F + (level.random.nextFloat() - level.random.nextFloat()) * 0.2F) * 0.7F);

        if (!BREAKS_BLOCKS) {
            return;   // まわりのブロックは壊さない
        }

        // 壊れやすいブロックだけ、壊す(壊れたブロックは、ふつうに落ちる)
        int r = (int) Math.ceil(BLOCK_RADIUS);
        BlockPos origin = this.blockPosition();
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dy * dy + dz * dz > BLOCK_RADIUS * BLOCK_RADIUS) {
                        continue;
                    }
                    BlockPos pos = origin.offset(dx, dy, dz);
                    BlockState state = level.getBlockState(pos);
                    if (state.is(BREAKABLE)) {
                        level.destroyBlock(pos, true, owner);
                    }
                }
            }
        }
    }

    // ---- アニメーション: 爆発前の揺れ(animation.bomb_rock.fuse) ----
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 0,
                state -> state.setAndContinue(RawAnimation.begin().thenLoop("animation.bomb_rock.fuse"))));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}