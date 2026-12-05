package com.pikmin.companions;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

// お宝センサーの設定(探知の on/off・探知対象)。プレイヤーごと(ユーザーの指定)。
// 中身はプレイヤーのデータ(getPersistentData の SAVE_KEY)に覚え、生き返っても引きつぐ(ピクミンの設定と同じ)。
// 画面側には SyncPacket で知らせる。画面で変えたら SetPacket
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public final class TreasureSensorSettings {

    private static final String SAVE_KEY = "PikminTreasureSensor";
    private static final String ENABLED_KEY = "Enabled";
    private static final String TARGET_KEY = "Target";

    // ★はじめの探知の on/off(探知対象は、はじめは選んでいない)
    public static final boolean DEFAULT_ENABLED = true;
    // ★設定の手紙を受けつける間かく(tick)。連打されても、これより速くは変えない
    private static final int CHANGE_INTERVAL_TICKS = 2;

    // 画面側が覚えておく、いまの値(サーバーから SyncPacket で届く)
    private static boolean clientEnabled = DEFAULT_ENABLED;
    private static String clientTarget = "";

    // ---- サーバー側 ----

    public static boolean isEnabled(Player player) {
        CompoundTag tag = player.getPersistentData().getCompound(SAVE_KEY);
        return tag.contains(ENABLED_KEY) ? tag.getBoolean(ENABLED_KEY) : DEFAULT_ENABLED;
    }

    // いまの探知対象(選んでいない・知らない名前なら null)
    @Nullable
    public static TreasureTargets.Target getTarget(Player player) {
        return TreasureTargets.get(player.getPersistentData().getCompound(SAVE_KEY).getString(TARGET_KEY));
    }

    public static void set(ServerPlayer player, boolean enabled, @Nullable TreasureTargets.Target target) {
        CompoundTag tag = player.getPersistentData().getCompound(SAVE_KEY);
        tag.putBoolean(ENABLED_KEY, enabled);
        if (target == null) {
            tag.remove(TARGET_KEY);
        } else {
            tag.putString(TARGET_KEY, target.id);
        }
        player.getPersistentData().put(SAVE_KEY, tag);
        sync(player);
    }

    public static void sync(ServerPlayer player) {
        TreasureTargets.Target target = getTarget(player);
        PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new SyncPacket(isEnabled(player), target == null ? "" : target.id));
    }

    // ---- 画面側 ----

    public static boolean isEnabledClient() {
        return clientEnabled;
    }

    @Nullable
    public static TreasureTargets.Target getTargetClient() {
        return TreasureTargets.get(clientTarget);
    }

    // 画面で変えた: サーバーへ送る。画面の表示がすぐ変わるように、手元の値も変える(サーバーの値で上書きされる)
    public static void changeFromClient(boolean enabled, @Nullable TreasureTargets.Target target) {
        clientEnabled = enabled;
        clientTarget = target == null ? "" : target.id;
        PikminNetwork.CHANNEL.sendToServer(new SetPacket(enabled, clientTarget));
    }

    // ---- 生き返ったとき・世界に入ったとき・出たとき ----

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag old = event.getOriginal().getPersistentData();
        if (old.contains(SAVE_KEY)) {
            event.getEntity().getPersistentData().put(SAVE_KEY, old.getCompound(SAVE_KEY).copy());
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SetPacket.LAST_CHANGE.remove(event.getEntity().getUUID());
    }

    // ---- 手紙 ----

    // 画面 → サーバー: 設定を変えた
    public static class SetPacket {
        private final boolean enabled;
        private final String targetId;   // "" = 選んでいない

        // プレイヤーごとの、最後に受けつけた時刻(連打を防ぐ)
        private static final Map<UUID, Long> LAST_CHANGE = new HashMap<>();

        public SetPacket(boolean enabled, String targetId) {
            this.enabled = enabled;
            this.targetId = targetId;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(this.enabled);
            buf.writeUtf(this.targetId, 64);
        }

        public static SetPacket decode(FriendlyByteBuf buf) {
            return new SetPacket(buf.readBoolean(), buf.readUtf(64));
        }

        public static void handle(SetPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                long now = player.level().getGameTime();
                Long last = LAST_CHANGE.get(player.getUUID());
                boolean tooFast = last != null && now >= last && now - last < CHANGE_INTERVAL_TICKS;
                TreasureTargets.Target target = TreasureTargets.get(msg.targetId);
                boolean badTarget = target == null && !msg.targetId.isEmpty();   // 知らない対象は受けつけない
                // センサーを持っていないときも受けつけない(画面の途中でなくしたとき)
                if (tooFast || badTarget || !TreasureSensorItem.hasAny(player)) {
                    sync(player);   // 画面の表示を、いまの値に戻す
                    return;
                }
                LAST_CHANGE.put(player.getUUID(), now);
                set(player, msg.enabled, target);
            });
            ctx.get().setPacketHandled(true);
        }
    }

    // サーバー → 画面: いまの値
    public static class SyncPacket {
        private final boolean enabled;
        private final String targetId;

        public SyncPacket(boolean enabled, String targetId) {
            this.enabled = enabled;
            this.targetId = targetId;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(this.enabled);
            buf.writeUtf(this.targetId, 64);
        }

        public static SyncPacket decode(FriendlyByteBuf buf) {
            return new SyncPacket(buf.readBoolean(), buf.readUtf(64));
        }

        public static void handle(SyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                clientEnabled = msg.enabled;
                clientTarget = msg.targetId;
            });
            ctx.get().setPacketHandled(true);
        }
    }

    private TreasureSensorSettings() {
    }
}
