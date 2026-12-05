package com.pikmin.companions;

import javax.annotation.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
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

// 洞窟のギミック「壊す壁」(ユーザーの指定: 動かない生き物として作る)。横3 × 高さ3 × 厚さ1。
// 向き(FACING = 壁の表の向き)に合わせて当たり判定を横長にする(makeBoundingBox)。通りぬけられない(canBeCollidedWith)。
// 種類(Kind)ごとに、体力と、ダメージを受ける相手がちがう:
//   砂の壁: どのピクミンでも・バクダン岩。石の壁: バクダン岩だけ(3回。ユーザーの指定)。
//   水晶の壁: 岩ピクミン・バクダン岩(2回)。電気の壁: 黄ピクミンだけ。黄以外のピクミンが触れると、しびれて倒れ、
//   5秒のうちにピクミンホイッスルで呼ばないと死ぬ(PikminEntity.electrocute)。プレイヤー・オッチンは少しダメージ。
// プレイヤー(サバイバル)の攻撃・火・落下などは効かない。クリエイティブのプレイヤーが殴ると、すぐ壊れる(かたづけ用)
public class BreakableWallEntity extends Mob implements GeoEntity, PikminObstacle {

    // ★壁の大きさ(ブロック): 横・高さ・厚さ
    public static final float WALL_WIDTH = 3.0F;
    public static final float WALL_HEIGHT = 3.0F;
    public static final float WALL_THICKNESS = 1.0F;
    // ★当たったとき・壊れたときに出す、かけらのパーティクルの数
    private static final int HIT_PARTICLES = 8;
    private static final int BREAK_PARTICLES = 120;
    // ★壊せない攻撃がはじかれたときの音: 次に鳴らすまでの間(tick)・大きさ・火花の数
    private static final int DENY_SOUND_INTERVAL = 6;
    private static final float DENY_VOLUME = 0.8F;
    private static final int DENY_PARTICLES = 4;
    // ★電気の壁: しびれる距離(壁の当たり判定から)・プレイヤーとオッチンへのダメージ・いつもの火花の間かく(tick)と数・バチッの音の大きさ
    private static final double SHOCK_REACH = 0.3D;
    private static final float SHOCK_DAMAGE = 2.0F;
    private static final int SPARK_INTERVAL = 4;
    private static final int SPARK_COUNT = 3;
    private static final float ZAP_VOLUME = 0.9F;
    // ★電気の壁にぶつかったときに吹き飛ぶ強さ(横の速さ・上の速さ): ピクミン・プレイヤーとオッチン
    private static final double FLING_PIKMIN_SPEED = 0.7D;
    private static final double FLING_PIKMIN_UP = 0.45D;
    private static final double FLING_OTHER_SPEED = 0.6D;
    private static final double FLING_OTHER_UP = 0.35D;

    // 壁の種類(体力・見た目と音のブロック)。★体力はここ
    public enum Kind {
        // 登録名・モデルの名前・体力・かけらと音のブロック・壊れるアニメの名前と長さ(tick。このあと消える)
        SAND("sand_wall", "sand_wall", 30.0D, Blocks.SAND, "collapse_bottom", 10),            // 砂の壁(体力30 = 水晶と同じ。ユーザーの指定。前は紙の壁)
        STONE("stone_wall", "stone_wall", 60.0D, Blocks.STONE_BRICKS, "destroy", 18),         // 石の壁(体力60)
        CRYSTAL("crystal_wall", "crystal_wall", 30.0D, Blocks.AMETHYST_BLOCK, "destroy", 14), // 水晶の壁(体力30)
        ELECTRIC("electric_wall", "electric_fence", 30.0D, Blocks.IRON_BLOCK, "destroy", 24); // 電気の壁(体力30)

        public final String id;
        // ユーザー作のモデル・アニメ・絵の名前(geo/<model>・animations/<model>・textures/entity/<model>.png)
        public final String model;
        public final double health;
        private final net.minecraft.world.level.block.Block look;
        public final String destroyAnim;
        public final int destroyTicks;

