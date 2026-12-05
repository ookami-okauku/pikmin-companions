package com.pikmin.companions.client;

import org.lwjgl.glfw.GLFW;

import com.pikmin.companions.BeagleStorageMenu;
import com.pikmin.companions.Beagles;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// ビーグル号の画面(取引・インベントリ)に、切り替えのタブを付ける
@Mod.EventBusSubscriber(modid = Beagles.MOD, value = Dist.CLIENT)
public class BeagleTabs {
    private static final String TRADE_TITLE_KEY = "container.pikmin_companions_mod.beagle";
    private static final int TAB_WIDTH = 64;
    private static final int TAB_HEIGHT = 20;
    private static final int TAB_X = 6;                       // ウィンドウの左端からの距離(固定)
    private static final long RESTORE_WINDOW_MS = 3000L;      // タブを押してから、この時間内に開いた画面で、位置を戻す

    // タブを押したときの、マウスの位置(ウィンドウの座標)
    private static double savedX;
    private static double savedY;
    private static long savedTime = 0L;

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        boolean isTrade = screen instanceof MerchantScreen
                && hasTitle(screen, TRADE_TITLE_KEY);
        boolean isStorage = screen instanceof ContainerScreen
                && hasTitle(screen, BeagleStorageMenu.TITLE_KEY);
        if (!isTrade && !isStorage) {
            return;
        }

        // タブで切り替えたあとなら、マウスを、押した位置に戻す
        restoreMouse();

        AbstractContainerScreen<?> gui = (AbstractContainerScreen<?>) screen;
        // 位置は、ウィンドウの左端・縦の中央に固定(画面の大きさに、影響されない)
        int x = TAB_X;
        int y = screen.height / 2 - TAB_HEIGHT - 1;

        // 取引タブ(いま取引画面なら、押せない)
        Button trade = Button.builder(Component.translatable("gui.pikmin_companions_mod.tab_trade"),
                        b -> switchTab(gui))
                .bounds(x, y, TAB_WIDTH, TAB_HEIGHT).build();
        trade.active = !isTrade;
        event.addListener(trade);

        // インベントリタブ(いまインベントリ画面なら、押せない)
        Button storage = Button.builder(Component.translatable("gui.pikmin_companions_mod.tab_storage"),
                        b -> switchTab(gui))
                .bounds(x, y + TAB_HEIGHT + 2, TAB_WIDTH, TAB_HEIGHT).build();
        storage.active = !isStorage;
        event.addListener(storage);
    }

    // サーバーに「タブが押された」と伝える(サーバー側で、もう一方の画面を開き直す)
    private static void switchTab(AbstractContainerScreen<?> gui) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameMode == null) {
            return;
        }
        // 切り替えると、マウスが中央に戻るので、いまの位置を覚えておく
        savedX = mc.mouseHandler.xpos();
        savedY = mc.mouseHandler.ypos();
        savedTime = System.currentTimeMillis();
        mc.gameMode.handleInventoryButtonClick(gui.getMenu().containerId, BeagleStorageMenu.TAB_BUTTON_ID);
    }

    // 覚えておいた位置に、マウスを戻す
    private static void restoreMouse() {
        if (savedTime == 0L || System.currentTimeMillis() - savedTime > RESTORE_WINDOW_MS) {
            savedTime = 0L;
            return;
        }
        savedTime = 0L;
        GLFW.glfwSetCursorPos(Minecraft.getInstance().getWindow().getWindow(), savedX, savedY);
    }

    private static boolean hasTitle(Screen screen, String key) {
        return screen.getTitle().getContents() instanceof TranslatableContents t && t.getKey().equals(key);
    }
}