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
import software.bernie.geckolib.util.GeckoLibUtil;

// 仕切弁ボックス・地下への穴の中身(北西のすみの MAIN だけが持つ)。ふたのアニメを動かす
public class ValveBoxBlockEntity extends BlockEntity implements GeoBlockEntity {

    // ふたのアニメ(仕切弁ボックス用と、地下への穴用。ファイルの中の名前がちがう)
    private static final RawAnimation[] VALVE_BOX_ANIMS = anims("valve_box");
    private static final RawAnimation[] CAVE_HOLE_ANIMS = anims("cave_hole");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    // 一度でも開いたのを見たか(見ていなければ、閉じるアニメではなく、閉じたままの形にする)
    private boolean seenOpen = false;

    public ValveBoxBlockEntity(BlockPos pos, BlockState state) {
        super(isCaveHole(state) ? ValveBoxes.CAVE_HOLE_BE.get() : ValveBoxes.VALVE_BOX_BE.get(), pos, state);
    }

    // 地下への穴か(仕切弁ボックスでなければ)
    public static boolean isCaveHole(BlockState state) {
        return state.getBlock() instanceof ValveBoxBlock block && block.isDeeper();
    }

    // 0 = 閉じたまま、1 = 開く、2 = 閉じる
    private static RawAnimation[] anims(String name) {
        return new RawAnimation[]{
                RawAnimation.begin().thenLoop("animation." + name + ".closed"),
                RawAnimation.begin().thenPlay("animation." + name + ".open"),
                RawAnimation.begin().thenPlay("animation." + name + ".close")};
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "lid", 0, state -> {
            BlockState blockState = this.getBlockState();
            RawAnimation[] a = isCaveHole(blockState) ? CAVE_HOLE_ANIMS : VALVE_BOX_ANIMS;
            boolean open = blockState.hasProperty(ValveBoxBlock.OPEN) && blockState.getValue(ValveBoxBlock.OPEN);
            if (open) {
                this.seenOpen = true;
                return state.setAndContinue(a[1]);
            }
            return state.setAndContinue(this.seenOpen ? a[2] : a[0]);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    // 横2×2ぶんと、開いたふたが見える範囲で描く(画面の端で消えないように)
    @Override
    public AABB getRenderBoundingBox() {
        return new AABB(this.worldPosition.offset(-1, 0, -1), this.worldPosition.offset(3, 3, 3));
    }
}
