package com.pikmin.companions;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

// ピクミンが死んだときに出る、天に昇る魂(絵は、画面側のRendererが描く)
public class PikminSoulEntity extends Entity {

    // 消えるまでの時間(tick)。20tick = 1秒。60 = 3秒
    public static final int LIFE_TICKS = 60;

    // 最後の何tickで、透明になっていくか
    public static final int FADE_TICKS = 20;

    // 昇る速さ(最初)と、1tickごとに増える速さ。ブロック/tick
    private static final double RISE_START = 0.03D;
    private static final double RISE_ACCEL = 0.0015D;

    // 魂の色(RGB)。画面側にも伝える
    private static final EntityDataAccessor<Integer> COLOR =
            SynchedEntityData.defineId(PikminSoulEntity.class, EntityDataSerializers.INT);

    public PikminSoulEntity(EntityType<? extends PikminSoulEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    // 魂を出す
    public static void spawn(ServerLevel level, double x, double y, double z, int rgb) {
        PikminSoulEntity soul = new PikminSoulEntity(PikminEntities.PIKMIN_SOUL.get(), level);
        soul.setPos(x, y, z);
        soul.setColor(rgb);
        level.addFreshEntity(soul);
        level.playSound(null, x, y, z,
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL, 0.8F, 1.6F);
    }

    public int getColor() {
        return this.entityData.get(COLOR);
    }

    public void setColor(int rgb) {
        this.entityData.set(COLOR, rgb);
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(COLOR, 0xFFFFFF);
    }

    @Override
    public void tick() {
        super.tick();

        // 少しずつ加速しながら、真上に昇る
        this.setPos(this.getX(), this.getY() + RISE_START + this.tickCount * RISE_ACCEL, this.getZ());

        if (!this.level().isClientSide && this.tickCount >= LIFE_TICKS) {
            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.END_ROD,
                        this.getX(), this.getY() + 0.3D, this.getZ(),
                        6, 0.15D, 0.15D, 0.15D, 0.02D);
            }
            this.discard();
        }
    }

    @Override
    public boolean isNoGravity() {
        return true;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}