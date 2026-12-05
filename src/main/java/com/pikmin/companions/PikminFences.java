package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.JumpControl;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.FlyNodeEvaluator;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

// ピクミンはフェンス・フェンスゲートをくぐれる(ユーザーの指定。体が小さいので、すき間を通る)。
// ・当たり判定: フェンス(タグ minecraft:fences)とフェンスゲート(閉じていても)は、ピクミンにだけ当たり判定がない
//   (mixin/CrossCollisionBlockMixin・FenceGateBlockMixin)
// ・道探し: フェンスを空気と同じ通れる場所にする(地面を歩く色 = Navigation、飛ぶ色 = FlyNavigation)。
//   フェンスの上には立てないことにする(当たり判定がないので、乗れない)
// ・フェンスゲートは開け閉めしない(ユーザーの指定。前は FenceGates で開けて通っていた)。閉じたまま、くぐる
public final class PikminFences {

    private PikminFences() {
    }

    // ピクミンがくぐれるブロックか
    public static boolean isPassable(BlockState state) {
        return state.is(BlockTags.FENCES) || state.getBlock() instanceof FenceGateBlock;
    }

    // ---- 跳ねない ----

    // マイクラの MoveControl は、いる場所のブロックの形(相手を見ない形)が足より高いと跳ねる。ドア・フェンスはのぞいてあるが、
    // フェンスゲートはのぞいていないので、閉じたゲートをくぐるときに跳ねていた。ゲートの中にいる間(水の中はのぞく)は跳ねない
    public static class NoGateJumpControl extends JumpControl {
        private final Mob mob;

        public NoGateJumpControl(Mob mob) {
            super(mob);
            this.mob = mob;
        }

        @Override
        public void jump() {
            if (!this.mob.isInWater() && this.mob.level().getBlockState(this.mob.blockPosition()).getBlock() instanceof FenceGateBlock) {
                return;
            }
            super.jump();
        }
    }

    // ---- 地面を歩く色 ----

    public static class Navigation extends GroundPathNavigation {
        public Navigation(Mob mob, Level level) {
            super(mob, level);
        }

        @Override
        protected PathFinder createPathFinder(int maxVisitedNodes) {
            this.nodeEvaluator = new WalkEvaluator();
            this.nodeEvaluator.setCanPassDoors(true);
            return new PathFinder(this.nodeEvaluator, maxVisitedNodes);
        }
    }

    public static class WalkEvaluator extends WalkNodeEvaluator {
        @Override
        public BlockPathTypes getBlockPathType(BlockGetter level, int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            BlockPos below = pos.below();
            boolean fenceHere = isPassable(level.getBlockState(pos));
            boolean fenceBelow = isPassable(level.getBlockState(below));
            if (!fenceHere && !fenceBelow) {
                return super.getBlockPathType(level, x, y, z);
            }
            // ここがフェンスなら空気と同じ。マイクラの決まり(getBlockPathTypeStatic)をまねて、下を見て決める
            BlockPathTypes here = fenceHere ? BlockPathTypes.OPEN : getBlockPathTypeRaw(level, pos);
            if (here != BlockPathTypes.OPEN || y < level.getMinBuildHeight() + 1) {
                return here;
            }
            if (fenceBelow) {
                return BlockPathTypes.OPEN;   // フェンスの上には立てない(くぐるだけ)
            }
            BlockPathTypes under = getBlockPathTypeRaw(level, below);
            if (under == BlockPathTypes.WALKABLE || under == BlockPathTypes.OPEN
                    || under == BlockPathTypes.WATER || under == BlockPathTypes.LAVA) {
                return BlockPathTypes.OPEN;
            }
            if (under == BlockPathTypes.DAMAGE_FIRE || under == BlockPathTypes.DAMAGE_OTHER
                    || under == BlockPathTypes.STICKY_HONEY || under == BlockPathTypes.DAMAGE_CAUTIOUS) {
                return under;
            }
            if (under == BlockPathTypes.POWDER_SNOW) {
                return BlockPathTypes.DANGER_POWDER_SNOW;
            }
            return checkNeighbourBlocks(level, pos.mutable(), BlockPathTypes.WALKABLE);
        }
    }

    // ---- 飛ぶ色(羽・ヒカリ) ----

    public static class FlyNavigation extends FlyingPathNavigation {
        public FlyNavigation(Mob mob, Level level) {
            super(mob, level);
        }

        @Override
        protected PathFinder createPathFinder(int maxVisitedNodes) {
            this.nodeEvaluator = new FlyEvaluator();
            this.nodeEvaluator.setCanPassDoors(true);
            return new PathFinder(this.nodeEvaluator, maxVisitedNodes);
        }
    }

    public static class FlyEvaluator extends FlyNodeEvaluator {
        @Override
        public BlockPathTypes getBlockPathType(BlockGetter level, int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            if (isPassable(level.getBlockState(pos))) {
                return BlockPathTypes.OPEN;
            }
            BlockPathTypes type = super.getBlockPathType(level, x, y, z);
            if (type == BlockPathTypes.FENCE && isPassable(level.getBlockState(pos.below()))) {
                return BlockPathTypes.OPEN;   // フェンスの上も、ふつうに飛べる
            }
            return type;
        }
    }
}
