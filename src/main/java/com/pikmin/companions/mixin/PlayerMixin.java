package com.pikmin.companions.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.pikmin.companions.AccessorySlots;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;

// プレイヤーに、アクセサリの枠の中身を持たせる・保存する・倒されたら落とす(AccessorySlots)
@Mixin(Player.class)
public abstract class PlayerMixin implements AccessorySlots.Holder {

    @Unique
    private final SimpleContainer pikmin$accessories = new SimpleContainer(AccessorySlots.SLOT_COUNT);

    @Override
    public SimpleContainer pikmin$getAccessories() {
        return pikmin$accessories;
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void pikmin$saveAccessories(CompoundTag tag, CallbackInfo ci) {
        AccessorySlots.save((Player) (Object) this, tag);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void pikmin$loadAccessories(CompoundTag tag, CallbackInfo ci) {
        AccessorySlots.load((Player) (Object) this, tag);
    }

    @Inject(method = "dropEquipment", at = @At("TAIL"))
    private void pikmin$dropAccessories(CallbackInfo ci) {
        AccessorySlots.dropOnDeath((Player) (Object) this);
    }
}
