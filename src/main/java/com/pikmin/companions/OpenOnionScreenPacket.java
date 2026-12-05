package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.pikmin.companions.client.OnionClientHooks;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

// サーバー → 画面: オニヨンの画面を開く。表示する数も一緒に送る
public class OpenOnionScreenPacket {

    // 色ごとの情報
    //   inOnion   : オニヨン内の数
    //   nearby    : 連れ歩き中のうち、オニヨンの近くにいて、しまえる数
    //   following : 連れ歩き中の数(遠くにいるものも含む)
    public record ColorInfo(PikminColor color, int inOnion, int nearby, int following) {
    }

    private final BlockPos pos;
    private final int totalFollowing;
    private final int maxFollowing;   // ★追加: このプレイヤーの、連れ歩ける上限
    private final List<ColorInfo> colors;

    public OpenOnionScreenPacket(BlockPos pos, int totalFollowing, int maxFollowing, List<ColorInfo> colors) {
        this.pos = pos;
        this.totalFollowing = totalFollowing;
        this.maxFollowing = maxFollowing;
        this.colors = colors;
    }

    public BlockPos getPos() {
        return this.pos;
    }

    // 全色の連れ歩きの合計(このオニヨンで使えない色も含む)
    public int getTotalFollowing() {
        return this.totalFollowing;
    }

    // ★追加: 連れ歩ける上限
    public int getMaxFollowing() {
        return this.maxFollowing;
    }

    public List<ColorInfo> getColors() {
        return this.colors;
    }

    // 手紙を書く
    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(this.pos);
        buf.writeVarInt(this.totalFollowing);
        buf.writeVarInt(this.maxFollowing);
        buf.writeVarInt(this.colors.size());
        for (ColorInfo info : this.colors) {
            buf.writeUtf(info.color().getId());
            buf.writeVarInt(info.inOnion());
            buf.writeVarInt(info.nearby());
            buf.writeVarInt(info.following());
        }
    }

    // 手紙を読む
    public static OpenOnionScreenPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int total = buf.readVarInt();
        int max = buf.readVarInt();
        int size = buf.readVarInt();
        List<ColorInfo> list = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            PikminColor color = PikminColor.fromId(buf.readUtf());
            int inOnion = buf.readVarInt();
            int nearby = buf.readVarInt();
            int following = buf.readVarInt();
            if (color != null) {
                list.add(new ColorInfo(color, inOnion, nearby, following));
            }
        }
        return new OpenOnionScreenPacket(pos, total, max, list);
    }

    // 手紙が届いたとき: 画面を開く(画面側でだけ実行する)
    public static void handle(OpenOnionScreenPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> OnionClientHooks.openOnionScreen(msg)));
        ctx.get().setPacketHandled(true);
    }
}