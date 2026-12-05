package com.pikmin.companions;

import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

// 乗っている人の画面 → サーバー: 「ジャンプした」と知らせる(中身は、なし)
// サーバーが、まわりのプレイヤー全員に、jump のアニメーションを流す
public class OatchiJumpPacket {

    public OatchiJumpPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static OatchiJumpPacket decode(FriendlyByteBuf buf) {
        return new OatchiJumpPacket();
    }

    public static void handle(OatchiJumpPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) {
                OatchiEntity ridden = OatchiEntity.getRidden(player);
                if (ridden != null) {
                    ridden.playJumpAnim();
                }
            }
        });
        ctx.get().setPacketHandled(true);
    }
}