package com.pikmin.companions;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraftforge.network.NetworkEvent;

// 画面 → サーバー: 色ごとの「連れていく数」を決定する
public class OnionConfirmPacket {

    private final BlockPos pos;
    private final Map<PikminColor, Integer> targets;

    public OnionConfirmPacket(BlockPos pos, Map<PikminColor, Integer> targets) {
        this.pos = pos;
        this.targets = targets;
    }

    // 手紙を書く
    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(this.pos);
        buf.writeVarInt(this.targets.size());
        for (Map.Entry<PikminColor, Integer> entry : this.targets.entrySet()) {
            buf.writeUtf(entry.getKey().getId());
            buf.writeVarInt(entry.getValue());
        }
    }

    // 手紙を読む(おかしな値は、範囲内に収める)
    public static OnionConfirmPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int size = Math.min(buf.readVarInt(), PikminColor.values().length);
        Map<PikminColor, Integer> map = new EnumMap<>(PikminColor.class);
        for (int i = 0; i < size; i++) {
            PikminColor color = PikminColor.fromId(buf.readUtf());
            int amount = Mth.clamp(buf.readVarInt(), 0, OnionActions.MAX_FOLLOWING);
            if (color != null) {
                map.put(color, amount);
            }
        }
        return new OnionConfirmPacket(pos, map);
    }

    // 手紙が届いたとき(サーバー側で実行される)
    public static void handle(OnionConfirmPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer sender = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (sender != null) {
                OnionActions.confirm(sender, msg.pos, msg.targets);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}