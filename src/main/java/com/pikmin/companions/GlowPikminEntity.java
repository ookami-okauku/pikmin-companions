package com.pikmin.companions;

import java.util.List;
import java.util.UUID;

import org.joml.Vector3f;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

// ヒカリピクミン: 少し浮いている。状態異常が効かない。解散して敵がいなければ、持ち主の近くにワープする
// 時間がたつと、葉 → つぼみ → 花 と育つ。日光があたると、ヒカリヅカに戻る
public class GlowPikminEntity extends PikminEntity {

    // 浮いて動く速さ
    private static final double GLOW_FLYING_SPEED = 0.4D;

    // 基本の攻撃力・歩く速さ(PikminEntity の基本ステータスと同じ)
    private static final double BASE_ATTACK = 1.0D;
    private static final double BASE_WALK_SPEED = 0.25D;

    // 地面からの高さ(ブロック)
    private static final double HOVER_HEIGHT = 0.5D;

    // 止まっているとき、高さを合わせる強さと、1tickの最大の上下(ブロック)
    private static final double HOVER_GAIN = 0.15D;
    private static final double HOVER_MAX_STEP = 0.08D;

    // 止まっているとき、横のすべりを抑える強さ(小さいほど、すぐ止まる)
    private static final double IDLE_DRAG = 0.73D;

    // ---- ワープ ----

    // 解散して、敵がいない状態が、これだけ続いたらワープする(tick。20tick = 1秒)
    private static final int WARP_DELAY_TICKS = 20;

    // この範囲に、見えている敵がいたら、ワープせずに戦う(ブロック)
    private static final double WARP_ENEMY_RANGE = 10.0D;

    // ワープ先: 持ち主から、この距離の範囲(ブロック)
    private static final double WARP_MIN_DISTANCE = 1.0D;
    private static final double WARP_MAX_DISTANCE = 2.0D;

    // ワープの演出の色(#8DF00C)
    private static final Vector3f WARP_COLOR = new Vector3f(0x8D / 255.0F, 0xF0 / 255.0F, 0x0C / 255.0F);

    // 解散して、敵がいない状態が続いている時間(tick)
    private int idleDismissedTicks = 0;

    // ---- 時間で育つ(葉 → つぼみ → 花) ----

    // つぼみ・花になるまでの時間(tick。600tick = 30秒)
    private static final int BUD_TICKS = 600;
    private static final int FLOWER_TICKS = 1200;

    // ヒカリヅカの外にいる時間(tick)
    private int growthTicks = 0;

    // フラッシュバーストで、光の塊になっている最中か
    private boolean flashMerged = false;

    public GlowPikminEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.moveControl = new GlowMoveControl(this);

