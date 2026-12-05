package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

// ピクミンの一覧(ユーザーの指定: 地上に出ているピクミンを、名前・役職・ベテランポイントで確認する)。
// インベントリのタブ「ピクミン一覧」(client/PikminListScreen)を開くと、RequestPacket → サーバーが、持ち主のピクミン(読みこまれているもの、全部の世界)を集めて ListPacket で送る
public final class PikminRoster {

    // 役職
    public static final byte ROLE_FOLLOWING = 0;
    public static final byte ROLE_DISMISSED = 1;
    public static final byte ROLE_RESIDENT = 2;
    public static final byte ROLE_FARM = 3;
    public static final byte ROLE_PASTURE = 4;
    public static final byte ROLE_LUMBER = 5;
    // ★一度に送る数の上限(多すぎるときは、ポイントの多い順にここまで)
    public static final int MAX_ENTRIES = 1000;

    private PikminRoster() {
    }

    // 1匹ぶん
    public record Entry(UUID id, Component name, String color, byte role, int site, byte veteran, int points, int nextPoints,
                        byte personality, byte affection) {
    }

    // そのピクミンの役職と、係なら何番の範囲か(畑 1 など、設定タブと同じ番号)
    private static Entry entryOf(ServerLevel level, UUID owner, PikminEntity p) {
        byte role;
        int site = 0;
        if (p.isWorker()) {
            long id = p.getWorkSite();
            switch (p.getWorkKind()) {
                case PikminEntity.WORK_FARM -> {
                    role = ROLE_FARM;
                    List<FarmArea.Farm> list = FarmArea.get(level).getFarms(owner);
                    for (int i = 0; i < list.size(); i++) {
                        if (list.get(i).id() == id) {
                            site = i + 1;
                        }
                    }
                }
                case PikminEntity.WORK_PASTURE -> {
                    role = ROLE_PASTURE;
                    List<PastureArea.Pasture> list = PastureArea.get(level).getPastures(owner);
                    for (int i = 0; i < list.size(); i++) {
                        if (list.get(i).id() == id) {
                            site = i + 1;
                        }
                    }
                }
                default -> {
                    role = ROLE_LUMBER;
                    List<LumberData.Forest> list = LumberData.get(level).getForests(owner);
                    for (int i = 0; i < list.size(); i++) {
                        if (list.get(i).id() == id) {
                            site = i + 1;
                        }
                    }
                }
            }
        } else if (p.isResident()) {
            role = ROLE_RESIDENT;
        } else if (p.isFollowing()) {
            role = ROLE_FOLLOWING;
        } else {
            role = ROLE_DISMISSED;
        }
        Component name = p.hasCustomName() && p.getCustomName() != null ? p.getCustomName() : PikminText.pikminName(p.getPikminColor());
        return new Entry(p.getUUID(), name, p.getPikminColor().getId(), role, site, p.getVeteranLevel(), p.getVeteranPoints(), p.getNextVeteranPoints(),
                p.getPersonality(), (byte) p.getAffectionLevel());
    }

    public static List<Entry> collect(ServerPlayer player) {
        UUID owner = player.getUUID();
        List<Entry> list = new ArrayList<>();
        for (ServerLevel level : player.server.getAllLevels()) {
            for (PikminEntity p : level.getEntities(EntityTypeTest.forClass(PikminEntity.class),
                    p -> p.isAlive() && owner.equals(p.getOwnerUUID()))) {
                list.add(entryOf(level, owner, p));
            }
        }
        list.sort(Comparator.comparingInt(Entry::points).reversed());
        return list.size() > MAX_ENTRIES ? new ArrayList<>(list.subList(0, MAX_ENTRIES)) : list;
    }

    // ★一覧で名前をクリックしたピクミンが光る時間(tick)
    public static final int HIGHLIGHT_TICKS = 200;

    // ---- 画面 → サーバー: 一覧で名前をクリックした。そのピクミンをしばらく光らせて、場所を知らせる(ユーザーの指定) ----
    public static class HighlightPacket {
        private final UUID id;

        public HighlightPacket(UUID id) {
            this.id = id;
        }

        public static void encode(HighlightPacket msg, FriendlyByteBuf buf) {
            buf.writeUUID(msg.id);
        }

        public static HighlightPacket decode(FriendlyByteBuf buf) {
            return new HighlightPacket(buf.readUUID());
        }

        public static void handle(HighlightPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = ctx.get().getSender();
            ctx.get().enqueueWork(() -> {
                if (player == null) {
                    return;
                }
                for (ServerLevel level : player.server.getAllLevels()) {
                    if (level.getEntity(msg.id) instanceof PikminEntity p && p.isAlive() && player.getUUID().equals(p.getOwnerUUID())) {
                        p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.GLOWING,
                                HIGHLIGHT_TICKS, 0, false, false));
                        Component name = p.hasCustomName() && p.getCustomName() != null ? p.getCustomName() : PikminText.pikminName(p.getPikminColor());
                        if (level == player.level()) {
                            player.displayClientMessage(PikminText.msg("roster_highlight", name, (int) Math.sqrt(p.distanceToSqr(player)),
                                    p.getBlockX(), p.getBlockY(), p.getBlockZ()), true);
                        } else {
                            player.displayClientMessage(PikminText.msg("roster_highlight_other", name, p.getBlockX(), p.getBlockY(), p.getBlockZ()), true);
                        }
                        return;
                    }
                }
                player.displayClientMessage(PikminText.msg("roster_highlight_missing"), true);
            });
            ctx.get().setPacketHandled(true);
        }
    }

    // ---- 画面 → サーバー: 一覧がほしい ----
    public static class RequestPacket {
        public static void encode(RequestPacket msg, FriendlyByteBuf buf) {
        }

        public static RequestPacket decode(FriendlyByteBuf buf) {
            return new RequestPacket();
        }

        public static void handle(RequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = ctx.get().getSender();
            ctx.get().enqueueWork(() -> {
                if (player != null) {
                    PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new ListPacket(collect(player)));
                }
            });
            ctx.get().setPacketHandled(true);
        }
    }

    // ---- サーバー → 画面: 一覧 ----
    public static class ListPacket {
        public final List<Entry> entries;

        public ListPacket(List<Entry> entries) {
            this.entries = entries;
        }

        public static void encode(ListPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.entries.size());
            for (Entry e : msg.entries) {
                buf.writeUUID(e.id());
                buf.writeComponent(e.name());
                buf.writeUtf(e.color());
                buf.writeByte(e.role());
                buf.writeVarInt(e.site());
                buf.writeByte(e.veteran());
                buf.writeVarInt(e.points());
                buf.writeVarInt(e.nextPoints());
                buf.writeByte(e.personality());
                buf.writeByte(e.affection());
            }
        }

        public static ListPacket decode(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            List<Entry> list = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                list.add(new Entry(buf.readUUID(), buf.readComponent(), buf.readUtf(), buf.readByte(), buf.readVarInt(), buf.readByte(),
                        buf.readVarInt(), buf.readVarInt(), buf.readByte(), buf.readByte()));
            }
            return new ListPacket(list);
        }

        public static void handle(ListPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> com.pikmin.companions.client.PikminListScreen.receive(msg.entries));
            ctx.get().setPacketHandled(true);
        }
    }
}
