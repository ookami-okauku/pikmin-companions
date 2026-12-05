package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;

import java.util.EnumSet;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

// チャッピーの幼生(クイーンチャッピーが産む。スポーンエッグでも出せる)。
// ・投げたピクミンが頭の上から落ちて当たると、ウジンコと同じように一撃で倒れる(PikminEntity の投げ当て)
// ・アイテムは落とさない(loot_tables なし)
// ・ねらう相手を見つけると、速くなる
// ・急には曲がれず、大きく回りこむように曲がる(CurvingMoveControl: 1tick に曲がれる角度に上限がある)
// ・夜は目が光る(チャッピーと同じ。夜の絵 _night と、光る部分の絵 _night_glowmask)
public class BulborbLarvaEntity extends Monster implements GeoEntity {

    // ---- ★ステータス ----
    private static final double MAX_HEALTH = 10.0D;           // 体力
    private static final double WALK_SPEED = 0.2D;            // ふつうの歩く速さ
    private static final double CHASE_SPEED_MULT = 1.8D;      // ねらう相手を見つけたときの速さの倍率
    private static final double WANDER_SPEED_MULT = 0.8D;     // うろうろ歩くときの速さの倍率
    private static final double FOLLOW_RANGE = 12.0D;         // ねらう相手を見つける距離(ブロック)
    private static final float BITE_DAMAGE = 2.0F;            // プレイヤー・オッチンへのかみつきダメージ
    private static final float PIKMIN_EAT_DAMAGE = 1000.0F;   // ピクミンへのダメージ(食べる)

    // ---- ★曲がり方 ----
    private static final float MAX_TURN_PER_TICK = 6.0F;      // 1tick に曲がれる角度(度)。小さいほど大回りになる
    private static final float SLOW_TURN_ANGLE = 75.0F;       // 行き先がこれより横・後ろにあるときは、少し遅くして曲がる(度)
    private static final float SLOW_TURN_SPEED_MULT = 0.6F;   // そのときの速さの倍率

    // ---- ★止まらずに動き続ける(ユーザーの指定。行き先がないときも前へ進む) ----
    private static final float ROAM_MAX_TURN = 3.0F;          // 行き先がないときに、ゆっくり曲がる量の上限(度/tick)
    private static final float ROAM_TURN_JITTER = 0.6F;       // その曲がる量が、1tick に変わる量(度)
    private static final int ROAM_AVOID_TICKS = 20;           // 壁・がけ・水を見つけたら、この時間(tick)大きく曲がってよける
    private static final double ROAM_LOOK_AHEAD = 1.0D;       // がけ・水を見る、前の距離(ブロック)
    private static final int ROAM_MAX_DROP = 2;               // これより深い段差は、がけとしてよける(ブロック)

    // ---- ★かみつき ----
    private static final double BITE_REACH = 0.6D;            // 体どうしのすきまが、これ以内ならかめる(ブロック)
    private static final float BITE_HALF_ANGLE = 45.0F;       // 正面から左右この角度以内の相手だけかめる(度)
    private static final int ATTACK_TICKS = 20;               // attack アニメ 1秒
    private static final int BITE_AT_TICK = 10;               // あごが閉じる時点(0.5秒)でかむ
    private static final int ATTACK_COOLDOWN = 20;            // かみつきのあと、次までの間(tick)

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int attackTicks = -1;     // かみつきの経過tick(-1 = かんでいない)
    private int attackCooldown = 0;
    private int eatSoundDelay = 0;    // 「もぐもぐ」を鳴らすまで(tick。0 = 鳴らさない)

    // ---- ★音 ----
    private static final float SOUND_VOLUME = 1.0F;           // かみつく・食べるの大きさ
    private static final float CRAWL_VOLUME = 0.5F;           // 這う音の大きさ
    private static final int EAT_SOUND_DELAY = 4;             // かんでから「もぐもぐ」までの間(tick)

