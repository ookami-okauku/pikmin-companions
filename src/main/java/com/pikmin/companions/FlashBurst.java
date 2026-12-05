package com.pikmin.companions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.joml.Vector3f;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

// フラッシュバースト: ヒカリピクミンが1つの光の塊になって飛び、はじけた場所のまわりの敵を止める
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class FlashBurst {

    // 使ったあとのクールタイム(tick。300tick = 15秒)
    public static final int COOLDOWN_TICKS = 300;

    // 敵を止める範囲(球の半径。ブロック)
    private static final double RADIUS = 10.0D;

    // 参加できるヒカリピクミンの最大数(玉の大きさ・止める時間の、いちばん大きい側)
    private static final int MAX_PIKMIN = 100;

    // 止める時間(秒)の基準: 1匹=1.5秒、10匹=2秒、そのあと10匹ごとに0.5秒(100匹=6.5秒)。間は直線でつなぐ
    private static final double STUN_SECONDS_ONE = 1.5D;
    private static final double STUN_SECONDS_TEN = 2.0D;
    private static final double STUN_SECONDS_PER_PIKMIN = 0.05D;   // 10匹をこえた分、1匹ごと

    // 光の塊の速さ(ブロック/tick)、落ちる強さ、飛ぶ時間の上限(tick)
    private static final double SPEED = 0.8D;
    private static final double GRAVITY = 0.015D;
    private static final int MAX_FLIGHT_TICKS = 60;

    // 光の塊の大きさ(光の粒の広がり)・光の粒の大きさ・敵への当たり判定の半径。
    // 参加するヒカリピクミンが1匹のとき=最小、100匹のとき=最大
    private static final double BALL_SPREAD_MIN = 0.15D;
    private static final double BALL_SPREAD_MAX = 1.0D;
    private static final float BALL_DUST_SIZE_MIN = 1.5F;
    private static final float BALL_DUST_SIZE_MAX = 3.5F;
    private static final double BALL_HIT_RADIUS_MIN = 0.5D;
    private static final double BALL_HIT_RADIUS_MAX = 1.0D;

    // ためている間、光の塊が浮かぶ高さ(プレイヤーの頭の上。ブロック)
    private static final double HELD_ABOVE_HEAD = 1.3D;

    // 玉が大きいほど、さらに高く浮かべる(玉の広がり1あたりに、足す高さ。ブロック)
    private static final double HELD_HEIGHT_PER_SPREAD = 2.0D;

    // 飛び散るときの、横の速さ(最小・最大)と、上向きの速さ
    private static final double SCATTER_MIN = 0.45D;
    private static final double SCATTER_MAX = 0.8D;
    private static final double SCATTER_UP = 0.45D;

    // 光の色(#8DF00C)
    private static final int COLOR = 0x8DF00C;
    private static final Vector3f DUST_COLOR =
            new Vector3f(0x8D / 255.0F, 0xF0 / 255.0F, 0x0C / 255.0F);

    // 準備完了で、プレイヤーの頭の上に浮かんでいる光の塊
    private static class Held {
        final ServerPlayer player;
        final List<GlowPikminEntity> pikmin;
        int age = 0;

        Held(ServerPlayer player, List<GlowPikminEntity> pikmin) {
            this.player = player;
            this.pikmin = pikmin;
        }
    }

    private static final Map<UUID, Held> HELD = new HashMap<>();

    // 飛んでいる最中の光の塊
    private static final List<FlashBurst> ACTIVE = new ArrayList<>();

    // プレイヤーごとの、次に使えるようになる時刻(サーバーのtick)
    private static final Map<UUID, Integer> READY_TICK = new HashMap<>();

    // 止まっている敵(攻撃も止める)。UUID → 止まり終わる時刻
    private static final Map<UUID, Integer> STUNNED_UNTIL = new HashMap<>();
    private static final List<Mob> STUNNED_MOBS = new ArrayList<>();

    private final ServerLevel level;
    private final List<GlowPikminEntity> pikmin;
    private final int count;        // 参加している数(発動したときの数)
    private final int stunTicks;    // この数で決まる、敵を止める時間
    private Vec3 pos;
    private Vec3 velocity;
    private int age = 0;

    private FlashBurst(ServerLevel level, List<GlowPikminEntity> pikmin, Vec3 pos, Vec3 velocity) {
        this.level = level;
        this.pikmin = pikmin;
        this.count = pikmin.size();
        this.stunTicks = stunTicksFor(this.count);
        this.pos = pos;
        this.velocity = velocity;
    }

    // 参加している数 → 敵を止める時間(tick)
    public static int stunTicksFor(int count) {
        double seconds;
        if (count <= 10) {
            // 1匹=1.5秒 → 10匹=2秒
            seconds = STUN_SECONDS_ONE
                    + (Math.max(count, 1) - 1) * ((STUN_SECONDS_TEN - STUN_SECONDS_ONE) / 9.0D);
        } else {
            // 10匹=2秒 → 100匹=6.5秒(10匹ごとに0.5秒)
            seconds = STUN_SECONDS_TEN
                    + (Math.min(count, MAX_PIKMIN) - 10) * STUN_SECONDS_PER_PIKMIN;
        }
        return (int) Math.round(seconds * 20.0D);
    }

    // 参加している数 → 大きさの割合(1匹 = 0、100匹 = 1)
    private static double sizeRatio(int count) {
        return Math.max(0.0D, Math.min(1.0D, (count - 1) / (double) (MAX_PIKMIN - 1)));
    }

    private static double lerp(double min, double max, double ratio) {
        return min + (max - min) * ratio;
    }

    // クールタイムの残り(tick)。使えるときは 0
    public static int cooldownRemaining(ServerPlayer player) {
        Integer ready = READY_TICK.get(player.getUUID());
        return ready == null ? 0 : Math.max(0, ready - player.server.getTickCount());
    }

    // 準備完了の光の塊を、持っているか
    public static boolean isHolding(ServerPlayer player) {
        return HELD.containsKey(player.getUUID());
    }

    // 準備完了: ヒカリピクミンが消えて、プレイヤーの頭の上の光の塊になる
    public static void gather(ServerPlayer player, List<GlowPikminEntity> list) {
        for (GlowPikminEntity glow : list) {
            glow.beginFlashMerge();
        }
        HELD.put(player.getUUID(), new Held(player, new ArrayList<>(list)));
    }

    // 発動: 持っている光の塊を、照準の向きに飛ばす。参加した数を返す(0なら、飛ばなかった)
    public static int launchHeld(ServerPlayer player) {
        Held held = HELD.remove(player.getUUID());
        if (held == null) {
            return 0;
        }
        List<GlowPikminEntity> alive = new ArrayList<>();
        for (GlowPikminEntity glow : held.pikmin) {
            if (glow.isAlive() && !glow.isRemoved()) {
                alive.add(glow);
            }
        }
        if (alive.isEmpty()) {
            return 0;
        }

        Vec3 look = player.getLookAngle();
        ACTIVE.add(new FlashBurst(player.serverLevel(), alive,
                player.getEyePosition().add(look.scale(1.5D)), look.scale(SPEED)));
        READY_TICK.put(player.getUUID(), player.server.getTickCount() + COOLDOWN_TICKS);

        // 画面に、クールタイムを知らせる
        PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new FlashCooldownPacket(COOLDOWN_TICKS));
        return alive.size();
    }

    // 発動せずにやめたとき: ヒカリピクミンを、元の場所に戻す
    private static void cancel(Held held) {
        for (GlowPikminEntity glow : held.pikmin) {
            if (glow.isAlive() && !glow.isRemoved()) {
                glow.cancelFlashMerge();
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        int now = server.getTickCount();

        // 頭の上に浮かんでいる光の塊
        Iterator<Held> heldIt = HELD.values().iterator();
        while (heldIt.hasNext()) {
            Held held = heldIt.next();
            ServerPlayer player = held.player;
            boolean stillCharging = player.isAlive() && !player.isRemoved() && !player.hasDisconnected()
                    && player.isUsingItem()
                    && player.getUseItem().getItem() instanceof PikminChargeItem;
            if (!stillCharging) {
                cancel(held);       // 笛を持ち替えた・ログアウトした等
                heldIt.remove();
                continue;
            }
            held.age++;
            if (held.age % 100 == 0) {
                for (GlowPikminEntity glow : held.pikmin) {
                    glow.keepFlashMerged();
                }
            }
            // 玉の大きさに合わせて、浮かぶ高さを上げる(大きい玉が、視界をふさがないように)
            double heldSpread = lerp(BALL_SPREAD_MIN, BALL_SPREAD_MAX, sizeRatio(held.pikmin.size()));
            spawnBall(player.serverLevel(),
                    player.position().add(0.0D,
                            player.getBbHeight() + HELD_ABOVE_HEAD + heldSpread * HELD_HEIGHT_PER_SPREAD, 0.0D),
                    held.pikmin.size());
        }

        // 飛んでいる光の塊
        if (!ACTIVE.isEmpty()) {
            ACTIVE.removeIf(FlashBurst::tick);
        }

        // 止まっている敵: 狙いを外し続けて、攻撃させない
        if (!STUNNED_MOBS.isEmpty()) {
            STUNNED_MOBS.removeIf(mob -> {
                Integer until = STUNNED_UNTIL.get(mob.getUUID());
                if (until == null || now >= until || !mob.isAlive() || mob.isRemoved()) {
                    STUNNED_UNTIL.remove(mob.getUUID());
                    return true;
                }
                mob.setTarget(null);
                mob.getNavigation().stop();
                if (mob instanceof Creeper creeper) {
                    creeper.setSwellDir(-1);   // 爆発のふくらみを戻す
                }
                return false;
            });
        }
    }

    // いま、フラッシュバーストで止まっている敵か(チャッピーの振り払いを止めるのに使う)
    public static boolean isStunned(Entity entity) {
        return STUNNED_UNTIL.containsKey(entity.getUUID());
    }

    // 止まっている敵が与えるダメージ(殴り・矢・爆発)は、無効にする
    @SubscribeEvent
    public static void onLivingAttack(LivingAttackEvent event) {
        Entity attacker = event.getSource().getEntity();
        if (attacker != null && STUNNED_UNTIL.containsKey(attacker.getUUID())) {
            event.setCanceled(true);
        }
    }

    // ワールドを閉じるとき: 途中のものを片づけて、ピクミンを元に戻す
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (Held held : HELD.values()) {
            cancel(held);
        }
        HELD.clear();
        for (FlashBurst burst : ACTIVE) {
            burst.burst(burst.pos);
        }
        ACTIVE.clear();
        READY_TICK.clear();
        STUNNED_UNTIL.clear();
        STUNNED_MOBS.clear();
    }

    // 1tick進める。はじけたら true
    private boolean tick() {
        this.age++;
        Vec3 next = this.pos.add(this.velocity);

        // 読み込まれていない場所へは進まない
        if (!this.level.isLoaded(BlockPos.containing(next))) {
            this.burst(this.pos);
            return true;
        }

        // ブロックに当たったら、その少し手前ではじける
        BlockHitResult hit = this.level.clip(new ClipContext(this.pos, next,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this.pikmin.get(0)));
        if (hit.getType() != HitResult.Type.MISS) {
            this.burst(hit.getLocation().subtract(this.velocity.normalize().scale(0.3D)));
            return true;
        }

        // 敵に当たったら、そこではじける
        // (中立mob は、ヒカリピクミンの持ち主の「ピクミンの設定」しだい)
        // (クイーンチャッピーは、体の一部(頭・おしりなど)に触れても当たる)
        List<Mob> touched = EmpressBulblaxEntity.hitsIn(this.level, Mob.class,
                new AABB(this.pos, next).inflate(
                        lerp(BALL_HIT_RADIUS_MIN, BALL_HIT_RADIUS_MAX, sizeRatio(this.count))),
                m -> PikminSettings.isAttackTarget(this.pikmin.get(0), m));
        if (!touched.isEmpty()) {
            this.burst(next);
            return true;
        }

        this.pos = next;
        this.velocity = this.velocity.add(0.0D, -GRAVITY, 0.0D);
        spawnBall(this.level, this.pos, this.count);

        if (this.age >= MAX_FLIGHT_TICKS) {
            this.burst(this.pos);
            return true;
        }
        return false;
    }

    // 光の塊(緑と白の光の粒)。参加している数が多いほど、大きくて、粒も多い
    private static void spawnBall(ServerLevel level, Vec3 at, int count) {
        double ratio = sizeRatio(count);
        double spread = lerp(BALL_SPREAD_MIN, BALL_SPREAD_MAX, ratio);
        float dustSize = (float) lerp(BALL_DUST_SIZE_MIN, BALL_DUST_SIZE_MAX, ratio);
        int dustCount = 8 + (int) (72 * ratio);
        int rodCount = 2 + (int) (18 * ratio);
        level.sendParticles(new DustParticleOptions(DUST_COLOR, dustSize),
                at.x, at.y, at.z, dustCount, spread, spread, spread, 0.0D);
        level.sendParticles(ParticleTypes.END_ROD,
                at.x, at.y, at.z, rodCount, spread, spread, spread, 0.01D);
    }

    // はじける: 光と音、範囲内の敵を止める、ヒカリピクミンを飛び散らせる
    private void burst(Vec3 point) {
        // 光と音
        this.level.sendParticles(ParticleTypes.FLASH, point.x, point.y, point.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        this.level.sendParticles(ParticleTypes.END_ROD, point.x, point.y, point.z, 80, 0.3D, 0.3D, 0.3D, 0.5D);
        this.level.sendParticles(new DustParticleOptions(DUST_COLOR, 2.0F),
                point.x, point.y, point.z, 60, 1.5D, 1.5D, 1.5D, 0.0D);
        ShockwaveRings.spawn(this.level, point.x, point.y + 0.1D, point.z, RADIUS, COLOR);
        this.level.playSound(null, point.x, point.y, point.z,
                SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.NEUTRAL, 2.0F, 1.2F);
        this.level.playSound(null, point.x, point.y, point.z,
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL, 2.0F, 0.8F);

        // 球の範囲内の敵を、動けなくする(攻撃も止める。輪郭の光も付ける)
        int until = this.level.getServer().getTickCount() + this.stunTicks;
        double radiusSqr = RADIUS * RADIUS;
        // (中立mob は、ヒカリピクミンの持ち主の「ピクミンの設定」しだい)
        // (体が箱でできているボスは、体の箱が範囲に触れたときだけ。本体の箱は足もとなので使わない)
        List<Mob> enemies = EmpressBulblaxEntity.hitsIn(this.level, Mob.class,
                new AABB(point, point).inflate(RADIUS),
                m -> PikminSettings.isAttackTarget(this.pikmin.get(0), m)
                        && (m instanceof MultiBoxBody
                            || m.position().add(0.0D, m.getBbHeight() * 0.5D, 0.0D).distanceToSqr(point) <= radiusSqr));
        for (Mob enemy : enemies) {
            PurpleShockwave.applyTo(this.level, this.pikmin.get(0), enemy, 0.0F, this.stunTicks, false);
            enemy.addEffect(new MobEffectInstance(MobEffects.GLOWING, this.stunTicks, 0, false, false));
            enemy.setTarget(null);
            if (STUNNED_UNTIL.put(enemy.getUUID(), until) == null) {
                STUNNED_MOBS.add(enemy);
            }
        }

        // ヒカリピクミンを、四方八方に飛び散らせる
        Vec3 back = this.velocity.lengthSqr() > 1.0E-4D
                ? this.velocity.normalize().scale(-1.0D)
                : new Vec3(0.0D, 1.0D, 0.0D);
        int count = this.pikmin.size();
        for (int i = 0; i < count; i++) {
            GlowPikminEntity glow = this.pikmin.get(i);
            if (!glow.isAlive() || glow.isRemoved()) {
                continue;   // 飛んでいる間に、ヒカリヅカに戻された等
            }
            double angle = (i / (double) count) * Math.PI * 2.0D
                    + this.level.random.nextDouble() * 0.4D;
            double speed = SCATTER_MIN + this.level.random.nextDouble() * (SCATTER_MAX - SCATTER_MIN);
            Vec3 spot = this.freeSpot(glow, point, back);
            glow.endFlashMerge(spot, new Vec3(Math.cos(angle) * speed, SCATTER_UP, Math.sin(angle) * speed));
        }
    }

    // はじけた場所の近くで、ピクミンが壁に埋まらない場所を探す
    private Vec3 freeSpot(GlowPikminEntity glow, Vec3 point, Vec3 back) {
        for (int i = 0; i <= 6; i++) {
            Vec3 c = point.add(back.scale(i * 0.25D));
            for (double up : new double[] {0.1D, 0.5D, 1.0D}) {
                AABB box = glow.getBoundingBox().move(
                        c.x - glow.getX(), c.y + up - glow.getY(), c.z - glow.getZ());
                if (this.level.noCollision(glow, box)) {
                    return new Vec3(c.x, c.y + up, c.z);
                }
            }
        }
        return point.add(0.0D, 0.1D, 0.0D);
    }
}