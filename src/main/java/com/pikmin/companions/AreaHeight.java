package com.pikmin.companions;

import java.util.UUID;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

// 畑・牧場・木こりの範囲の高さ(ユーザーの指定: 範囲ごとに高さを決められる。初めは自動 = 拠点の高さと同じ)。
// ・杭の地面(2本のうち低いほう)から、下 below 段・上 above 段まで
// ・自動(manual = false)のときは、拠点の いちばん下〜いちばん上 に合わせる(拠点がなければ DEFAULT_BELOW・DEFAULT_ABOVE)。
//   拠点の高さ・範囲が変わったら refreshOwner で合わせ直す(各データの refreshAuto)
// ・手で変えると manual = true(設定タブの「高さ」から開く client/AreaHeightScreen。SetPacket)
public record AreaHeight(boolean manual, int below, int above) {

    // ★拠点がないときの自動の高さ(前の決まった高さと同じ: 杭の地面の1段下から、上4段)
    public static final int DEFAULT_BELOW = 1;
    public static final int DEFAULT_ABOVE = 4;
    // ★手で変えられるはば(下・上)と、1回で変わる数(シフトを押しながらは STEP_MANY)
    public static final int MIN_BELOW = 0;
    public static final int MAX_BELOW = 64;
    public static final int MIN_ABOVE = 1;
    public static final int MAX_ABOVE = 128;
    public static final int STEP = 1;
    public static final int STEP_MANY = 8;

    public static final AreaHeight DEFAULT = new AreaHeight(false, DEFAULT_BELOW, DEFAULT_ABOVE);

    // 種類(SetPacket で使う。PikminEntity.WORK_FARM などと同じ番号)
    public static final byte KIND_FARM = PikminEntity.WORK_FARM;
    public static final byte KIND_PASTURE = PikminEntity.WORK_PASTURE;
    public static final byte KIND_LUMBER = PikminEntity.WORK_LUMBER;

    public int yMin(int baseY) {
        return baseY - below;
    }

    public int yMax(int baseY) {
        return Math.max(baseY + above, yMin(baseY));
    }

    // 自動なら、拠点に合わせた高さにする(手で決めたものはそのまま)
    public AreaHeight resolved(@Nullable HomeBase.Base base, int baseY) {
        if (manual) {
            return this;
        }
        if (base == null) {
            return DEFAULT;
        }
        return new AreaHeight(false, baseY - base.yMin(), base.yMax() - baseY);
    }

    // 手で変える(自動だったら、いまの高さから)
    public AreaHeight changed(int belowDelta, int aboveDelta) {
        return new AreaHeight(true, Math.max(MIN_BELOW, Math.min(MAX_BELOW, below + belowDelta)),
                Math.max(MIN_ABOVE, Math.min(MAX_ABOVE, above + aboveDelta)));
    }

    // その高さの区切り(16×16×16)が空気だけか(高い範囲を調べるとき、空の区切りを飛ばして軽くする)。
    // 読みこまれていないチャンクは false(ふつうに調べる = 呼ぶ側の isLoaded で飛ばす)
    public static boolean sectionOnlyAir(ServerLevel level, int x, int y, int z) {
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) {
            return false;
        }
        int index = chunk.getSectionIndex(y);
        if (index < 0 || index >= chunk.getSectionsCount()) {
            return true;
        }
        return chunk.getSection(index).hasOnlyAir();
    }

    // ---- 保存・送る ----

    public void save(CompoundTag tag) {
        tag.putBoolean("HeightManual", manual);
        tag.putInt("HeightBelow", below);
        tag.putInt("HeightAbove", above);
    }

    // 前のセーブ(高さなし)は自動(読みこんだあとで refreshAuto が拠点に合わせる)
    public static AreaHeight load(CompoundTag tag) {
        if (!tag.contains("HeightManual")) {
            return DEFAULT;
        }
        return new AreaHeight(tag.getBoolean("HeightManual"), tag.getInt("HeightBelow"), tag.getInt("HeightAbove"));
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBoolean(manual);
        buf.writeVarInt(below);
        buf.writeVarInt(above);
    }

    public static AreaHeight read(FriendlyByteBuf buf) {
        return new AreaHeight(buf.readBoolean(), buf.readVarInt(), buf.readVarInt());
    }

    // ---- 自動の高さを拠点に合わせる ----

    // 新しく作る範囲の高さ(自動)
    public static AreaHeight autoFor(ServerLevel level, UUID owner, int baseY) {
        return DEFAULT.resolved(HomeBase.get(level).getBase(owner), baseY);
    }

    // 拠点の高さ・範囲が変わったとき: その人の畑・牧場・木こりの自動の高さを合わせ直して、画面へ知らせる
    public static void refreshOwner(ServerLevel level, UUID owner) {
        HomeBase.Base base = HomeBase.get(level).getBase(owner);
        FarmArea.get(level).refreshAuto(owner, base);
        PastureArea.get(level).refreshAuto(owner, base);
        LumberData.get(level).refreshAuto(owner, base);
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
        if (player != null && player.level() == level) {
            FarmArea.sync(player);
            PastureArea.sync(player);
            LumberData.sync(player);
        }
    }

    // ---- 画面 → サーバー: 高さを変える ----

    public enum Op { BELOW_DOWN, BELOW_UP, ABOVE_DOWN, ABOVE_UP, AUTO }

    public static class SetPacket {
        private final byte kind;
        private final int index;
        private final Op op;
        private final boolean many;

        public SetPacket(byte kind, int index, Op op, boolean many) {
            this.kind = kind;
            this.index = index;
            this.op = op;
            this.many = many;
        }

        public static void encode(SetPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.kind);
            buf.writeVarInt(msg.index);
            buf.writeEnum(msg.op);
            buf.writeBoolean(msg.many);
        }

        public static SetPacket decode(FriendlyByteBuf buf) {
            return new SetPacket(buf.readByte(), buf.readVarInt(), buf.readEnum(Op.class), buf.readBoolean());
        }

        public static void handle(SetPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                ServerLevel level = player.serverLevel();
                UUID owner = player.getUUID();
                HomeBase.Base base = HomeBase.get(level).getBase(owner);
                java.util.function.BiFunction<AreaHeight, Integer, AreaHeight> apply = (h, baseY) -> {
                    int s = msg.many ? STEP_MANY : STEP;
                    return switch (msg.op) {
                        case BELOW_DOWN -> h.changed(-s, 0);
                        case BELOW_UP -> h.changed(s, 0);
                        case ABOVE_DOWN -> h.changed(0, -s);
                        case ABOVE_UP -> h.changed(0, s);
                        case AUTO -> DEFAULT.resolved(base, baseY);
                    };
                };
                switch (msg.kind) {
                    case KIND_FARM -> {
                        FarmArea.get(level).changeHeight(owner, msg.index, apply);
                        FarmArea.sync(player);
                    }
                    case KIND_PASTURE -> {
                        PastureArea.get(level).changeHeight(owner, msg.index, apply);
                        PastureArea.sync(player);
                    }
                    case KIND_LUMBER -> {
                        LumberData.get(level).changeHeight(owner, msg.index, apply);
                        LumberData.sync(player);
                    }
                    default -> { }
                }
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