    public BulborbLarvaEntity(EntityType<? extends BulborbLarvaEntity> type, Level level) {
        super(type, level);
        this.xpReward = 1;
        this.moveControl = new CurvingMoveControl(this);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, MAX_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, WALK_SPEED)
                .add(Attributes.ATTACK_DAMAGE, BITE_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, FOLLOW_RANGE);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new FloatGoal(this));
        this.goalSelector.addGoal(2, new ChaseGoal(this));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, WANDER_SPEED_MULT));

        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(
                this, LivingEntity.class, 10, true, false, BulborbEntity::isValidTarget));
    }

    // 夜用の絵(目が光る)を使うか(チャッピーと同じ夜の判定)
    public boolean isNightLook() {
        return BulborbEntity.isNightTime(this.level());
    }

    // ---- かみつき ----

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide || this.isDeadOrDying()) {
            return;
        }
        if (this.eatSoundDelay > 0 && --this.eatSoundDelay == 0) {
            this.playSound(EmpressSounds.LARVA_EAT.get(), SOUND_VOLUME, 0.95F + this.random.nextFloat() * 0.1F);
        }
        if (this.attackCooldown > 0) {
            this.attackCooldown--;
        }
        if (this.attackTicks >= 0) {
            this.attackTicks++;
            if (this.attackTicks == BITE_AT_TICK) {
                this.bite();
            }
            if (this.attackTicks >= ATTACK_TICKS) {
                this.attackTicks = -1;
                this.attackCooldown = ATTACK_COOLDOWN;
            }
            return;
        }
        LivingEntity target = this.getTarget();
        if (target != null && this.attackCooldown <= 0 && this.canBite(target)) {
            this.attackTicks = 0;
            this.triggerAnim("attack_controller", "attack");
        }
    }

    // 正面の、すぐ近くにいる相手か
    private boolean canBite(LivingEntity target) {
        if (!target.isAlive() || !BulborbEntity.isValidTarget(target)) {
            return false;
        }
        if (!this.getBoundingBox().inflate(BITE_REACH).intersects(target.getBoundingBox())) {
            return false;
        }
        double angle = Math.toDegrees(Math.atan2(-(target.getX() - this.getX()), target.getZ() - this.getZ()));
        return Math.abs(Mth.wrapDegrees(angle - this.getYRot())) <= BITE_HALF_ANGLE;
    }

    // かむ: ピクミンは食べる、プレイヤー・オッチンにはダメージ
    private void bite() {
        LivingEntity target = this.getTarget();
        if (target == null || !this.canBite(target)) {
            return;
        }
        boolean pikmin = target instanceof PikminEntity;
        float damage = pikmin ? PIKMIN_EAT_DAMAGE : BITE_DAMAGE;
        if (target instanceof PikminEntity eaten) {
            eaten.markEaten();   // 食べる攻撃(白ピクミンの毒返しが働く。ユーザーの指定)
        }
        target.hurt(this.damageSources().mobAttack(this), damage);
        if (target instanceof PikminEntity eaten) {
            eaten.clearEaten();
        }
        this.playSound(EmpressSounds.LARVA_BITE.get(), SOUND_VOLUME, 0.95F + this.random.nextFloat() * 0.1F);
        // ピクミンを食べたら、少しあとに「もぐもぐ」
        if (pikmin && !target.isAlive()) {
            this.eatSoundDelay = EAT_SOUND_DELAY;
        }
    }

    // 這う音(歩いた距離に合わせて、マイクラが呼ぶ)
    @Override
    protected void playStepSound(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        this.playSound(EmpressSounds.LARVA_CRAWL.get(), CRAWL_VOLUME, 0.9F + this.random.nextFloat() * 0.2F);
    }

    // ---- その他 ----

    // アイテムは落とさない(ユーザーの指定)
    @Override
    protected void dropCustomDeathLoot(DamageSource source, int looting, boolean recentlyHit) {
    }

    // 暗い場所を好む性質をなくす(昼の地上にも出られる)
    @Override
    public float getWalkTargetValue(BlockPos pos, LevelReader level) {
        return 0.0F;
    }

    // ---- ねらう相手を追いかける(見つけると速くなる) ----

    private static class ChaseGoal extends Goal {
        private final BulborbLarvaEntity larva;
        private int repath = 0;

        ChaseGoal(BulborbLarvaEntity larva) {
            this.larva = larva;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = this.larva.getTarget();
            return t != null && t.isAlive();
        }

        @Override
        public void start() {
            this.repath = 0;
        }

        @Override
        public void stop() {
            this.larva.getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity t = this.larva.getTarget();
            if (t == null) {
                return;
            }
            if (--this.repath <= 0) {
                this.repath = 5;
                this.larva.getNavigation().moveTo(t, CHASE_SPEED_MULT);
            }
            // 道探しが終わって、すぐ近くにいるときは、まっすぐ向かう(曲がり方は CurvingMoveControl のまま)
            if (this.larva.getNavigation().isDone() && this.larva.distanceToSqr(t) < 16.0D) {
                this.larva.getMoveControl().setWantedPosition(t.getX(), t.getY(), t.getZ(), CHASE_SPEED_MULT);
            }
        }
    }

    // ---- 急に曲がれない動き ----
    // ふつうの MoveControl は、1tick で90度まで向きを変えられる。ここでは MAX_TURN_PER_TICK までしか曲がれず、
    // 曲がっている間も前へ進み続けるので、大きく回りこむ(楕円のような)道になる
    private static class CurvingMoveControl extends MoveControl {
        CurvingMoveControl(Mob mob) {
            super(mob);
        }

        // 行き先がないときに、ゆっくり曲がる量(度/tick。少しずつランダムに変わる)と、よけている残りの時間
        private float roamTurn = 0.0F;
        private int avoidTicks = 0;
        private float avoidDir = 1.0F;

        @Override
        public void tick() {
            if (this.operation == MoveControl.Operation.JUMPING || this.operation == MoveControl.Operation.STRAFE) {
                super.tick();
                return;
            }
            if (this.operation != MoveControl.Operation.MOVE_TO) {
                this.roam();   // 行き先がなくても止まらない(ユーザーの指定)
                return;
            }
            this.operation = MoveControl.Operation.WAIT;
            double dx = this.wantedX - this.mob.getX();
            double dz = this.wantedZ - this.mob.getZ();
            double dy = this.wantedY - this.mob.getY();
            if (dx * dx + dz * dz + dy * dy < 2.5E-7D) {
                this.roam();   // 行き先に着いても止まらない
                return;
            }
            float want = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
            float diff = Mth.wrapDegrees(want - this.mob.getYRot());
            this.mob.setYRot(this.rotlerp(this.mob.getYRot(), want, MAX_TURN_PER_TICK));
            this.mob.yBodyRot = this.mob.getYRot();
            this.mob.yHeadRot = this.mob.getYRot();
            float speed = (float) (this.speedModifier * this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED));
            if (Math.abs(diff) > SLOW_TURN_ANGLE) {
                speed *= SLOW_TURN_SPEED_MULT;
            }
            this.mob.setSpeed(speed);
            // 段差は、ふつうと同じようにジャンプして上る
            if (dy > this.mob.getStepHeight() && dx * dx + dz * dz < Math.max(1.0F, this.mob.getBbWidth())) {
                this.mob.getJumpControl().jump();
            }
        }

        // 行き先がないとき: 前へ進み続けながら、ゆっくり向きを変える(急には曲がらない)。
        // 前が壁・がけ・水なら、しばらく同じ向きに大きく曲がって、よける
        private void roam() {
            var random = this.mob.getRandom();
            if (this.avoidTicks > 0) {
                this.avoidTicks--;
            } else if (this.mob.horizontalCollision || this.blockedAhead()) {
                this.avoidTicks = ROAM_AVOID_TICKS;
                this.avoidDir = random.nextBoolean() ? 1.0F : -1.0F;
            }
            float turn;
            if (this.avoidTicks > 0) {
                turn = MAX_TURN_PER_TICK * this.avoidDir;
            } else {
                this.roamTurn += (random.nextFloat() * 2.0F - 1.0F) * ROAM_TURN_JITTER;
                this.roamTurn = Mth.clamp(this.roamTurn, -ROAM_MAX_TURN, ROAM_MAX_TURN);
                turn = this.roamTurn;
            }
            float yaw = this.mob.getYRot() + turn;
            this.mob.setYRot(yaw);
            this.mob.yBodyRot = yaw;
            this.mob.yHeadRot = yaw;
            float speed = (float) (WANDER_SPEED_MULT * this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED));
            if (this.avoidTicks > 0) {
                speed *= SLOW_TURN_SPEED_MULT;   // よけている間は、少し遅く(小さく回る)
            }
            this.mob.setSpeed(speed);
        }

        // 前(ROAM_LOOK_AHEAD ブロック先)が、がけ(下に2ブロック床がない)か水・溶岩か
        private boolean blockedAhead() {
            Level level = this.mob.level();
            double rad = Math.toRadians(this.mob.getYRot());
            BlockPos ahead = BlockPos.containing(this.mob.getX() - Math.sin(rad) * ROAM_LOOK_AHEAD,
                    this.mob.getY(), this.mob.getZ() + Math.cos(rad) * ROAM_LOOK_AHEAD);
            if (!level.getFluidState(ahead).isEmpty() || !level.getFluidState(ahead.below()).isEmpty()) {
                return true;
            }
            for (int d = 1; d <= ROAM_MAX_DROP; d++) {
                BlockPos below = ahead.below(d);
                if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
                    return false;
                }
            }
            return true;
        }
    }

    // ---- アニメ ----

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.bulborb_larva.idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("animation.bulborb_larva.walk");
    private static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("animation.bulborb_larva.attack");

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "move_controller", 3,
                state -> state.setAndContinue(state.isMoving() ? WALK : IDLE)));
        controllers.add(new AnimationController<>(this, "attack_controller", 0, state -> PlayState.STOP)
                .triggerableAnim("attack", ATTACK));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    // 投げたピクミンが頭の上から当たったか(PikminEntity が使う。ウジンコと同じ一撃)
    public static boolean isStompable(LivingEntity e) {
        return e instanceof BulborbLarvaEntity && e.isAlive();
    }
}
