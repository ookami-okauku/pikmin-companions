package com.pikmin.companions;

import java.util.HashSet;
import java.util.Set;

import org.joml.Vector3f;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

// 落石(2×2×2 ブロック)。クイーンチャッピーが転がって壁に当たったとき、近くのプレイヤーの真上から落ちてくる。
// まず「予告」: 落ちる場所(そのときのプレイヤーの位置。あとから追いかけない)の地面に赤い四角の枠を出し、
// 天井から石の粉を降らせる。予告の間、落石は見えず動かない。WARN_TICKS たったら落ち始める。
// 落ちている間に触れたプレイヤー・オッチンにダメージ、ピクミン(岩ピクミン以外)はつぶれる。
// 地面に着いたら、石の破片と音を出して消える(ブロックは壊さない・置かない)
// 見た目はユーザーの依頼で作ったモデル(geo/falling_rock・textures/entity/falling_rock、EmpressBulblaxClient.RockRenderer)
public class FallingRockEntity extends Entity implements GeoEntity {

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    // アニメはない(落ちている間の回転は、画面側でプログラムで回す)
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    // ---- ★落石の設定 ----
    public static final double FALL_HEIGHT = 12.0D;          // プレイヤーの足もとから、どれだけ上に出すか(ブロック。天井が低ければ、その下)
    private static final double MIN_HEIGHT = 3.0D;           // これより低い所にしか出せないときは、出さない(ブロック)
    private static final double SPAWN_SEARCH_STEP = 0.5D;    // 出す高さを探すときの、1歩の細かさ(ブロック)
    private static final double GRAVITY = 0.06D;             // 重力(ブロック/tick²)
    private static final double MAX_FALL_SPEED = 2.0D;       // いちばん速い落ちる速さ(ブロック/tick)
    private static final float PLAYER_DAMAGE = 8.0F;         // プレイヤー・オッチンへのダメージ(8 = ハート4個)
    private static final float PIKMIN_CRUSH_DAMAGE = 1000.0F; // ピクミンへのダメージ(つぶれる)
    private static final int MAX_LIFE_TICKS = 200;           // 落ち始めてから、地面に着かなくても、この時間で消える(tick)
    private static final int IMPACT_PARTICLES = 60;          // 着いたときの石の破片の数
    private static final float IMPACT_VOLUME = 2.0F;         // 着いたときの音の大きさ

    // ---- ★予告(落ちる場所の表示) ----
    private static final int WARN_TICKS = 60;                // 予告を出してから落ち始めるまで(tick。60 = 3秒。落ちるのにさらに約1秒)
    private static final int WARN_FAST_TICKS = 20;           // 落ちる前の、この時間(tick)は、枠の点滅を速くする
    private static final int MARK_INTERVAL = 4;              // 枠を出す間隔(tick。最後の WARN_FAST_TICKS の間は半分)
    private static final double MARK_HALF = 1.0D;            // 枠の半分の大きさ(ブロック。落石と同じ 2×2)
    private static final int MARK_POINTS_PER_SIDE = 6;       // 枠の1辺の粒の数
    private static final Vector3f MARK_COLOR = new Vector3f(1.0F, 0.15F, 0.1F);   // 枠の色(赤)
    private static final float MARK_SIZE = 1.5F;             // 枠の粒の大きさ
    private static final int DUST_PER_TICK = 2;              // 天井から降る石の粉の数(tickごと)
    private static final double GROUND_SEARCH = 16.0D;       // 枠を出す地面を、プレイヤーの足もとから下へ探す距離(ブロック)

    // 予告中か(画面側にも伝える。予告中は落石を描かない)
    private static final EntityDataAccessor<Boolean> WARNING =
            SynchedEntityData.defineId(FallingRockEntity.class, EntityDataSerializers.BOOLEAN);

    private final Set<Integer> hitIds = new HashSet<>();     // もうダメージを与えた相手(1つの落石で1回だけ)
    private double markY = Double.NaN;                       // 枠を出す地面の高さ(サーバー側)
    private int warnTicks = 0;                               // 予告の経過tick
    private int fallTicks = 0;                               // 落ち始めてからの経過tick

    public FallingRockEntity(EntityType<? extends FallingRockEntity> type, Level level) {
        super(type, level);
    }

    // プレイヤーの真上に落石を出す(天井・壁にめりこまない高さを探す)。まずは予告から。出せたら true
    public static boolean dropAbove(ServerLevel level, Player player) {
        return dropAt(level, player.getX(), player.getY(), player.getZ());
    }

    // (x, z) の、高さ baseY の上に落石を出す(予告の枠は、その下の地面)
    public static boolean dropAt(ServerLevel level, double x, double baseY, double z) {
        FallingRockEntity rock = EmpressBulblaxes.FALLING_ROCK.get().create(level);
        if (rock == null) {
            return false;
        }
        double bestY = Double.NaN;
        // 足もとの少し上から上へ、2×2×2 が入る間だけのぼる。天井に当たったら、そこまで
        for (double h = MIN_HEIGHT; h <= FALL_HEIGHT; h += SPAWN_SEARCH_STEP) {
            rock.setPos(x, baseY + h, z);
            if (!level.noCollision(rock, rock.getBoundingBox())) {
                break;
            }
            bestY = baseY + h;
        }
        if (Double.isNaN(bestY)) {
            return false;   // 天井が低すぎる・まわりが壁で、出す場所がない
        }
        rock.setPos(x, bestY, z);
        rock.markY = findGround(level, x, baseY, z);
        level.playSound(null, x, bestY, z, SoundEvents.GRAVEL_BREAK, SoundSource.HOSTILE, 1.5F, 0.6F);
        return level.addFreshEntity(rock);
    }

