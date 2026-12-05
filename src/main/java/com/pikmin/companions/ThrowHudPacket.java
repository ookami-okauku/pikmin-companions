package com.pikmin.companions;

import java.util.function.Supplier;

import com.pikmin.companions.client.ClientThrowHud;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

// サーバー → 画面: 投げる色と、次の候補の色(と、その匹数)を知らせる
public class ThrowHudPacket {

    // オッチンを表す名前(色の名前と、かぶらないもの)
    public static final String OATCHI_ID = "oatchi";

    // 色の名前(空なら、なし)
    private final String selected;
    private final int selectedCount;
    private final String next;
    private final int nextCount;

    public ThrowHudPacket(String selected, int selectedCount, String next, int nextCount) {
        this.selected = selected;
        this.selectedCount = selectedCount;
        this.next = next;
        this.nextCount = nextCount;
    }

    // 手紙を書く
    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(this.selected);
        buf.writeVarInt(this.selectedCount);
        buf.writeUtf(this.next);
        buf.writeVarInt(this.nextCount);
    }

    // 手紙を読む
    public static ThrowHudPacket decode(FriendlyByteBuf buf) {
        String selected = buf.readUtf();
        int selectedCount = buf.readVarInt();
        String next = buf.readUtf();
        int nextCount = buf.readVarInt();
        return new ThrowHudPacket(selected, selectedCount, next, nextCount);
    }

    // 手紙が届いたとき(画面側で実行される)
    public static void handle(ThrowHudPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                ClientThrowHud.set(
                        PikminColor.fromId(msg.selected), OATCHI_ID.equals(msg.selected), msg.selectedCount,
                        PikminColor.fromId(msg.next), OATCHI_ID.equals(msg.next), msg.nextCount)));
        ctx.get().setPacketHandled(true);
    }
}