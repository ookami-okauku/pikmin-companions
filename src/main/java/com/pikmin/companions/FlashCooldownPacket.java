package com.pikmin.companions;

import java.util.function.Supplier;

import com.pikmin.companions.client.ClientFlashCooldown;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

// サーバー → 画面: フラッシュバーストのクールタイムが始まったことを知らせる
public class FlashCooldownPacket {

    private final int ticks;

    public FlashCooldownPacket(int ticks) {
        this.ticks = ticks;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(this.ticks);
    }

    public static FlashCooldownPacket decode(FriendlyByteBuf buf) {
        return new FlashCooldownPacket(buf.readVarInt());
    }

    public static void handle(FlashCooldownPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientFlashCooldown.start(msg.ticks)));
        ctx.get().setPacketHandled(true);
    }
}