    // 足もとから下の、いちばん近い地面の高さ(なければ、足もとの高さ)
    private static double findGround(ServerLevel level, double x, double y, double z) {
        Vec3 from = new Vec3(x, y + 0.1D, z);
        Vec3 to = new Vec3(x, y - GROUND_SEARCH, z);
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getLocation().y : y;
    }

    public boolean isWarning() {
        return this.entityData.get(WARNING);
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(WARNING, true);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    // 保存しない(読みこみ直したときに、空中に残らないように)
    @Override
    public boolean shouldBeSaved() {
        return false;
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

        // 予告中: 動かない。サーバーは枠と石の粉を出して、時間が来たら落とし始める
        if (this.isWarning()) {
            this.setDeltaMovement(Vec3.ZERO);
            if (!this.level().isClientSide) {
                this.tickWarning();
            }
            return;
        }

        // まっすぐ下へ落ちる(両側で同じ計算をして、なめらかに見せる)
        double vy = Math.max(this.getDeltaMovement().y - GRAVITY, -MAX_FALL_SPEED);
        this.setDeltaMovement(0.0D, vy, 0.0D);
        this.move(MoverType.SELF, this.getDeltaMovement());

        if (this.level().isClientSide) {
            return;
        }

        this.hitEntities();

        if (this.onGround() || this.verticalCollision) {
            this.impact();
        } else if (++this.fallTicks > MAX_LIFE_TICKS) {
            this.discard();
        }
    }

    private void tickWarning() {
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        this.warnTicks++;
        int left = WARN_TICKS - this.warnTicks;
        int interval = left <= WARN_FAST_TICKS ? Math.max(1, MARK_INTERVAL / 2) : MARK_INTERVAL;
        if (this.warnTicks % interval == 0) {
            this.showMark(level);
        }
        // 天井(落石の下の面のあたり)から、石の粉が降る
        level.sendParticles(new BlockParticleOption(ParticleTypes.FALLING_DUST, Blocks.STONE.defaultBlockState()),
                this.getX(), this.getY(), this.getZ(), DUST_PER_TICK, MARK_HALF * 0.6D, 0.0D, MARK_HALF * 0.6D, 0.0D);
        if (left <= 0) {
            this.entityData.set(WARNING, false);
            level.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.STONE_BREAK, SoundSource.HOSTILE, 1.5F, 0.5F);
        }
    }

    // 落ちる場所の地面に、2×2 の赤い四角の枠を出す
    private void showMark(ServerLevel level) {
        double y = (Double.isNaN(this.markY) ? this.getY() : this.markY) + 0.1D;
        DustParticleOptions dust = new DustParticleOptions(MARK_COLOR, MARK_SIZE);
        double x0 = this.getX() - MARK_HALF;
        double z0 = this.getZ() - MARK_HALF;
        double side = MARK_HALF * 2.0D;
        for (int i = 0; i <= MARK_POINTS_PER_SIDE; i++) {
            double t = side * i / MARK_POINTS_PER_SIDE;
            level.sendParticles(dust, x0 + t, y, z0, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            level.sendParticles(dust, x0 + t, y, z0 + side, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            level.sendParticles(dust, x0, y, z0 + t, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            level.sendParticles(dust, x0 + side, y, z0 + t, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
        // 真ん中にもバツ印
        for (int i = 1; i < MARK_POINTS_PER_SIDE; i++) {
            double t = side * i / MARK_POINTS_PER_SIDE;
            level.sendParticles(dust, x0 + t, y, z0 + t, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            level.sendParticles(dust, x0 + t, y, z0 + side - t, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
    }

    // 落石に触れた相手にダメージ(1つの落石につき、1回だけ)
    private void hitEntities() {
        AABB box = this.getBoundingBox();
        for (LivingEntity e : this.level().getEntitiesOfClass(LivingEntity.class, box, FallingRockEntity::canHit)) {
            if (!this.hitIds.add(e.getId())) {
                continue;
            }
            float damage = e instanceof PikminEntity ? PIKMIN_CRUSH_DAMAGE : PLAYER_DAMAGE;
            e.hurt(this.damageSources().fallingBlock(this), damage);
        }
    }

    // 当たる相手: プレイヤー・オッチン・ピクミン(岩ピクミンはつぶれない)・見張り砲台(ダメージはプレイヤーと同じ)
    private static boolean canHit(LivingEntity e) {
        if (!e.isAlive() || e instanceof RockPikminEntity) {
            return false;
        }
        if (e instanceof Player player) {
            return !player.isSpectator();
        }
        return e instanceof PikminEntity || e instanceof OatchiEntity || e instanceof SentryTurretEntity;
    }

    // 地面に着いた: 石の破片と音を出して消える
    private void impact() {
        this.hitEntities();   // 着いた瞬間に重なっている相手にも当てる
        if (this.level() instanceof ServerLevel level) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.COBBLESTONE.defaultBlockState()),
                    this.getX(), this.getY() + 0.5D, this.getZ(), IMPACT_PARTICLES, 0.8D, 0.4D, 0.8D, 0.15D);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.STONE.defaultBlockState()),
                    this.getX(), this.getY() + 0.5D, this.getZ(), IMPACT_PARTICLES / 2, 0.8D, 0.4D, 0.8D, 0.15D);
            level.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.STONE_BREAK, SoundSource.HOSTILE, IMPACT_VOLUME, 0.6F);
            level.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, IMPACT_VOLUME * 0.4F, 1.4F);
        }
        this.discard();
    }
}
