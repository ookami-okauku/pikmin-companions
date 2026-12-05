package com.pikmin.companions;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

// お宝センサー(登録名 treasure_gauge)。設定(探知の on/off・探知対象)は、プレイヤーごとに覚える(TreasureSensorSettings)。
// 設定はインベントリの専用タブの画面から変える(右クリックでは開かない)
public class TreasureSensorItem extends Item {

    public TreasureSensorItem(Properties properties) {
        super(properties);
    }

    public static boolean isSensor(ItemStack stack) {
        return stack.getItem() instanceof TreasureSensorItem;
    }

    // 持ち物(ホットバー・オフハンドも)にセンサーがあるか(タブを出す・設定を変えられるかどうか)
    public static boolean hasAny(Player player) {
        for (ItemStack stack : player.getInventory().items) {
            if (isSensor(stack)) {
                return true;
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (isSensor(stack)) {
                return true;
            }
        }
        // インベントリのアクセサリの枠に入れていても効く(AccessorySlots)
        return AccessorySlots.any(player, stack -> isSensor(stack));
    }
}