        // 火・溶岩・水を、危険な場所として避けない
        this.setPathfindingMalus(BlockPathTypes.LAVA, 0.0F);
        this.setPathfindingMalus(BlockPathTypes.DAMAGE_FIRE, 0.0F);
        this.setPathfindingMalus(BlockPathTypes.DANGER_FIRE, 0.0F);
        this.setPathfindingMalus(BlockPathTypes.WATER, 0.0F);
    }

    @Override
    protected String getPikminName() {
        return "ヒカリピクミン";
    }

    @Override
    public PikminColor getPikminColor() {
        return PikminColor.GLOW;
    }

    // アニメーションは、専用のもの(animation.glow_pikmin.○○)を使う
    @Override
    protected String getAnimationPrefix() {
        return "glow_pikmin";
    }

    // PikminEntities.java から呼ばれる。攻撃力は、基本のまま(1.0)
    public static AttributeSupplier.Builder createAttributes() {
        return PikminEntity.createBaseAttributes()
                .add(Attributes.FLYING_SPEED, GLOW_FLYING_SPEED);
    }

    // ---- 育ち具合 ----

    // つぼみ・花の絵があるので、花になれる
    @Override
    public boolean supportsGrowth() {
        return true;
    }

    private static int stageOf(int ticks) {
        if (ticks >= FLOWER_TICKS) {
            return STAGE_FLOWER;
        }
        return ticks >= BUD_TICKS ? STAGE_BUD : STAGE_LEAF;
    }

    // 育ち具合が変わったとき(時間・大地のエキス・ダメージ): 育つ時間を、その段階の始まりに合わせる
    // ダメージで下がったあとも、そこから、また時間で育つ
    @Override
    protected void onGrowthStageChanged(int oldStage, int newStage) {
        this.growthTicks = (newStage >= STAGE_FLOWER) ? FLOWER_TICKS
                : (newStage == STAGE_BUD) ? BUD_TICKS : 0;
    }

    // 時間がたつと、葉 → つぼみ → 花 と育つ
    private void tickGrowth() {
        if (!this.isAlive() || this.getGrowthStage() >= STAGE_FLOWER) {
            return;
        }
        this.growthTicks++;
        int stage = stageOf(this.growthTicks);
        if (stage != this.getGrowthStage()) {
            this.setGrowthStage(stage);
            if (this.level() instanceof ServerLevel serverLevel) {
                this.spawnWarpEffect(serverLevel, this.position());
                serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL, 0.6F, 1.4F);
            }
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("GlowGrowthTicks", this.growthTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);

        // 念のため: 光の塊の途中で保存されていても、元の状態に戻す
        this.setNoAi(false);
        this.setInvulnerable(false);

        // 前の版で保存された強さ(直接書き換えていた数字)を、基本の数字に戻す
        this.resetBase(Attributes.ATTACK_DAMAGE, BASE_ATTACK);
        this.resetBase(Attributes.FLYING_SPEED, GLOW_FLYING_SPEED);
        this.resetBase(Attributes.MOVEMENT_SPEED, BASE_WALK_SPEED);

        this.growthTicks = tag.getInt("GlowGrowthTicks");
        this.setGrowthStage(stageOf(this.growthTicks));
    }

    private void resetBase(Attribute attribute, double value) {
        AttributeInstance instance = this.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    // ---- フラッシュバースト ----

    public boolean isFlashMerged() {
        return this.flashMerged;
    }

    // 光の塊になる: 姿を消して、動かず、ダメージも受けない
    public void beginFlashMerge() {
        this.flashMerged = true;
        this.getNavigation().stop();
        this.setTarget(null);
        this.setDeltaMovement(Vec3.ZERO);
        this.setNoAi(true);
        this.setInvulnerable(true);
        this.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 200, 0, false, false));
        this.setInvisible(true);
        if (this.level() instanceof ServerLevel serverLevel) {
            this.spawnWarpEffect(serverLevel, this.position());
        }
    }

    // はじけた場所に現れて、決まった勢いで飛び散る。着地したら、近くの敵と戦う
    public void endFlashMerge(Vec3 spot, Vec3 velocity) {
        this.flashMerged = false;
        this.setNoAi(false);
        this.setInvulnerable(false);
        this.removeEffect(MobEffects.INVISIBILITY);
        this.setInvisible(false);

        this.getNavigation().stop();
        this.setTarget(null);
        this.moveTo(spot.x, spot.y, spot.z, this.getRandom().nextFloat() * 360.0F, 0.0F);
        this.setDeltaMovement(velocity);
        this.fallDistance = 0.0F;
        this.idleDismissedTicks = 0;
        this.markThrown();          // 投げたときと同じ扱い(着地したら、解散して、敵と戦う)
        this.hurtMarked = true;
    }

    // 発動せずにやめたとき: その場に、元どおり現れる
    public void cancelFlashMerge() {
        this.flashMerged = false;
        this.setNoAi(false);
        this.setInvulnerable(false);
        this.removeEffect(MobEffects.INVISIBILITY);
        this.setInvisible(false);
        if (this.level() instanceof ServerLevel serverLevel) {
            this.spawnWarpEffect(serverLevel, this.position());
        }
    }

    // 光の塊のまま、姿を消し続ける(長くためているとき)
    public void keepFlashMerged() {
        this.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 200, 0, false, false));
    }

    // ---- 状態異常の無効 ----

    // 火がつかず、火・溶岩のダメージを受けない
    @Override
    public boolean fireImmune() {
        return true;
    }

    // 水でダメージを受けない
    @Override
    protected boolean isHurtByWater() {
        return false;
    }

    // 粉雪で凍らない
    @Override
    public boolean canFreeze() {
        return false;
    }

    // 悪い効果(毒・ウィザー・鈍足など)は、かからない
    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        if (effect.getEffect().getCategory() == MobEffectCategory.HARMFUL) {
            return false;
        }
        return super.canBeAffected(effect);
    }

    // 火・凍傷・おぼれのダメージは、どの経路でも受けない
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_FIRE)
                || source.is(DamageTypeTags.IS_FREEZING)
                || source.is(DamageTypeTags.IS_DROWNING)) {
            return false;
        }
        return super.hurt(source, amount);
    }

    // ---- 浮く ----

    @Override
    protected PathNavigation createNavigation(Level level) {
        FlyingPathNavigation navigation = new PikminFences.FlyNavigation(this, level);   // フェンスをくぐる道も作る
        navigation.setCanOpenDoors(false);
        navigation.setCanFloat(false);
        navigation.setCanPassDoors(true);
        return navigation;
    }

    // 重力を受けない(浮いている)。ただし、投げられている間と、倒れたあとは、落ちる
    @Override
    public boolean isNoGravity() {
        return this.isAlive() && !this.isThrown() && !this.isDowned() && !this.isOnGroundPose();   // 寝るとき・昼寝・座るときは地面に
    }

    // 戦っている相手(解散中で、ターゲットが生きているとき)。いなければ null
    private LivingEntity attackTarget() {
        LivingEntity target = this.getTarget();
        if (target != null && target.isAlive() && this.isDismissed()) {
            return target;
        }
        return null;
    }

    // 指定した場所の真下の、地面(または水面・溶岩の面)の高さ。見つからなければ NaN
    private double groundHeight(double x, double y, double z) {
        Level level = this.level();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(
                Mth.floor(x), Mth.floor(y), Mth.floor(z));
        int minY = level.getMinBuildHeight();
        for (int i = 0; i < 24 && pos.getY() > minY; i++) {
            BlockState state = level.getBlockState(pos);
            if (!state.getCollisionShape(level, pos).isEmpty()) {
                return pos.getY() + state.getCollisionShape(level, pos).max(Direction.Axis.Y);
            }
            if (!state.getFluidState().isEmpty()) {
                return pos.getY() + state.getFluidState().getHeight(level, pos);
            }
            pos.move(Direction.DOWN);
        }
        return Double.NaN;
    }

    @Override
    public void aiStep() {
        super.aiStep();

        if (this.level().isClientSide) {
            return;
        }

        // 光の塊になっている間は、何もしない
        if (this.flashMerged) {
            return;
        }

        // 止まっているとき、地面から決まった高さに、ゆっくり合わせる(戦っている間は、しない)
        if (this.isAlive() && !this.isThrown() && !this.isCharging() && !this.isDowned() && !this.isOnGroundPose()
                && this.getNavigation().isDone() && this.attackTarget() == null) {
            double ground = this.groundHeight(this.getX(), this.getY() + 0.5D, this.getZ());
            if (!Double.isNaN(ground)) {
                double diff = (ground + HOVER_HEIGHT) - this.getY();
                double vy = Mth.clamp(diff * HOVER_GAIN, -HOVER_MAX_STEP, HOVER_MAX_STEP);
                Vec3 v = this.getDeltaMovement();
                this.setDeltaMovement(v.x * IDLE_DRAG, vy, v.z * IDLE_DRAG);
            }
        }

        this.tickGrowth();
        this.tickWarp();
        this.tickSunlight();
    }

    // ---- 日光 ----

    // 日光があたる場所か(昼で、雨が降っていなくて、空が見える)
    public static boolean isSunlit(Level level, BlockPos pos) {
        return level.isDay() && !level.isRaining() && level.canSeeSky(pos);
    }

    // 日光があたったら、ヒカリヅカに戻る(0.5秒ごとに確かめる)
    private void tickSunlight() {
        if (this.tickCount % 10 != 0 || !this.isAlive() || this.isWorker()   // 係は、日光でもヒカリヅカに戻らない(住人は戻る。ユーザーの指定)
                || !(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!isSunlit(serverLevel, BlockPos.containing(this.getX(), this.getEyeY(), this.getZ()))) {
            return;
        }

        UUID ownerId = this.getOwnerUUID();
        if (ownerId != null) {
            // 花・つぼみは、育ち具合を覚えてから、戻る
            OnionStorage storage = OnionStorage.get(serverLevel);
            if (storage.addPikmin(ownerId, PikminColor.GLOW, 1) > 0) {
                storage.remember(ownerId, PikminColor.GLOW, this);   // 名前・ベテランも覚える
            }
            Player owner = this.getOwner();
            if (owner != null) {
                owner.displayClientMessage(PikminText.msg("glow_returned"), true);
            }
        }
        this.spawnWarpEffect(serverLevel, this.position());
        serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.CHORUS_FRUIT_TELEPORT, SoundSource.NEUTRAL, 0.4F, 1.6F);
        this.discard();
    }

    // ---- ワープ ----

    // 解散して、敵を攻撃しようとしていない状態が1秒続いたら、持ち主の近くにワープする
    private void tickWarp() {
        if (!this.isAlive() || !this.isDismissed() || this.isThrown() || this.isCharging()
                || this.isDowned() || this.getItemCarrier().isBusy()   // アイテムを拾っている・運んでいる間も、ワープしない
                || this.isHomeBound()   // 係・住人は、持ち主のそばへワープしない(仕事の合間にずっとワープしていた)
                || this.nearOwnerWork()) {   // 整地・畑・牧場のそばでは、ワープせずに手伝う(整地に参加しなかった)
            this.idleDismissedTicks = 0;
            return;
        }
        LivingEntity target = this.getTarget();
        if (target != null && target.isAlive()) {
            this.idleDismissedTicks = 0;   // 戦っている間は、数えない
            return;
        }
        if (++this.idleDismissedTicks < WARP_DELAY_TICKS) {
            return;
        }
        this.idleDismissedTicks = 0;

        // 近くに、見えている敵がいたら、ワープせずに、その敵と戦う
        LivingEntity enemy = this.findNearbyEnemy();
        if (enemy != null) {
            this.setTarget(enemy);
            return;
        }

        Player owner = this.getOwner();
        if (owner == null || !owner.isAlive() || owner.isSpectator()
                || !(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        this.warpTo(serverLevel, owner);
    }

    // ★整地・畑・牧場の範囲から、この距離(ブロック)以内ではワープしない(LevelingDigGoal・FarmGoal・PastureGoal の手伝う距離と同じ)
    private static final double WORK_NO_WARP_MARGIN = 8.0D;

    // 持ち主の整地(作業中の範囲)・畑・牧場のそばにいるか、整地の仕事に向かっているか
    private boolean nearOwnerWork() {
        if (this.getLevelingDigPos() != null) {
            return true;
        }
        UUID owner = this.getOwnerUUID();
        if (owner == null || !(this.level() instanceof ServerLevel level)) {
            return false;
        }
        double x = this.getX(), y = this.getY(), z = this.getZ();
        LevelingArea.Area area = LevelingArea.get(level).getArea(owner);
        if (area != null && area.isNear(x, y, z, WORK_NO_WARP_MARGIN)) {
            return true;
        }
        for (FarmArea.Farm f : FarmArea.get(level).getFarms(owner)) {
            if (f.isNear(x, y, z, WORK_NO_WARP_MARGIN)) {
                return true;
            }
        }
        for (PastureArea.Pasture p : PastureArea.get(level).getPastures(owner)) {
            if (p.isNear(x, y, z, WORK_NO_WARP_MARGIN)) {
                return true;
            }
        }
        return false;
    }

    // 範囲内の、見えている敵のうち、いちばん近いもの。いなければ null
    private LivingEntity findNearbyEnemy() {
        AABB box = this.getBoundingBox().inflate(WARP_ENEMY_RANGE);
        List<LivingEntity> enemies = this.level().getEntitiesOfClass(LivingEntity.class, box,
                m -> m.isAlive() && PikminSettings.isAttackTarget(this, m) && this.hasLineOfSight(m));   // 中立mob は「ピクミンの設定」しだい
        LivingEntity nearest = null;
        double best = WARP_ENEMY_RANGE * WARP_ENEMY_RANGE;
        for (LivingEntity m : enemies) {
            double d = this.distanceToSqr(m);
            if (d <= best) {
                best = d;
                nearest = m;
            }
        }
        return nearest;
    }

    // 持ち主の近くへワープして、連れ歩きに戻る。元の場所と、ワープ先の両方に、演出を出す
    private void warpTo(ServerLevel level, Player owner) {
        Vec3 from = this.position();
        Vec3 dest = this.findWarpSpot(owner);

        this.spawnWarpEffect(level, from);
        this.getNavigation().stop();
        this.setTarget(null);
        this.moveTo(dest.x, dest.y, dest.z, this.getYRot(), this.getXRot());
        this.setDeltaMovement(Vec3.ZERO);
        this.hurtMarked = true;
        this.setFollowing(true);

        this.spawnWarpEffect(level, dest);
        level.playSound(null, dest.x, dest.y, dest.z,
                SoundEvents.CHORUS_FRUIT_TELEPORT, SoundSource.NEUTRAL, 0.4F, 1.6F);
    }

    // 持ち主のまわりで、壁に埋まらない場所を探す。見つからなければ、持ち主の場所
    private Vec3 findWarpSpot(Player owner) {
        double y = owner.getY() + HOVER_HEIGHT;
        for (int i = 0; i < 12; i++) {
            double angle = this.getRandom().nextDouble() * Math.PI * 2.0D;
            double dist = WARP_MIN_DISTANCE
                    + this.getRandom().nextDouble() * (WARP_MAX_DISTANCE - WARP_MIN_DISTANCE);
            double x = owner.getX() + Math.cos(angle) * dist;
            double z = owner.getZ() + Math.sin(angle) * dist;
            AABB box = this.getBoundingBox().move(x - this.getX(), y - this.getY(), z - this.getZ());
            if (this.level().noCollision(this, box)) {
                return new Vec3(x, y, z);
            }
        }
        return new Vec3(owner.getX(), y, owner.getZ());
    }

    // ワープの演出: 緑の光の粒と、白い光の粒
    private void spawnWarpEffect(ServerLevel level, Vec3 pos) {
        level.sendParticles(new DustParticleOptions(WARP_COLOR, 1.2F),
                pos.x, pos.y + 0.3D, pos.z, 16, 0.2D, 0.3D, 0.2D, 0.0D);
        level.sendParticles(ParticleTypes.END_ROD,
                pos.x, pos.y + 0.3D, pos.z, 6, 0.1D, 0.2D, 0.1D, 0.03D);
    }

    // 浮いて動くときも、目的地を「地面から決まった高さ以上」にそろえる
    private static class GlowMoveControl extends FlyingMoveControl {
        private final GlowPikminEntity glow;

        GlowMoveControl(GlowPikminEntity glow) {
            super(glow, 20, true);
            this.glow = glow;
        }

        @Override
        public void setWantedPosition(double x, double y, double z, double speed) {
            LivingEntity target = this.glow.attackTarget();
            if (target != null) {
                // 戦っている間は、敵の体の真ん中の高さに合わせる(敵の足元より下には行かない)
                y = Math.max(target.getY(),
                        target.getY() + target.getBbHeight() * 0.5D - this.glow.getBbHeight() * 0.5D);
            } else {
                double ground = this.glow.groundHeight(x, y + 0.5D, z);
                if (!Double.isNaN(ground)) {
                    y = Math.max(y, ground + HOVER_HEIGHT);
                }
            }
            super.setWantedPosition(x, y, z, speed);
        }
    }
}