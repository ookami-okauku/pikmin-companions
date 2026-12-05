package com.pikmin.companions;

import net.minecraft.core.particles.ParticleTypes;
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

// 大地のエキスの卵: 地下に自然に出る。右クリックすると、大地のエキスが1〜3個出て、卵は消える
public class NectarEggEntity extends Mob implements GeoEntity {
    private static final int MIN_AMOUNT = 1;   // 出るエキスの最小の数
    private static final int MAX_AMOUNT = 3;   // 出るエキスの最大の数
    private static final int SPRAY_CHANCE = 10;   // スプレーが出る確率(1/N。大きいほど出にくい)

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public NectarEggEntity(EntityType<? extends NectarEggEntity> type, Level level) {
        super(type, level);
    }

    // アニメーションは、ありません(動かない卵)
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (this.level().isClientSide) {
            return InteractionResult.SUCCESS;
        }

        int amount = MIN_AMOUNT + this.random.nextInt(MAX_AMOUNT - MIN_AMOUNT + 1);
        this.spawnAtLocation(new ItemStack(PikminOnions.NECTAR.get(), amount), 0.3F);

        // まれに(10%)、ゲキカラスプレーも、1〜3個出る
        if (this.random.nextInt(SPRAY_CHANCE) == 0) {
            int spray = 1 + this.random.nextInt(3);
            this.spawnAtLocation(new ItemStack(PikminOnions.SPICY_SPRAY.get(), spray), 0.3F);
        }

        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                    this.getX(), this.getY() + 0.5D, this.getZ(),
                    8, 0.3D, 0.3D, 0.3D, 0.0D);
        }
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.TURTLE_EGG_BREAK, SoundSource.NEUTRAL, 1.0F, 1.0F);

        this.discard();
        return InteractionResult.CONSUME;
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

    // ---- どうくつの卵(入るたびに置き直す。CaveTravel.placeNectarEggs) ----

    // ★どうくつの卵が、古い回のものかを調べる間かく(tick。20 = 1秒)
    private static final int CAVE_CHECK_INTERVAL = 20;
    private static final String CAVE_VISIT_KEY = "CaveVisit";

    // どうくつに置いたときの、その階の「入った回」の番号(-1 = どうくつで置いた卵ではない。消さない)
    private int caveVisit = -1;

    public void setCaveVisit(int visit) {
        this.caveVisit = visit;
    }

    @Override
    public void tick() {
        super.tick();
        // 前の回に置いた卵は消す(その階に、また入り直したので、新しい卵が置かれている)
        if (this.caveVisit >= 0 && this.tickCount % CAVE_CHECK_INTERVAL == 0
                && this.level() instanceof ServerLevel cave && CaveTravel.isCave(cave)
                && CaveHoleData.get(cave).getEggVisit(this.getBlockX(), this.getBlockZ()) != this.caveVisit) {
            this.discard();
        }
    }

    @Override
    public void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt(CAVE_VISIT_KEY, this.caveVisit);
    }

    @Override
    public void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.caveVisit = tag.contains(CAVE_VISIT_KEY) ? tag.getInt(CAVE_VISIT_KEY) : -1;
    }
}