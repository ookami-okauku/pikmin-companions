package com.pikmin.companions;

import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

// ピクミンの芽(PikminSprouts を参照)。オニヨンから飛んで、地面に着いたら埋まる。
// 埋まっている間は、時間がたつと 葉 → つぼみ → 花 に育つ。持ち主が右クリックで引き抜くと、その育ち具合の連れ歩きのピクミンになる
public class PikminSproutEntity extends Entity implements GeoEntity {

    // ★落ちる速さ(1tick に足す下向きの速さ)。PikminSprouts.launch の落ちる場所の計算でも使う
    public static final double GRAVITY = 0.04D;
    // ★落ちるときの最高の速さ(ブロック/tick)。小さいほど、ふわっとゆっくり落ちる(0.08 = 1秒に1.6ブロック)
    public static final double FALL_SPEED_MAX = 0.08D;
    // ★オニヨン・フェンス・塀の上に落ちてしまったとき、外へ押し出す勢い(横・上)
    private static final double ONION_PUSH = 0.12D;
    private static final double ONION_PUSH_UP = 0.15D;
    // ★埋まっている間、足もとのどれだけ下まで乗れるものがあるか調べるか(ブロック)
    private static final double SUPPORT_CHECK_DEPTH = 0.05D;
    // ★水の中の抵抗(ゆっくり沈む)
    private static final double WATER_DRAG = 0.8D;
    // ★育つまでの時間(tick)。1200 = 1分で 葉 → つぼみ、もう1分で つぼみ → 花
    public static final int GROW_TICKS = 1200;
    // ★引き抜いたときに、ぴょんと上へ飛び出す勢い
    private static final double PLUCK_HOP = 0.4D;
    // ★持ち主がいるかを調べる間かく(tick)
    private static final int OWNER_CHECK_INTERVAL = 20;

