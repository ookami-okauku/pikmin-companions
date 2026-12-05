package com.pikmin.companions;

import org.joml.Vector3f;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

// 氷ピクミンが、同じ敵を何回も殴ると、その敵が凍って、数秒間、動けなくなる
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class IceFreeze {

    // 凍るまでの、殴られる回数(氷ピクミン全員の合計)
    public static final int HITS_TO_FREEZE = 50;   // ユーザーの指定(前は6回。速すぎたため)
    // この時間(tick。100 = 5秒)殴られないと、回数は数え直し
    public static final int HIT_WINDOW_TICKS = 100;
    // 凍っている時間(tick。80 = 4秒)
    private static final int FREEZE_TICKS = 80;
    // 解けたあと、また凍らない時間(tick。100 = 5秒)
    private static final int IMMUNE_TICKS = 100;

    // 氷の箱の枠線の粒(淡い水色)
    private static final DustParticleOptions ICE_DUST =
            new DustParticleOptions(new Vector3f(0.55F, 0.85F, 1.0F), 1.5F);
    // 枠線の粒の間隔(ブロック)
    private static final double CAGE_STEP = 0.4D;

    // 敵に覚えさせる記録の名前
    private static final String HITS = "IceHits";
    private static final String HIT_TIME = "IceHitTime";
    private static final String FROZEN_UNTIL = "IceFrozenUntil";
    private static final String IMMUNE_UNTIL = "IceImmuneUntil";
    private static final String WAS_NO_AI = "IceWasNoAi";

    // 氷ピクミンが、敵を殴ったとき
    public static void onHit(LivingEntity target) {
        if (!(target instanceof Mob mob) || mob.level().isClientSide || !canFreeze(mob)) {
            return;
        }
        CompoundTag data = mob.getPersistentData();
        long now = mob.level().getGameTime();
        if (data.getLong(FROZEN_UNTIL) > now || data.getLong(IMMUNE_UNTIL) > now) {
            return;   // 凍っている最中・解けた直後は、数えない
        }

        int hits = (now - data.getLong(HIT_TIME) <= HIT_WINDOW_TICKS) ? data.getInt(HITS) + 1 : 1;
        data.putLong(HIT_TIME, now);
        if (hits < HITS_TO_FREEZE) {
            data.putInt(HITS, hits);
            sendGauge(mob, hits);   // 頭の上の円グラフ(画面側)を進める
            return;
        }
        data.putInt(HITS, 0);
        sendGauge(mob, 0);   // 凍ったら、円グラフは消す
        freeze(mob, data, now);
    }

    // いま、凍っている敵か(チャッピーの振り払いを止めるのに使う)
    public static boolean isFrozen(LivingEntity entity) {
        return entity.getPersistentData().getLong(FROZEN_UNTIL) > entity.level().getGameTime();
    }

    // 敵が見えている人の画面に、凍るまでの回数を知らせる(client/IceFreezeGauge が頭の上に円グラフを描く)
    private static void sendGauge(Mob mob, int hits) {
        PikminNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> mob),
                new IceGaugePacket(mob.getId(), hits));
    }

    // 凍らせる対象か
    private static boolean canFreeze(Mob mob) {
        return mob.isAlive()
                && !(mob instanceof PikminEntity)
                && !(mob instanceof OatchiEntity)
                && !mob.getType().is(Tags.EntityTypes.BOSSES);
    }

    // 凍らせる: AIを止めて(動けない・攻撃できない)、記録を付ける
    private static void freeze(Mob mob, CompoundTag data, long now) {
        data.putBoolean(WAS_NO_AI, mob.isNoAi());   // もともと AI がない敵は、解けても AI なしのまま
        mob.setNoAi(true);
        mob.setTarget(null);
        data.putLong(FROZEN_UNTIL, now + FREEZE_TICKS);

        // 光る輪郭(凍っている間だけ。壁越しでも見える)
        mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, FREEZE_TICKS, 0, false, false));

        mob.level().playSound(null, mob.getX(), mob.getY(), mob.getZ(),
                SoundEvents.PLAYER_HURT_FREEZE, SoundSource.NEUTRAL, 1.0F, 1.0F);
        mob.level().playSound(null, mob.getX(), mob.getY(), mob.getZ(),
                SoundEvents.GLASS_PLACE, SoundSource.NEUTRAL, 1.0F, 0.8F);
        spawnIceParticles(mob, 40);
        spawnIceCage(mob);
    }

    // 凍っている間・解けるときの処理(敵が毎tick呼ぶ)。記録がない敵は、すぐ戻る
    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide) {
            return;
        }
        CompoundTag data = mob.getPersistentData();
        if (!data.contains(FROZEN_UNTIL)) {
            return;
        }

        long now = mob.level().getGameTime();
        if (!mob.isAlive()) {
            data.remove(FROZEN_UNTIL);
            return;
        }
        if (now >= data.getLong(FROZEN_UNTIL)) {
            thaw(mob, data, now);
            return;
        }

        // 凍っている間: 動かない・狙わない・体が震える
        mob.setTarget(null);
        Vec3 v = mob.getDeltaMovement();
        mob.setDeltaMovement(0.0D, v.y, 0.0D);
        if (mob.canFreeze()) {
            mob.setTicksFrozen(mob.getTicksRequiredToFreeze() + 20);
        }

        // 演出: 氷の箱の枠線(2tickごと)・氷のかけら・足元の輪(4tickごと)
        if (mob.tickCount % 2 == 0) {
            spawnIceCage(mob);
        }
        if (mob.tickCount % 4 == 0) {
            spawnIceParticles(mob, 4);
            spawnGroundRing(mob);
        }
    }

    // 解ける: AIを戻して、しばらく凍らないようにする
    private static void thaw(Mob mob, CompoundTag data, long now) {
        if (!data.getBoolean(WAS_NO_AI)) {
            mob.setNoAi(false);
        }
        data.remove(FROZEN_UNTIL);
        data.remove(WAS_NO_AI);
        data.putLong(IMMUNE_UNTIL, now + IMMUNE_TICKS);

        mob.level().playSound(null, mob.getX(), mob.getY(), mob.getZ(),
                SoundEvents.GLASS_BREAK, SoundSource.NEUTRAL, 1.2F, 1.0F);
        spawnIceParticles(mob, 70);
        spawnGroundRing(mob);
    }

    // 体のまわりに、氷のかけらと雪の粒を出す
    private static void spawnIceParticles(Mob mob, int count) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return;
        }
        double w = mob.getBbWidth() * 0.5D;
        double h = mob.getBbHeight() * 0.5D;
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.ICE.defaultBlockState()),
                mob.getX(), mob.getY() + h, mob.getZ(), count, w, h, w, 0.0D);
        level.sendParticles(ParticleTypes.SNOWFLAKE,
                mob.getX(), mob.getY() + h, mob.getZ(), Math.max(3, count / 2), w, h, w, 0.03D);
    }

    // 体のまわりに、氷の箱の枠線(淡い水色の粒)を出す
    private static void spawnIceCage(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return;
        }
        AABB b = mob.getBoundingBox().inflate(0.15D);
        double[] xs = {b.minX, b.maxX};
        double[] ys = {b.minY, b.maxY};
        double[] zs = {b.minZ, b.maxZ};

        // 縦の4本
        for (double x : xs) {
            for (double z : zs) {
                for (double y = b.minY; y <= b.maxY; y += CAGE_STEP) {
                    cageDot(level, x, y, z);
                }
            }
        }
        // 上の面と下の面の縁(横の8本)
        for (double y : ys) {
            for (double z : zs) {
                for (double x = b.minX; x <= b.maxX; x += CAGE_STEP) {
                    cageDot(level, x, y, z);
                }
            }
            for (double x : xs) {
                for (double z = b.minZ; z <= b.maxZ; z += CAGE_STEP) {
                    cageDot(level, x, y, z);
                }
            }
        }
    }

    private static void cageDot(ServerLevel level, double x, double y, double z) {
        level.sendParticles(ICE_DUST, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
    }

    // 足元に、雪の粒の輪を出す
    private static void spawnGroundRing(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return;
        }
        double radius = mob.getBbWidth() * 0.5D + 0.35D;
        int points = 12;
        for (int i = 0; i < points; i++) {
            double angle = i * Math.PI * 2.0D / points;
            level.sendParticles(ParticleTypes.SNOWFLAKE,
                    mob.getX() + Math.cos(angle) * radius, mob.getY() + 0.05D,
                    mob.getZ() + Math.sin(angle) * radius,
                    1, 0.0D, 0.1D, 0.0D, 0.02D);
        }
    }
}