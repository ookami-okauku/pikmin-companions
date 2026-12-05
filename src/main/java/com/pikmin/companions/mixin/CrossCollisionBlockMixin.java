package com.pikmin.companions.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.pikmin.companions.PikminEntity;
import com.pikmin.companions.PikminFences;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

// ピクミンはフェンスをくぐれる(ユーザーの指定。PikminFences): フェンスの当たり判定を、ピクミンにだけ空にする
@Mixin(CrossCollisionBlock.class)
public abstract class CrossCollisionBlockMixin {

    @Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
    private void pikmin$passThroughFence(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context,
            CallbackInfoReturnable<VoxelShape> cir) {
        if (context instanceof EntityCollisionContext entityContext
                && entityContext.getEntity() instanceof PikminEntity
                && PikminFences.isPassable(state)) {
            cir.setReturnValue(Shapes.empty());
        }
    }
}
