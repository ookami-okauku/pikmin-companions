package com.pikmin.companions;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;

// ビーグル号のインベントリ画面(チェストの画面を使う)
public class BeagleStorageMenu extends ChestMenu {
    public static final int TAB_BUTTON_ID = 100;   // タブを押したときの合図(取引 ⇔ インベントリ)
    public static final String TITLE_KEY = "container.pikmin_companions_mod.beagle_storage";

    private BeagleStorageMenu(int id, Inventory inventory, Container container) {
        super(MenuType.GENERIC_9x6, id, inventory, container, BeagleStorage.ROWS);
    }

    public static void open(ServerPlayer player) {
        Container container = BeagleStorage.get(player.serverLevel()).getContainer();
        player.openMenu(new SimpleMenuProvider(
                (id, inventory, p) -> new BeagleStorageMenu(id, inventory, container),
                Component.translatable(TITLE_KEY)));
    }

    // タブが押されたら、取引画面に切り替える
    @Override
    public boolean clickMenuButton(Player player, int buttonId) {
        if (buttonId == TAB_BUTTON_ID && player instanceof ServerPlayer serverPlayer) {
            BeagleMerchant.open(serverPlayer);
            return true;
        }
        return false;
    }
}