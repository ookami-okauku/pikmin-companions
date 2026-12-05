package com.pikmin.companions.client;

import com.pikmin.companions.AccessorySlots;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.PikminText;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ContainerScreenEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// インベントリの画面の、アクセサリの枠(AccessorySlots)の見た目。
// マイクラのインベントリの絵には枠がないので、枠の絵(マイクラのインベントリの絵の、持ち物の1マス)を描く。
// 空の枠にマウスを乗せると、何を入れる枠か出す
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, value = Dist.CLIENT)
public class AccessorySlotsClient {

    private static final ResourceLocation INVENTORY_TEXTURE = new ResourceLocation("textures/gui/container/inventory.png");
    // マイクラのインベントリの絵の中の、1マスの枠の場所(持ち物のいちばん左上)と大きさ
    private static final int FRAME_U = 7;
    private static final int FRAME_V = 83;
    private static final int FRAME_SIZE = 18;

    // クリエイティブのインベントリを開いているか(開いていたら枠を出さない。AccessorySlot.isActive)
    public static boolean isCreativeScreenOpen() {
        return Minecraft.getInstance().screen instanceof CreativeModeInventoryScreen;
    }

    // 枠の絵: 背景のすぐあと(アイテムより先)に描く
    @SubscribeEvent
    public static void onBackground(ContainerScreenEvent.Render.Background event) {
        if (!(event.getContainerScreen() instanceof InventoryScreen screen)) {
            return;
        }
        GuiGraphics g = event.getGuiGraphics();
        for (Slot slot : screen.getMenu().slots) {
            if (slot instanceof AccessorySlots.AccessorySlot) {
                g.blit(INVENTORY_TEXTURE, screen.getGuiLeft() + slot.x - 1, screen.getGuiTop() + slot.y - 1,
                        FRAME_U, FRAME_V, FRAME_SIZE, FRAME_SIZE);
            }
        }
    }

    // 空の枠の説明(アイテムが入っていれば、マイクラのアイテムの説明が出る)
    @SubscribeEvent
    public static void onRenderPost(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof InventoryScreen screen)) {
            return;
        }
        Slot slot = screen.getSlotUnderMouse();
        if (slot instanceof AccessorySlots.AccessorySlot && !slot.hasItem()
                && screen.getMenu().getCarried().isEmpty()) {
            event.getGuiGraphics().renderTooltip(Minecraft.getInstance().font,
                    PikminText.msg("accessory_slot"), event.getMouseX(), event.getMouseY());
        }
    }
}
