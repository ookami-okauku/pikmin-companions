package com.pikmin.companions;

import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

// サーバー → 画面: 「この敵は、氷ピクミンに何回殴られたか」(0 = 円グラフを消す)
public class IceGaugePacket {

    private final int entityId;
    private final int hits;

    public IceGaugePacket(int entityId, int hits) {
        this.entityId = entityId;
        this.hits = hits;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(this.entityId);
        buf.writeVarInt(this.hits);
    }

    public static IceGaugePacket decode(FriendlyByteBuf buf) {
        return new IceGaugePacket(buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(IceGaugePacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.pikmin.companions.client.IceFreezeGauge.set(msg.entityId, msg.hits)));
        ctx.get().setPacketHandled(true);
    }
}