        Kind(String id, String model, double health, net.minecraft.world.level.block.Block look,
             String destroyAnim, int destroyTicks) {
            this.id = id;
            this.model = model;
            this.health = health;
            this.look = look;
            this.destroyAnim = destroyAnim;
            this.destroyTicks = destroyTicks;
        }

        // かけら・音に使うブロック
        public BlockState lookState() {
            return this.look.defaultBlockState();
        }
    }

    private static final EntityDataAccessor<Integer> FACING =
            SynchedEntityData.defineId(BreakableWallEntity.class, EntityDataSerializers.INT);
    private static final String FACING_KEY = "WallFacing";

    private final Kind kind;
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    // ★砂・石・水晶の壁が、上の段 → 真ん中の段の順にくずれる体力の割合(これより少ないと、その段がくずれる)
    private static final float COLLAPSE_TOP_RATIO = 2.0F / 3.0F;
    private static final float COLLAPSE_MIDDLE_RATIO = 1.0F / 3.0F;
    // 画面側: いま見せている段(3 = 全部・2 = 上がくずれた・1 = 真ん中もくずれた。-1 = まだ)と、そのアニメ
    private int shownStage = -1;
    @Nullable
    private RawAnimation shownAnim;
    // 画面側: 上と真ん中がいっしょにくずれるアニメを見せているか・壊れる前にのこっていた段(-1 = まだ)
    private boolean collapsingBoth = false;
    private int lastAliveStage = -1;
    private long lastDenyTime = Long.MIN_VALUE / 2;   // はじかれた音を最後に鳴らした時刻(保存しない)
    private long lastCollapseTime = Long.MIN_VALUE / 2;   // 段がくずれた時刻(当たったアニメを止めておくため。保存しない)
    // ★石の壁を壊すのに必要な、バクダン岩の回数(ユーザーの指定。前は一発)
    private static final int STONE_BOMB_HITS = 3;
    // ★水晶の壁を、バクダン岩だけで壊すのに必要な回数(岩ピクミンでも壊せる)
    private static final int CRYSTAL_BOMB_HITS = 2;

    public BreakableWallEntity(EntityType<? extends BreakableWallEntity> type, Level level, Kind kind) {
        super(type, level);
        this.kind = kind;
        this.setNoGravity(true);
        this.setPersistenceRequired();   // 遠くに離れても消えない(壊すまで残る)
        this.xpReward = 0;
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

    // ---- 向きと当たり判定 ----

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(FACING, Direction.SOUTH.get2DDataValue());
    }

    // 壁の表の向き(壁は、この向きと直角に横へ広がる)
    public Direction getFacing() {
        return Direction.from2DDataValue(this.entityData.get(FACING));
    }

    public void setFacing(Direction dir) {
        this.entityData.set(FACING, dir.get2DDataValue());
        this.setYRot(dir.toYRot());
        this.yBodyRot = dir.toYRot();
        this.yHeadRot = dir.toYRot();
        this.reapplyPosition();   // 当たり判定の形を作り直す
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (FACING.equals(key)) {
            this.reapplyPosition();
        }
    }

    // 横3・高さ3・厚さ1(コンストラクタの途中で呼ばれることもあるので、そのときは標準の形)
    @Override
    protected AABB makeBoundingBox() {
        if (this.entityData == null) {
            return super.makeBoundingBox();
        }
        boolean alongX = this.getFacing().getAxis() == Direction.Axis.Z;   // 表が南北 → 東西に広がる
        double halfX = (alongX ? WALL_WIDTH : WALL_THICKNESS) / 2.0D;
        double halfZ = (alongX ? WALL_THICKNESS : WALL_WIDTH) / 2.0D;
        return new AABB(this.getX() - halfX, this.getY(), this.getZ() - halfZ,
                this.getX() + halfX, this.getY() + WALL_HEIGHT, this.getZ() + halfZ);
    }

    // 描くかどうかは、壁全体で決める
    @Override
    public AABB getBoundingBoxForCulling() {
        return this.getBoundingBox();
    }

