package com.pikmin.companions;

import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

// 「この敵を、しばらく振動させて」という、サーバーから画面への手紙
public class ShakePacket {

    private final int entityId;
    private final int ticks;

    public ShakePacket(int entityId, int ticks) {
        this.entityId = entityId;
        this.ticks = ticks;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(this.entityId);
        buf.writeVarInt(this.ticks);
    }

    public static ShakePacket decode(FriendlyByteBuf buf) {
        return new ShakePacket(buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(ShakePacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.pikmin.companions.client.ClientShake.start(msg.entityId, msg.ticks)));
        ctx.get().setPacketHandled(true);
    }
}