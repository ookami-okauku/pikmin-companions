package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.LivingEntity;

// 羽ピクミン: 常に地面から少し浮いて、ふわふわ飛ぶ。攻撃力は低い
public class WingPikminEntity extends PikminEntity {

    // 攻撃力(基本は 1.0)
    private static final double WING_ATTACK = 0.5D;

    // 飛ぶ速さ(歩く速さとは別の項目)
    private static final double WING_FLYING_SPEED = 0.4D;

    // 地面からの高さ(ブロック)
    private static final double HOVER_HEIGHT = 1.0D;
    // ★飛んでいて横の壁にぶつかったときに、上へのぼる速さ(ブロック/tick)
    private static final double WALL_CLIMB_SPEED = 0.25D;

    // 止まっているとき、高さを合わせる強さと、1tickの最大の上下(ブロック)
    private static final double HOVER_GAIN = 0.15D;
    private static final double HOVER_MAX_STEP = 0.08D;

    // 止まっているとき、横のすべりを抑える強さ(1.0 = 抑えない。小さいほど、すぐ止まる)
    // 突進のあとの止まり方を、地面を歩く色に近づける
    private static final double IDLE_DRAG = 0.73D;

    public WingPikminEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        // 飛んで動く(20は、向きを変える速さ。true は、止まっているときも浮いている)
        this.moveControl = new WingMoveControl(this);
    }

    @Override
    protected String getPikminName() {
        return "羽ピクミン";
    }

    @Override
    public PikminColor getPikminColor() {
        return PikminColor.WING;
    }

    // つぼみ・花の絵があるので、花になれる
    @Override
    public boolean supportsGrowth() {
        return true;
    }

    // アニメーションは、専用のもの(animation.wing_pikmin.○○)を使う
    @Override
    protected String getAnimationPrefix() {
        return "wing_pikmin";
    }

    // 羽ばたきを、ずっと再生する
    @Override
    protected boolean hasWings() {
        return true;
    }

    // 倒れている間は、ふわふわ・羽ばたきのアニメを止める(岩ピクミンと同じ仕組み)
    @Override
    public boolean isSpecialAnimActive() {
        return this.isDowned() || super.isSpecialAnimActive();
    }

    // 倒れている間は、残っている飛ぶ入力(上向きなど)を無視する
    @Override
    public void travel(Vec3 travelVector) {
        if (this.isDowned()) {
            this.setYya(0.0F);
            super.travel(Vec3.ZERO);
            return;
        }
        super.travel(travelVector);
    }

    // PikminEntities.java から呼ばれる
    public static AttributeSupplier.Builder createAttributes() {
        return PikminEntity.createBaseAttributes()
                .add(Attributes.ATTACK_DAMAGE, WING_ATTACK)
                .add(Attributes.FLYING_SPEED, WING_FLYING_SPEED);
    }

    // 飛んで進む道探し
    @Override
    protected PathNavigation createNavigation(Level level) {
        FlyingPathNavigation navigation = new PikminFences.FlyNavigation(this, level);   // フェンスをくぐる道も作る
        navigation.setCanOpenDoors(false);
        navigation.setCanFloat(false);
        navigation.setCanPassDoors(true);
        return navigation;
    }

    // 整地: 地面から浮いているので、浮いている高さのぶん下のブロックまでたたける
    // (前は届かず、足もとのブロックの上でくるくる回っていた)
    @Override
    public double getLevelingReachExtraDown() {
        return HOVER_HEIGHT;
    }

    // 重力を受けない(浮いている)。ただし、投げられている間と、倒れている間は、落ちる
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

    // 指定した場所の真下の、地面(または水面)の高さ。見つからなければ NaN
    public double groundHeight(double x, double y, double z) {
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
                return pos.getY() + state.getFluidState().getHeight(level, pos);   // 水面の上に浮く
            }
            pos.move(Direction.DOWN);
        }
        return Double.NaN;
    }

    @Override
    public void aiStep() {
        super.aiStep();

        // 止まっているとき、地面から決まった高さに、ゆっくり合わせる
        if (!this.level().isClientSide && this.isAlive() && !this.isThrown() && !this.isCharging()
                && !this.isDowned() && !this.noPhysics   // 木こりで幹を登っている間は、浮く高さを合わせない
                && !this.isOnGroundPose()                 // 寝ている間・昼寝・座る間は地面に(ユーザーの指定)
                && this.getNavigation().isDone() && this.attackTarget() == null) {
            double ground = this.groundHeight(this.getX(), this.getY() + 0.5D, this.getZ());
            if (!Double.isNaN(ground)) {
                double diff = (ground + HOVER_HEIGHT) - this.getY();
                double vy = Mth.clamp(diff * HOVER_GAIN, -HOVER_MAX_STEP, HOVER_MAX_STEP);
                Vec3 v = this.getDeltaMovement();
                this.setDeltaMovement(v.x * IDLE_DRAG, vy, v.z * IDLE_DRAG);
            }
        }

        // 飛んで進もうとして横の壁(フェンスなど)にぶつかったら、上へのぼって越える
        // (ユーザーの指定: フェンスは1.5ブロックで、浮いている高さ1より高いので、引っかかって目的地に行けなかった)
        if (!this.level().isClientSide && this.isAlive() && this.isNoGravity() && !this.noPhysics && this.horizontalCollision
                && (!this.getNavigation().isDone() || this.getMoveControl().hasWanted())) {
            Vec3 v = this.getDeltaMovement();
            this.setDeltaMovement(v.x, Math.max(v.y, WALL_CLIMB_SPEED), v.z);
        }
    }

    // 飛んで動くときも、目的地を「地面から決まった高さ以上」にそろえる
    private static class WingMoveControl extends FlyingMoveControl {
        private final WingPikminEntity wing;

        WingMoveControl(WingPikminEntity wing) {
            super(wing, 20, true);
            this.wing = wing;
        }

        @Override
        public void setWantedPosition(double x, double y, double z, double speed) {
            LivingEntity target = this.wing.attackTarget();
            if (target != null) {
                // 戦っている間は、敵の体の真ん中の高さに合わせる(敵の足元より下には行かない)
                y = Math.max(target.getY(),
                        target.getY() + target.getBbHeight() * 0.5D - this.wing.getBbHeight() * 0.5D);
            } else {
                double ground = this.wing.groundHeight(x, y + 0.5D, z);
                if (!Double.isNaN(ground)) {
                    y = Math.max(y, ground + HOVER_HEIGHT);
                }
            }
            super.setWantedPosition(x, y, z, speed);
        }
    }
}