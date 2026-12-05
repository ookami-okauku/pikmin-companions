package com.pikmin.companions;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;                          // ★追加
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.pathfinder.BlockPathTypes;  // ★追加

public class PikminFollowOwnerGoal extends Goal {

    // ★追加: これ以上離れたらテレポートする距離(ブロック)
    private static final double TELEPORT_DISTANCE = 20.0D;

    private final PikminEntity pikmin;
    private final double speedModifier;
    private final double startDistanceSqr;
    private final double stopDistanceSqr;

    private Player owner;
    private int recalcTimer;

    public PikminFollowOwnerGoal(PikminEntity pikmin, double speedModifier,
                                 float startDistance, float stopDistance) {
        this.pikmin = pikmin;
        this.speedModifier = speedModifier;
        this.startDistanceSqr = startDistance * startDistance;
        this.stopDistanceSqr = stopDistance * stopDistance;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (!this.pikmin.isFollowing()) {   // ★追加: 解散中はついていかない
            return false;
        }
        Player player = this.pikmin.getOwner();
        if (player == null || player.isSpectator()) {
            return false;
        }
        if (this.pikmin.distanceToSqr(player) < this.startDistanceSqr) {
            return false;
        }
        this.owner = player;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (!this.pikmin.isFollowing()) {   // ★追加: 追いかけ中に解散したら止まる
            return false;
        }
        if (this.owner == null || !this.owner.isAlive() || this.owner.isSpectator()) {
            return false;
        }
        return this.pikmin.distanceToSqr(this.owner) > this.stopDistanceSqr;
    }

    @Override
    public void start() {
        this.recalcTimer = 0;
    }

    @Override
    public void stop() {
        this.owner = null;
        this.pikmin.getNavigation().stop();
    }

    @Override
    public void tick() {
        this.pikmin.getLookControl().setLookAt(this.owner, 10.0F, (float) this.pikmin.getMaxHeadXRot());
        if (--this.recalcTimer <= 0) {
            this.recalcTimer = this.adjustedTickDelay(10);

            // ★追加: 遠すぎる場合はテレポートする
            if (this.pikmin.distanceToSqr(this.owner) >= TELEPORT_DISTANCE * TELEPORT_DISTANCE) {
                this.tryTeleportToOwner();
            } else {
                this.pikmin.getNavigation().moveTo(this.owner, this.speedModifier);
            }
        }
    }

    // ★追加: 持ち主の周囲で、立てる場所を探してテレポートする
    private void tryTeleportToOwner() {
        BlockPos ownerPos = this.owner.blockPosition();
        for (int i = 0; i < 10; i++) {
            int dx = this.pikmin.getRandom().nextInt(5) - 2;   // -2 ～ +2
            int dz = this.pikmin.getRandom().nextInt(5) - 2;
            if (Math.abs(dx) < 2 && Math.abs(dz) < 2) {
                continue;   // 持ち主に近すぎる場所は避ける
            }
            if (this.tryTeleportTo(ownerPos.getX() + dx, ownerPos.getY(), ownerPos.getZ() + dz)) {
                return;
            }
        }
    }

    // ★追加: 指定した場所に立てるなら、テレポートして true を返す
    private boolean tryTeleportTo(int x, int y, int z) {
        BlockPos target = new BlockPos(x, y, z);
        BlockPos below = target.below();

        // 足元が「歩ける地面」であること
        BlockPathTypes pathType = net.minecraft.world.level.pathfinder.WalkNodeEvaluator
                .getBlockPathTypeStatic(this.pikmin.level(), target.mutable());
        if (pathType != BlockPathTypes.WALKABLE) {
            return false;
        }
        // 体が壁に埋まらないこと
        if (!this.pikmin.level().noCollision(this.pikmin,
                this.pikmin.getBoundingBox().move(target.subtract(this.pikmin.blockPosition())))) {
            return false;
        }

        this.pikmin.moveTo(x + 0.5D, y, z + 0.5D, this.pikmin.getYRot(), this.pikmin.getXRot());
        this.pikmin.getNavigation().stop();
        return true;
    }
}