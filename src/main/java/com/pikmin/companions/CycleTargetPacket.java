package com.pikmin.companions;

import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

// 「対象を切り替える」キーを押したことを、サーバーに伝える(中身は、なし)
public class CycleTargetPacket {

    public CycleTargetPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static CycleTargetPacket decode(FriendlyByteBuf buf) {
        return new CycleTargetPacket();
    }

    public static void handle(CycleTargetPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player == null) {
                return;
            }

            // 乗っていて、トツゲキ笛を持っているとき: 笛の対象は、オッチンで固定
            if (OatchiEntity.getRidden(player) != null) {
                ItemStack main = player.getMainHandItem();
                ItemStack off = player.getOffhandItem();
                boolean horn = main.getItem() instanceof PikminChargeItem
                        || (!(main.getItem() instanceof PikminHandItem) && off.getItem() instanceof PikminChargeItem);
                if (horn) {
                    player.displayClientMessage(PikminText.msg("cycle_horn_riding"), true);
                    return;
                }
            }

            PikminThrowSelection.cycle(player);
        });
        ctx.get().setPacketHandled(true);
    }
}