package com.pikmin.companions.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.pikmin.companions.FireGuards;

import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

// ガードつき焚き火(FireGuards)に、マイクラの焚き火のブロックエンティティ(料理・煙)を使えるようにする
@Mixin(BlockEntityType.class)
public abstract class BlockEntityTypeMixin {

    @Inject(method = "isValid", at = @At("HEAD"), cancellable = true)
    private void pikmin$allowGuardedCampfire(BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this == BlockEntityType.CAMPFIRE && state.getBlock() instanceof FireGuards.GuardedCampfireBlock) {
            cir.setReturnValue(true);
        }
    }
}
