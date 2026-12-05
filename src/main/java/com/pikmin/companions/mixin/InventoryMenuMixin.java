package com.pikmin.companions.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.pikmin.companions.AccessorySlots;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

// マイクラのインベントリ(InventoryMenu)のいちばん後ろ(46番から)に、アクセサリの枠を足す(AccessorySlots)。
// いちばん後ろなので、マイクラの枠の番号(0〜45)は変わらない(ほかの MOD も足すことがあるので、番号では探さない)
@Mixin(InventoryMenu.class)
public abstract class InventoryMenuMixin extends RecipeBookMenu<CraftingContainer> {

    // 持ち物・ホットバーの枠(ここから Shift+クリックしたアクセサリは、アクセサリの枠へ)
    private static final int PIKMIN$INV_START = 9;
    private static final int PIKMIN$INV_END = 45;

    protected InventoryMenuMixin(MenuType<?> type, int id) {
        super(type, id);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void pikmin$addAccessorySlots(Inventory inventory, boolean active, Player owner, CallbackInfo ci) {
        SimpleContainer box = AccessorySlots.get(owner);
        for (int i = 0; i < AccessorySlots.SLOT_COUNT; i++) {
            this.addSlot(new AccessorySlots.AccessorySlot(owner, box, i));
        }
    }

    // Shift+クリック: 持ち物のアクセサリは、空いているアクセサリの枠へ。
    // アクセサリの枠からは、マイクラのふつうの処理(持ち物へ移す)のまま
    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
    private void pikmin$quickMoveAccessory(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        if (index < PIKMIN$INV_START || index >= PIKMIN$INV_END) {
            return;
        }
        Slot from = this.slots.get(index);
        ItemStack stack = from.getItem();
        if (!AccessorySlots.isAccessory(stack)) {
            return;
        }
        for (Slot to : this.slots) {
            if (to instanceof AccessorySlots.AccessorySlot && !to.hasItem() && to.mayPlace(stack)) {
                to.setByPlayer(stack.split(1));
                from.setChanged();
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
        }
    }
}
