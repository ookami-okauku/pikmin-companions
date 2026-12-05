package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;

public class GlowPelletEntity extends Mob {
    private static final long NIGHT_START = 13000L;     // 夜の始まり
    private static final long NIGHT_END = 23000L;       // 夜の終わり(朝)
    private static final double PICKUP_RANGE = 0.6D;    // 拾える距離
    private static final int SPAWN_RARITY = 3;          // 大きいほど出にくい(1/N)

    public GlowPelletEntity(EntityType<? extends GlowPelletEntity> type, Level level) {
        super(type, level);
        this.setGlowingTag(true);   // 輪郭が光って、見つけやすい
    }

    // 夜かどうか(天気に関係なく、時刻で決める)
    public static boolean isNightTime(Level level) {
        if (level.dimensionType().hasFixedTime()) {
            return false;
        }
        long t = level.getDayTime() % 24000L;
        return t >= NIGHT_START && t < NIGHT_END;
    }

    // 自然に出る条件: 夜・空が見える・足もとが固い・確率
    public static boolean checkSpawn(EntityType<GlowPelletEntity> type, ServerLevelAccessor level,
                                     MobSpawnType reason, BlockPos pos, RandomSource random) {
        if (reason != MobSpawnType.NATURAL) {
            return true;   // コマンドなどで出すときは、条件なし
        }
        BlockPos below = pos.below();
        return isNightTime(level.getLevel())
                && level.canSeeSky(pos)
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
                && random.nextInt(SPAWN_RARITY) == 0;
    }

    @Override
    public void aiStep() {
        super.aiStep();

        if (this.level().isClientSide) {
            if (this.random.nextInt(8) == 0) {
                this.level().addParticle(ParticleTypes.END_ROD,
                        this.getRandomX(0.4D), this.getY() + 0.3D + this.random.nextDouble() * 0.4D,
                        this.getRandomZ(0.4D), 0.0D, 0.01D, 0.0D);
            }
            return;
        }

        // 朝になったら、消える
        if (!isNightTime(this.level())) {
            this.vanish();
            return;
        }

        // 近づいたプレイヤーが、拾う(出てから1秒は、拾えない)
        if (this.tickCount < 20) {
            return;
        }
        for (Player player : this.level().getEntitiesOfClass(Player.class,
                this.getBoundingBox().inflate(PICKUP_RANGE),
                p -> p.isAlive() && !p.isSpectator())) {
            this.collect(player);
            return;
        }
    }

    private void vanish() {
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.END_ROD,
                    this.getX(), this.getY() + 0.3D, this.getZ(), 12, 0.2D, 0.2D, 0.2D, 0.03D);
        }
        this.discard();
    }

    private void collect(Player player) {
        ItemStack stack = new ItemStack(PikminOnions.PELLETS.get(PikminColor.GLOW).get());
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4F, 1.4F);
        this.discard();
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!this.level().isClientSide) {
            this.collect(player);
        }
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    // 殴っても、こわれない(/kill などは、効く)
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