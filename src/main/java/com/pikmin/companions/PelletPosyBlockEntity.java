package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;
import software.bernie.geckolib.util.RenderUtils;

// ペレット草の中身。絵と動き(GeckoLib)のためだけにある。育ち具合と色は、ブロックの状態が持つ
public class PelletPosyBlockEntity extends BlockEntity implements GeoBlockEntity {

    private static final RawAnimation IDLE_TALL =
            RawAnimation.begin().thenLoop("animation.pellet_posy.idle");
    private static final RawAnimation IDLE_LEAF =
            RawAnimation.begin().thenLoop("animation.pellet_posy_leaf.idle");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public PelletPosyBlockEntity(BlockPos pos, BlockState state) {
        super(PelletPosies.PELLET_POSY_BE.get(), pos, state);
    }

    // いまの育ち具合(0〜3)
    public int getStage() {
        BlockState state = this.getBlockState();
        return state.hasProperty(PelletPosyBlock.STAGE) ? state.getValue(PelletPosyBlock.STAGE) : 0;
    }

    // ペレット草の大きさ(1・5・10)
    public PelletSize getSize() {
        BlockState state = this.getBlockState();
        return state.hasProperty(PelletPosyBlock.SIZE) ? state.getValue(PelletPosyBlock.SIZE) : PelletSize.ONE;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "idle", 0, state -> {
            int stage = this.getStage();
            if (stage >= 2) {
                return state.setAndContinue(IDLE_TALL);
            }
            if (stage == 1) {
                return state.setAndContinue(IDLE_LEAF);
            }
            return PlayState.STOP;   // 芽は、動かない
        }));
    }

    // 揺れ始めの時刻を、場所ごとにずらす(全部の草が、そろって揺れないように)
    @Override
    public double getTick(Object blockEntity) {
        return RenderUtils.getCurrentTick() + (this.worldPosition.hashCode() & 0xFF) * 4.0D;
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    // 背が高い(2.2ブロック)ので、下のブロックが画面の外でも、描かれるように広げる
    @Override
    public AABB getRenderBoundingBox() {
        return new AABB(this.worldPosition.offset(-1, 0, -1), this.worldPosition.offset(2, 3, 2));
    }
}