    private static final EntityDataAccessor<Integer> COLOR =
            SynchedEntityData.defineId(PikminSproutEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> STAGE =
            SynchedEntityData.defineId(PikminSproutEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> PLANTED =
            SynchedEntityData.defineId(PikminSproutEntity.class, EntityDataSerializers.BOOLEAN);

    // GeckoLib のアニメ(ユーザー作の animations/pikmin_sprout: 飛んでいる間 fall・埋まっている間 idle)
    private static final RawAnimation FALL_ANIM = RawAnimation.begin().thenLoop("animation.pikmin_sprout.fall");
    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.pikmin_sprout.idle");
    // fall は root を1回転させるので、idle に変わったとき骨がその場でぐるっと戻らないように(CLAUDE.md の注意)
    private static final double BONE_RESET_TICKS = 0.001D;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private UUID owner;
    private int growTicks;
    private int offlineTicks;

    public PikminSproutEntity(EntityType<? extends PikminSproutEntity> type, Level level) {
        super(type, level);
    }

    public void setup(UUID owner, PikminColor color) {
        this.owner = owner;
        this.entityData.set(COLOR, color.ordinal());
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(COLOR, 0);
        this.entityData.define(STAGE, PikminEntity.STAGE_LEAF);
        this.entityData.define(PLANTED, false);
    }

    // 画面側で、埋まった岩ピクミンを芽の見た目で描くための、描くだけの芽(世界には入れない。PikminRenderer)
    public void setDisplay(PikminColor color, int stage) {
        this.entityData.set(COLOR, color.ordinal());
        this.entityData.set(STAGE, stage);
        this.entityData.set(PLANTED, true);
    }

    @Nullable
    public UUID getOwnerId() {
        return this.owner;
    }

    public PikminColor getColor() {
        PikminColor[] all = PikminColor.values();
        int i = this.entityData.get(COLOR);
        return all[i >= 0 && i < all.length ? i : 0];
    }

    public int getStage() {
        return this.entityData.get(STAGE);
    }

    public boolean isPlanted() {
        return this.entityData.get(PLANTED);
    }

    // この色が つぼみ・花 に育つか(ヒカリなどは育たない)
    private boolean canGrow() {
        return !(this.getColor() == PikminColor.GLOW);
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.isPlanted()) {
            this.tickFlying();
        } else if (!this.level().isClientSide) {
            this.tickPlanted();
        }
        if (!this.level().isClientSide) {
            this.tickOwnerOffline();
        }
    }

    // 飛んでいる間: 上がってから、ふわっとゆっくり落ちて、地面に着いたら埋まる。
    // 横の速さは変えない(PikminSprouts.launch が、オニヨンのまわりのねらった場所に落ちるように決めている)
    private void tickFlying() {
        Vec3 v = this.getDeltaMovement();
        v = new Vec3(v.x, Math.max(v.y - GRAVITY, -FALL_SPEED_MAX), v.z);
        if (this.isInWater()) {
            v = v.scale(WATER_DRAG);
        }
        this.setDeltaMovement(v);
        this.move(MoverType.SELF, v);
        if (this.level().isClientSide) {
            return;
        }
        if (this.isInLava() || this.getY() < this.level().getMinBuildHeight()) {
            this.returnToOnion();   // 溶岩・奈落に落ちたら、オニヨンへ戻る
            return;
        }
        if (this.onGround()) {
            BlockPos support = this.findUnplantableSupport();
            if (support != null) {
                // オニヨン・フェンス・塀の上には埋まらない: 外へ押し出す
                double dx = this.getX() - (support.getX() + 0.5D);
                double dz = this.getZ() - (support.getZ() + 0.5D);
                double len = Math.sqrt(dx * dx + dz * dz);
                if (len < 1.0E-3D) {
                    double angle = this.random.nextDouble() * Math.PI * 2.0D;
                    dx = Math.cos(angle);
                    dz = Math.sin(angle);
                    len = 1.0D;
                }
                this.setDeltaMovement(dx / len * ONION_PUSH, ONION_PUSH_UP, dz / len * ONION_PUSH);
                return;
            }
            this.plant();
        }
    }

    // 乗っているのが、埋まってはいけないもの(オニヨン・ヒカリヅカ・フェンス・塀・フェンスゲート)ならその場所。
    // フェンスなどは高さ1.5なので、足もとのすぐ下(空気)と、その1つ下の両方を見る
    @Nullable
    private BlockPos findUnplantableSupport() {
        for (double drop : new double[] {0.05D, 0.55D}) {
            BlockPos pos = BlockPos.containing(this.getX(), this.getY() - drop, this.getZ());
            BlockState state = this.level().getBlockState(pos);
            if (PikminSprouts.isUnplantable(state)) {
                return pos;
            }
        }
        return null;
    }

    // 足もとに乗れるもの(当たり判定)があるか。フェンスの上のように、すぐ下のマスが空気でも乗っていれば true
    private boolean hasSupportBelow() {
        return !this.level().noCollision(this, this.getBoundingBox().move(0.0D, -SUPPORT_CHECK_DEPTH, 0.0D));
    }

    // 地面に埋まる
    private void plant() {
        this.setDeltaMovement(Vec3.ZERO);
        this.entityData.set(PLANTED, true);
        BlockPos below = this.blockPosition().below();
        BlockState ground = this.level().getBlockState(below);
        if (this.level() instanceof ServerLevel level) {
            if (!ground.isAir()) {
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground),
                        this.getX(), this.getY(), this.getZ(), 8, 0.15D, 0.05D, 0.15D, 0.05D);
            }
            level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.ROOTED_DIRT_PLACE,
                    SoundSource.NEUTRAL, 0.7F, 1.4F);
        }
    }

    // 埋まっている間: 育つ・下の地面がなくなったらまた落ちる
    private void tickPlanted() {
        this.setDeltaMovement(Vec3.ZERO);
        // 下に乗れるものがなくなった・埋まってはいけない所(前のセーブなど)なら、また飛ぶ(落ちる・押し出される)
        if (!this.hasSupportBelow() || this.findUnplantableSupport() != null) {
            this.entityData.set(PLANTED, false);
            return;
        }
        int stage = this.getStage();
        if (this.canGrow() && stage < PikminEntity.STAGE_FLOWER && ++this.growTicks >= GROW_TICKS) {
            this.growTicks = 0;
            this.entityData.set(STAGE, stage + 1);
            if (this.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, this.getX(), this.getY() + 0.4D, this.getZ(),
                        5, 0.15D, 0.15D, 0.15D, 0.0D);
                level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME,
                        SoundSource.NEUTRAL, 0.6F, 1.6F);
            }
        }
    }

    // 持ち主がいないまま OwnerLeaveReturn.OFFLINE_RETURN_TICKS たったら、オニヨンへ戻る(ピクミンと同じ)
    private void tickOwnerOffline() {
        if (this.tickCount % OWNER_CHECK_INTERVAL != 0 || this.getServer() == null) {
            return;
        }
        if (this.owner == null) {
            this.discard();
            return;
        }
        if (this.getServer().getPlayerList().getPlayer(this.owner) != null) {
            this.offlineTicks = 0;
            return;
        }
        this.offlineTicks += OWNER_CHECK_INTERVAL;
        if (this.offlineTicks >= OwnerLeaveReturn.OFFLINE_RETURN_TICKS) {
            OwnerAwayStash.stash(this, this.owner);   // しまっておき、持ち主が入ったら元の場所に戻す(前はオニヨンへ戻していた)
        }
    }

    // オニヨンの中へ戻る(育ち具合も覚える)
    public void returnToOnion() {
        if (this.owner != null && this.level() instanceof ServerLevel level) {
            OnionStorage storage = OnionStorage.get(level);
            if (storage.addPikmin(this.owner, this.getColor(), 1) > 0) {
                storage.addStage(this.owner, this.getColor(), this.getStage());
            }
            level.sendParticles(ParticleTypes.POOF, this.getX(), this.getY() + 0.2D, this.getZ(), 3, 0.1D, 0.1D, 0.1D, 0.02D);
        }
        this.discard();
    }

    // 引き抜く: その育ち具合の、連れ歩きのピクミンになる
    public boolean pluck(Player player) {
        return this.pluck(player, true);
    }

    // playSound が false なら、引き抜く音を鳴らさない(ヒッコヌキ笛でまとめて抜くとき、音は笛の側でまとめて鳴らす)
    public boolean pluck(Player player, boolean playSound) {
        if (!this.isPlanted() || !(this.level() instanceof ServerLevel level) || !this.isAlive()) {
            return false;
        }
        PikminColor color = this.getColor();
        PikminEntity pikmin = color.getEntityType().create(level);
        if (pikmin == null) {
            return false;
        }
        pikmin.moveTo(this.getX(), this.getY() + 0.05D, this.getZ(), this.getYRot(), 0.0F);
        pikmin.setOwner(player);
        pikmin.setFollowing(true);
        if (this.getStage() > PikminEntity.STAGE_LEAF && pikmin.supportsGrowth()) {
            pikmin.setGrowthStage(this.getStage());
        }
        pikmin.setDeltaMovement(0.0D, PLUCK_HOP, 0.0D);
        level.addFreshEntity(pikmin);

        BlockState ground = level.getBlockState(this.blockPosition().below());
        if (!ground.isAir()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground),
                    this.getX(), this.getY(), this.getZ(), 10, 0.15D, 0.05D, 0.15D, 0.08D);
        }
        if (playSound) {
            level.playSound(null, this.getX(), this.getY(), this.getZ(), PikminSprouts.PLUCK.get(),
                    SoundSource.NEUTRAL, 1.0F, 0.9F + level.random.nextFloat() * 0.2F);
        }
        this.discard();
        return true;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!this.isPlanted()) {
            return InteractionResult.PASS;
        }
        if (this.level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (this.owner == null || !this.owner.equals(player.getUUID())) {
            player.displayClientMessage(PikminText.msg("pikmin_not_yours"), true);
            return InteractionResult.CONSUME;
        }
        if (this.pluck(player)) {
            player.swing(hand, true);
        }
        return InteractionResult.CONSUME;
    }

    // クリエイティブの人が殴ると、オニヨンへ戻す(ふつうは攻撃が効かない)
    @Override
    public boolean skipAttackInteraction(Entity attacker) {
        if (attacker instanceof Player p && p.getAbilities().instabuild && !this.level().isClientSide) {
            this.returnToOnion();
        }
        return true;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isPickable() {
        return this.isAlive();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return true;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "controller", 0,
                state -> state.setAndContinue(this.isPlanted() ? IDLE_ANIM : FALL_ANIM)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    @Override
    public double getBoneResetTime() {
        return BONE_RESET_TICKS;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) {
            this.owner = tag.getUUID("Owner");
        }
        PikminColor color = PikminColor.fromId(tag.getString("Color"));   // 色は名前で保存(並び順が変わってもよいように)
        this.entityData.set(COLOR, (color != null ? color : PikminColor.RED).ordinal());
        this.entityData.set(STAGE, tag.getInt("Stage"));
        this.entityData.set(PLANTED, tag.getBoolean("Planted"));
        this.growTicks = tag.getInt("GrowTicks");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.owner != null) {
            tag.putUUID("Owner", this.owner);
        }
        tag.putString("Color", this.getColor().getId());
        tag.putInt("Stage", this.getStage());
        tag.putBoolean("Planted", this.isPlanted());
        tag.putInt("GrowTicks", this.growTicks);
    }
}