    // スポーンエッグで出したとき: 近くのプレイヤーのほうへ表を向ける(プレイヤーの行く道をふさぐ向き)
    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason,
                                        @Nullable SpawnGroupData data, @Nullable CompoundTag tag) {
        Player player = level.getNearestPlayer(this, 16.0D);
        if (player != null) {
            this.setFacing(player.getDirection().getOpposite());
        }
        return super.finalizeSpawn(level, difficulty, reason, data, tag);
    }

    // ---- 動かない・押されない・通りぬけられない ----

    @Override
    public void tick() {
        super.tick();
        if (this.kind == Kind.ELECTRIC && !this.level().isClientSide && this.isAlive()) {
            this.tickElectric();
        }
        this.setDeltaMovement(0.0D, 0.0D, 0.0D);
        float yaw = this.getFacing().toYRot();   // 向きを変えない(前のフレームの向きも同じにして、モデルが回らないように)
        this.setYRot(yaw);
        this.yRotO = yaw;
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
        this.yHeadRot = yaw;
        this.yHeadRotO = yaw;
    }

    // このピクミンが、自分からねらっても平気な壁か(電気の壁は黄ピクミンだけ)
    @Override
    public boolean isSafeFor(PikminEntity pikmin) {
        return this.kind != Kind.ELECTRIC || pikmin.getPikminColor() == PikminColor.YELLOW;
    }

    // 電気の壁: いつも火花を出し、触れたもの(黄以外のピクミンはしびれる。プレイヤー・オッチンは少しダメージ)
    private void tickElectric() {
        ServerLevel server = (ServerLevel) this.level();
        AABB box = this.getBoundingBox();
        if (this.tickCount % SPARK_INTERVAL == 0) {
            server.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    box.minX + this.random.nextDouble() * box.getXsize(), box.minY + this.random.nextDouble() * box.getYsize(),
                    box.minZ + this.random.nextDouble() * box.getZsize(), SPARK_COUNT, 0.1D, 0.1D, 0.1D, 0.05D);
        }
        boolean zapped = false;
        for (Entity e : server.getEntities(this, box.inflate(SHOCK_REACH), Entity::isAlive)) {
            if (e instanceof PikminEntity pikmin) {
                if (pikmin.getPikminColor() != PikminColor.YELLOW && !pikmin.isShocked()) {
                    pikmin.electrocute();   // しびれて倒れる(先に倒してから吹き飛ばす。くっついていたら、はなれる)
                    this.fling(pikmin, FLING_PIKMIN_SPEED, FLING_PIKMIN_UP);
                    zapped = true;
                }
            } else if ((e instanceof Player p && !p.isCreative() && !p.isSpectator()) || e instanceof OatchiEntity) {
                LivingEntity living = (LivingEntity) e;
                if (living.invulnerableTime <= 0 && living.hurt(this.damageSources().mobAttack(this), SHOCK_DAMAGE)) {
                    this.fling(living, FLING_OTHER_SPEED, FLING_OTHER_UP);
                    zapped = true;
                }
            }
        }
        if (zapped) {
            this.triggerAnim("action_controller", "shock");
            this.playSound(EmpressSounds.WALL_ZAP.get(), ZAP_VOLUME, 0.9F + this.random.nextFloat() * 0.2F);
        }
    }

    // 壁から遠ざかる向き(壁の表か裏の、いる側)へ吹き飛ばす(ユーザーの指定: ぶつかると吹き飛ぶ)
    private void fling(Entity e, double speed, double up) {
        Direction face = this.getFacing();
        double side = (e.getX() - this.getX()) * face.getStepX() + (e.getZ() - this.getZ()) * face.getStepZ() >= 0.0D
                ? 1.0D : -1.0D;
        e.setDeltaMovement(face.getStepX() * side * speed, up, face.getStepZ() * side * speed);
        e.hurtMarked = true;   // プレイヤーにも、動きを知らせる
        e.hasImpulse = true;
    }

    @Override
    public boolean canBeCollidedWith() {
        return this.isAlive();   // プレイヤー・生き物が通りぬけられない(ボートと同じ)。壊れるアニメの間は通れる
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
            return super.hurt(source, amount);   // /kill など
        }
        Entity attacker = source.getEntity();
        // クリエイティブのプレイヤーが殴ると、すぐ壊れる(かたづけ用)
        // (直接殴ったときだけ。クリエイティブの人が投げたバクダン岩は、ふつうのバクダン岩としてあつかう)
        if (attacker instanceof Player player && player.getAbilities().instabuild && source.getDirectEntity() == player) {
            return super.hurt(source, Float.MAX_VALUE);
        }
        float damage = this.damageFrom(source, attacker, amount);
        if (damage <= 0.0F) {
            if (attacker != null) {
                this.playDeny();   // 壊せない: はじかれた音で知らせる(ユーザーの指定)
            }
            return false;
        }
        this.invulnerableTime = 0;   // ピクミンが何匹で殴っても、毎回ダメージが入る
        int stageBefore = this.collapseStage();
        boolean hurt = super.hurt(source, damage);
        if (hurt && this.isAlive()) {
            int stage = this.collapseStage();
            long now = this.level().getGameTime();
            if (stage < stageBefore) {
                this.lastCollapseTime = now;   // 段がくずれた: くずれるアニメで見せる
            } else if (now - this.lastCollapseTime >= this.kind.destroyTicks || now < this.lastCollapseTime) {
                // 当たったアニメ(水晶の壁は、のこっている段ごとに別のアニメ)。段がくずれた一撃と、くずれるアニメの間は動かさない
                // (水晶の damage_stage_* は、くずれた段を大きさ0にするので、くずれるアニメの途中で段が消えて、ちらついた)
                String anim = this.kind == Kind.CRYSTAL && stage < 3 ? "damage_stage_" + stage : "damage";
                this.triggerAnim("action_controller", anim);
            }
            this.spawnChips(HIT_PARTICLES);
        }
        return hurt;
    }

    // 壊せない相手の攻撃がはじかれた: カツンという音と、小さな火花。たくさんで殴っても うるさくないように、間をあける
    private void playDeny() {
        long now = this.level().getGameTime();
        if (now - this.lastDenyTime < DENY_SOUND_INTERVAL && now >= this.lastDenyTime) {
            return;
        }
        this.lastDenyTime = now;
        this.playSound(EmpressSounds.WALL_DENY.get(), DENY_VOLUME, 0.9F + this.random.nextFloat() * 0.2F);
        if (this.level() instanceof ServerLevel server) {
            AABB box = this.getBoundingBox();
            server.sendParticles(ParticleTypes.CRIT, box.getCenter().x, box.getCenter().y, box.getCenter().z,
                    DENY_PARTICLES, box.getXsize() / 3.0D, box.getYsize() / 3.0D, box.getZsize() / 3.0D, 0.05D);
        }
    }

    // この壁に入るダメージ(0 = 効かない)
    private float damageFrom(DamageSource source, @Nullable Entity attacker, float amount) {
        boolean rock = attacker instanceof RockPikminEntity;
        boolean pikmin = attacker instanceof PikminEntity;
        boolean bomb = source.getDirectEntity() instanceof BombRockEntity;
        switch (this.kind) {
            case SAND:
                if (bomb) {
                    return (float) (this.kind.health / CRYSTAL_BOMB_HITS);   // バクダン岩は水晶の壁と同じ回数(ユーザーの指定)
                }
                return pikmin ? amount : 0.0F;
            case STONE:
                // バクダン岩だけ。STONE_BOMB_HITS 回で壊れる(ユーザーの指定: 3回)。ピクミンは効かない
                return bomb ? (float) (this.kind.health / STONE_BOMB_HITS) : 0.0F;
            case CRYSTAL:
                if (bomb) {
                    return (float) (this.kind.health / CRYSTAL_BOMB_HITS);   // バクダン岩でも壊せる(ユーザーの指定)
                }
                return rock ? amount : 0.0F;
            case ELECTRIC:
                return attacker instanceof YellowPikminEntity ? amount : 0.0F;   // 黄ピクミンだけ
            default:
                return 0.0F;
        }
    }

    // 壊れたら、壊れるアニメ(Kind.destroyTicks)が終わってから消える(ふつうの生き物のように倒れない)
    @Override
    protected void tickDeath() {
        if (this.level().isClientSide || this.isRemoved()) {
            return;
        }
        if (this.deathTime == 0 && this.level() instanceof ServerLevel server) {
            AABB box = this.getBoundingBox();
            if (this.kind == Kind.ELECTRIC) {
                server.sendParticles(ParticleTypes.ELECTRIC_SPARK, box.getCenter().x, box.getCenter().y, box.getCenter().z,
                        BREAK_PARTICLES / 4, box.getXsize() / 3.0D, box.getYsize() / 3.0D, box.getZsize() / 3.0D, 0.2D);
            }
            this.spawnChips(BREAK_PARTICLES);
        }
        if (++this.deathTime >= this.kind.destroyTicks) {
            this.remove(Entity.RemovalReason.KILLED);
        }
    }

    // のこっている段(3 = 全部・2 = 上がくずれた・1 = 真ん中もくずれた)。体力の割合から決める(画面側でも同じ)
    public int collapseStage() {
        float ratio = this.getMaxHealth() <= 0.0F ? 0.0F : this.getHealth() / this.getMaxHealth();
        return ratio > COLLAPSE_TOP_RATIO ? 3 : ratio > COLLAPSE_MIDDLE_RATIO ? 2 : 1;
    }

    // 画面側: 砂の壁の段(row 3 = 上の段 top・2 = 真ん中の段 middle)を隠すか。
    // 砂の壁のアニメ(collapse_middle・collapse_bottom)は、その段しか動かさないので、もうくずれた段が元にもどって見える。
    // アニメのファイルはユーザー作なので変えずに、もうくずれた段をここで隠す(石・水晶の壁は、アニメの中で消えたままなので不要)
    public boolean isRowHidden(int row) {
        if (this.kind != Kind.SAND) {
            return false;
        }
        if (this.isDeadOrDying()) {
            // 壊れるアニメ(collapse_bottom)の間: 壊れる前にくずれていた段
            return this.lastAliveStage >= 0 && this.lastAliveStage < row;
        }
        // 真ん中の段がくずれるアニメ(collapse_middle)の間: 上の段はもうない(いっしょにくずれるときは、上もアニメで見せる)
        return row == 3 && this.shownStage == 1 && !this.collapsingBoth;
    }

    // ---- アニメ(ユーザー作の animations/<Kind.model>) ----

    private String anim(String name) {
        return "animation." + this.kind.model + "." + name;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        RawAnimation destroy = RawAnimation.begin().thenPlayAndHold(this.anim(this.kind.destroyAnim));
        if (this.kind == Kind.ELECTRIC) {
            RawAnimation idle = RawAnimation.begin().thenLoop(this.anim("idle"));
            // いつもは idle(ランプがゆれる)、壊れたら destroy
            controllers.add(new AnimationController<>(this, "main_controller", 0,
                    state -> state.setAndContinue(this.isDeadOrDying() ? destroy : idle)));
            // しびれさせた(shock)・黄ピクミンに攻撃された(damage)
            controllers.add(new AnimationController<>(this, "action_controller", 0, state -> PlayState.STOP)
                    .triggerableAnim("shock", RawAnimation.begin().thenPlay(this.anim("shock")))
                    .triggerableAnim("damage", RawAnimation.begin().thenPlay(this.anim("damage"))));
            return;
        }
        // 砂・石・水晶の壁: 体力がへると、上の段(collapse_top → stage_2)→ 真ん中の段(collapse_middle → stage_1)の順に
        // くずれる。壊れたら最後の段もくずれる(砂 = collapse_bottom、石・水晶 = destroy)
        RawAnimation[] still = {null, RawAnimation.begin().thenLoop(this.anim("stage_1")),
                RawAnimation.begin().thenLoop(this.anim("stage_2")), RawAnimation.begin().thenLoop(this.anim("idle"))};
        RawAnimation topFalls = RawAnimation.begin().thenPlay(this.anim("collapse_top")).thenLoop(this.anim("stage_2"));
        RawAnimation middleFalls = RawAnimation.begin().thenPlay(this.anim("collapse_middle")).thenLoop(this.anim("stage_1"));
        RawAnimation bothFall = RawAnimation.begin().thenPlay(this.anim("collapse_top"))
                .thenPlay(this.anim("collapse_middle")).thenLoop(this.anim("stage_1"));
        controllers.add(new AnimationController<>(this, "main_controller", 0, state -> {
            if (this.isDeadOrDying()) {
                return state.setAndContinue(destroy);
            }
            int stage = this.collapseStage();
            if (stage != this.shownStage) {
                // 初めて見たとき・体力がもどったときは、その段のまま。へったときは、くずれるアニメから
                this.collapsingBoth = false;
                if (this.shownStage < 0 || stage > this.shownStage) {
                    this.shownAnim = still[stage];
                } else if (this.shownStage == 3 && stage == 1) {
                    this.shownAnim = bothFall;
                    this.collapsingBoth = true;
                } else {
                    this.shownAnim = stage == 2 ? topFalls : middleFalls;
                }
                this.shownStage = stage;
            }
            this.lastAliveStage = stage;
            return state.setAndContinue(this.shownAnim);
        }));
        AnimationController<BreakableWallEntity> action =
                new AnimationController<>(this, "action_controller", 0, state -> PlayState.STOP);
        action.triggerableAnim("damage", RawAnimation.begin().thenPlay(this.anim("damage")));
        if (this.kind == Kind.CRYSTAL) {
            action.triggerableAnim("damage_stage_2", RawAnimation.begin().thenPlay(this.anim("damage_stage_2")));
            action.triggerableAnim("damage_stage_1", RawAnimation.begin().thenPlay(this.anim("damage_stage_1")));
        }
        controllers.add(action);
        if (this.kind == Kind.SAND) {
            // 砂の壁: 段を飛ばして壊れたとき(のこっていた上・真ん中の段があるとき)、その段のくずれるアニメも、
            // 最後の段(collapse_bottom)といっしょに動かす(ユーザーの指定。砂のアニメはそれぞれの段の骨しか動かさないので、
            // 別のコントローラーで同時に動かせる)。石・水晶の destroy は、のこっている段も全部くずすので不要
            RawAnimation topDies = RawAnimation.begin().thenPlayAndHold(this.anim("collapse_top"));
            RawAnimation middleDies = RawAnimation.begin().thenPlayAndHold(this.anim("collapse_middle"));
            controllers.add(new AnimationController<>(this, "top_controller", 0,
                    state -> this.isDeadOrDying() && this.lastAliveStage >= 3
                            ? state.setAndContinue(topDies) : PlayState.STOP));
            controllers.add(new AnimationController<>(this, "middle_controller", 0,
                    state -> this.isDeadOrDying() && this.lastAliveStage >= 2
                            ? state.setAndContinue(middleDies) : PlayState.STOP));
        }
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    // 壁のかけら(壁全体に散らす)
    private void spawnChips(int count) {
        if (this.level() instanceof ServerLevel server) {
            AABB box = this.getBoundingBox();
            server.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, this.kind.lookState()),
                    box.getCenter().x, box.getCenter().y, box.getCenter().z, count,
                    box.getXsize() / 3.0D, box.getYsize() / 3.0D, box.getZsize() / 3.0D, 0.1D);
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

    @Override
    public SoundEvent getAmbientSound() {
        return null;
    }

    @Override
    protected float getSoundVolume() {
        return 1.0F;
    }

    // ---- 保存 ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt(FACING_KEY, this.getFacing().get2DDataValue());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains(FACING_KEY)) {
            this.setFacing(Direction.from2DDataValue(tag.getInt(FACING_KEY)));
        }
    }
}
