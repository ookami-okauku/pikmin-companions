package com.pikmin.companions;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

// シザイの塊: ピクミンを連れて右クリックすると、シザイが1つ取れる(最大5回で、なくなる)
public class RawLumpEntity extends Mob implements GeoEntity {
    public static final int MAX_USES = 7;             // 取れる回数(7回目で、塊が消える)
    public static final int REQUIRED_PIKMIN = 1;      // 取るために必要なピクミンの数(毎回)
    private static final double PIKMIN_RANGE = 10.0D; // この範囲の、連れ歩き中のピクミンを数える
    private static final int OATCHI_WEIGHT = 1;       // オッチン1匹が、何匹ぶんに数えられるか

    // 何回取ったか(0〜4)。絵を変えるために、クライアントにも送る
    private static final EntityDataAccessor<Integer> DATA_USES =
            SynchedEntityData.defineId(RawLumpEntity.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public RawLumpEntity(EntityType<? extends RawLumpEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_USES, 0);
    }

    public int getUses() {
        return this.entityData.get(DATA_USES);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("RawLumpUses", this.getUses());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.entityData.set(DATA_USES, tag.getInt("RawLumpUses"));
    }

    // アニメーションは、ありません(動かない塊)
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (this.level().isClientSide) {
            return InteractionResult.SUCCESS;
        }

        int count = this.countFollowers(player);
        if (count < REQUIRED_PIKMIN) {
            player.displayClientMessage(
                    PikminText.msg("lump_need", count, REQUIRED_PIKMIN), true);
            return InteractionResult.CONSUME;
        }

        // 連れている数だけ、段階が進んで、その数だけシザイが取れる(残りの数が上限)
        // オッチンが近くにいるときは、残りの段階を一気に進めて、全部取れる
        int remaining = MAX_USES - this.getUses();
        int amount = this.hasOatchiNearby(player) ? remaining : Math.min(count, remaining);
        this.spawnAtLocation(new ItemStack(Beagles.RAW_MATERIAL.get(), amount), 0.3F);
        int uses = this.getUses() + amount;

        boolean last = uses >= MAX_USES;
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.POOF,
                    this.getX(), this.getY() + 0.3D, this.getZ(),
                    last ? 10 : 4, 0.3D, 0.15D, 0.3D, 0.02D);
        }
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.STONE_BREAK, SoundSource.NEUTRAL, 1.0F, last ? 0.8F : 1.2F);

        if (last) {
            this.discard();   // 5つ取ったら、塊は、なくなる
        } else {
            this.entityData.set(DATA_USES, uses);   // 絵が、1段階小さくなる
        }
        return InteractionResult.CONSUME;
    }

    // 近くに、自分のオッチン(連れ歩き中、または乗っている)がいるか
    private boolean hasOatchiNearby(Player player) {
        return !this.level().getEntitiesOfClass(OatchiEntity.class,
                this.getBoundingBox().inflate(PIKMIN_RANGE),
                o -> o.isAlive() && o.isOwnedBy(player)
                        && (o.isFollowing() || o.isVehicle())).isEmpty();
    }

    // 連れている、オッチンとピクミンの数(近くの、連れ歩き中のもの)
    private int countFollowers(Player player) {
        int pikmin = this.level().getEntitiesOfClass(PikminEntity.class,
                this.getBoundingBox().inflate(PIKMIN_RANGE),
                p -> p.isAlive() && player.getUUID().equals(p.getOwnerUUID())
                        && p.isFollowing() && !p.isThrown()).size();

        int oatchi = this.level().getEntitiesOfClass(OatchiEntity.class,
                this.getBoundingBox().inflate(PIKMIN_RANGE),
                o -> o.isAlive() && o.isOwnedBy(player)
                        && (o.isFollowing() || o.isVehicle())).size();

        return pikmin + oatchi * OATCHI_WEIGHT;
    }

    // 殴っても、壊れない(/kill などは、効く)
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return false;
        }
        return super.hurt(source, amount);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeLeashed(Player player) {
        return false;
    }
}