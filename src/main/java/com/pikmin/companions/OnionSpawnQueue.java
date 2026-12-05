package com.pikmin.companions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

// オニヨンから出るピクミンの順番待ちの列。一定の間隔で、数匹ずつ出していく
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class OnionSpawnQueue {

    // 一度に出す数(匹)
    private static final int BATCH_SIZE = 3;

    // 出す間隔(tick)。2tick = 0.1秒
    private static final int INTERVAL_TICKS = 2;

    // 順番待ちの1件分: 誰が、どのオニヨンから、何色を、あと何匹出すか
    private static class Entry {
        final UUID player;
        final ResourceKey<Level> dimension;
        final BlockPos pos;
        final PikminColor color;
        int remaining;

        Entry(UUID player, ResourceKey<Level> dimension, BlockPos pos, PikminColor color, int remaining) {
            this.player = player;
            this.dimension = dimension;
            this.pos = pos;
            this.color = color;
            this.remaining = remaining;
        }
    }

    private static final List<Entry> QUEUE = new ArrayList<>();

    // 順番待ちの列に入れる
    public static void enqueue(ServerPlayer player, ServerLevel level, BlockPos pos, PikminColor color, int count) {
        if (count > 0) {
            QUEUE.add(new Entry(player.getUUID(), level.dimension(), pos, color, count));
        }
    }

    // まだ出ていないピクミンの数(100匹の枠や、画面の数に含める)
    public static int pendingCount(UUID player, PikminColor color) {
        int sum = 0;
        for (Entry e : QUEUE) {
            if (e.player.equals(player) && e.color == color) {
                sum += e.remaining;
            }
        }
        return sum;
    }

    // 毎tick呼ばれる。一定の間隔で、列の先頭から数匹ずつ出す
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || QUEUE.isEmpty()) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % INTERVAL_TICKS != 0) {
            return;
        }

        // プレイヤーごとに、一度に出す数を数える
        Map<UUID, Integer> used = new HashMap<>();
        Iterator<Entry> it = QUEUE.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(e.player);
            ServerLevel level = server.getLevel(e.dimension);

            // 持ち主がいない、またはワールドがない場合は、出さずにオニヨンへ戻す
            if (player == null || level == null) {
                refund(server, e);
                it.remove();
                continue;
            }

            int budget = BATCH_SIZE - used.getOrDefault(e.player, 0);
            if (budget <= 0) {
                continue;
            }
            int n = Math.min(budget, e.remaining);
            for (int i = 0; i < n; i++) {
                OnionActions.spawnPikmin(level, player, e.pos, e.color);
            }
            if (n > 0) {
                // 3匹ごとに、ポンという音を1回鳴らす
                level.playSound(null, e.pos, SoundEvents.SLIME_JUMP, SoundSource.BLOCKS, 0.5F, 1.5F);
            }
            e.remaining -= n;
            used.merge(e.player, n, Integer::sum);
            if (e.remaining <= 0) {
                it.remove();
            }
        }
    }

    // ログアウトしたら、まだ出ていない分をオニヨンへ戻す
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        UUID uuid = event.getEntity().getUUID();
        Iterator<Entry> it = QUEUE.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            if (e.player.equals(uuid)) {
                refund(server, e);
                it.remove();
            }
        }
    }

    // ワールドを閉じるとき: まだ出ていない分をオニヨンへ戻して、列を空にする
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        MinecraftServer server = event.getServer();
        for (Entry e : QUEUE) {
            refund(server, e);
        }
        QUEUE.clear();
    }

    // 出なかった分を、オニヨンの中に戻す
    private static void refund(MinecraftServer server, Entry e) {
        if (e.remaining > 0) {
            OnionStorage.get(server.overworld()).addPikmin(e.player, e.color, e.remaining);
        }
    }
}