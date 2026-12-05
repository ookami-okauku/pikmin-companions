package com.pikmin.companions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 持ち主がワールドから出ている間、その人のピクミン(住人・係もふくめ全部)と芽を、しまっておく(ユーザーの指定:
// マルチで抜けたらいっしょに消えて、入り直したら元の場所・状態のまま現れる)。
// ・しまう: OwnerLeaveReturn.onPlayerLoggedOut(抜けた瞬間)と、PikminEntity / PikminSproutEntity の tickOwnerOffline
//   (そのとき読みこまれていなかった子が、あとで読みこまれて持ち主がいないまま OFFLINE_RETURN_TICKS たったとき)
// ・戻す: 持ち主がいる間、RESTORE_INTERVAL ごとに、元の場所のチャンクが読みこまれていれば、そのまま出す
//   (読みこまれていない場所の子は、だれかがそこへ行って読みこまれたときに出る)
// 中身は、マイクラがチャンクに保存するのと同じ形(entity の NBT)なので、運んでいたもの・名前・育ち具合なども、そのまま
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class OwnerAwayStash extends SavedData {

    private static final String DATA_NAME = "pikmin_owner_stash";
    // ★戻せるか調べる間かく(20tick = 1秒)
    public static final int RESTORE_INTERVAL = 20;

    private record Entry(String dimension, CompoundTag entity) {}

    private final Map<UUID, List<Entry>> stash = new HashMap<>();

    // 1匹をしまって、ワールドから消す。しまえなかったら false(そのまま残る)
    public static boolean stash(Entity entity, UUID owner) {
        if (owner == null || !(entity.level() instanceof ServerLevel level) || entity.isRemoved()) {
            return false;
        }
        CompoundTag tag = new CompoundTag();
        if (!entity.saveAsPassenger(tag)) {   // オッチンに乗っていても、その子だけ保存する
            return false;
        }
        OwnerAwayStash data = get(level.getServer());
        data.stash.computeIfAbsent(owner, k -> new ArrayList<>())
                .add(new Entry(level.dimension().location().toString(), tag));
        data.setDirty();
        entity.stopRiding();
        entity.discard();   // 運んでいたものは落とさない(NBT に入っている)
        return true;
    }

    // しまってある子の、自動の名前の番号(名前のかぶりを減らすため。PikminEntity.giveAutoNameIfNone)
    public static List<Integer> usedAutoNames(MinecraftServer server, UUID owner) {
        List<Integer> used = new ArrayList<>();
        List<Entry> list = get(server).stash.get(owner);
        if (list != null) {
            for (Entry e : list) {
                if (e.entity().contains("CustomName", Tag.TAG_STRING)) {
                    try {
                        used.add(PikminEntity.autoNameIndex(Component.Serializer.fromJson(e.entity().getString("CustomName"))));
                    } catch (Exception ignored) {
                        // 名前が読めなければ数えない
                    }
                }
            }
        }
        return used;
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity().getServer() != null) {
            restoreLoaded(event.getEntity().getServer(), event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % RESTORE_INTERVAL != 0) {
            return;
        }
        MinecraftServer server = event.getServer();
        OwnerAwayStash data = get(server);
        if (data.stash.isEmpty()) {
            return;
        }
        for (UUID owner : new ArrayList<>(data.stash.keySet())) {
            if (server.getPlayerList().getPlayer(owner) != null) {
                restoreLoaded(server, owner);
            }
        }
    }

    // 元の場所のチャンクが読みこまれている子を、ワールドに戻す
    private static void restoreLoaded(MinecraftServer server, UUID owner) {
        OwnerAwayStash data = get(server);
        List<Entry> list = data.stash.get(owner);
        if (list == null) {
            return;
        }
        boolean changed = false;
        for (Iterator<Entry> it = list.iterator(); it.hasNext(); ) {
            Entry e = it.next();
            ResourceLocation dim = ResourceLocation.tryParse(e.dimension());
            ServerLevel level = dim == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
            if (level == null) {
                continue;   // その世界がいまない(MOD を外した など): 消さずに待つ
            }
            ListTag pos = e.entity().getList("Pos", Tag.TAG_DOUBLE);
            if (pos.size() < 3) {
                it.remove();
                changed = true;
                continue;
            }
            int cx = Mth.floor(pos.getDouble(0)) >> 4;
            int cz = Mth.floor(pos.getDouble(2)) >> 4;
            if (!level.areEntitiesLoaded(ChunkPos.asLong(cx, cz))) {
                continue;   // まだ読みこまれていない: あとで
            }
            it.remove();
            changed = true;
            if (e.entity().hasUUID("UUID") && level.getEntity(e.entity().getUUID("UUID")) != null) {
                continue;   // もういる(念のため。2匹にしない)
            }
            Entity entity = EntityType.loadEntityRecursive(e.entity(), level, x -> x);
            if (entity != null) {
                level.addFreshEntity(entity);
            }
        }
        if (list.isEmpty()) {
            data.stash.remove(owner);
        }
        if (changed) {
            data.setDirty();
        }
    }

    // ---- 保存 ----

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag owners = new ListTag();
        for (Map.Entry<UUID, List<Entry>> me : this.stash.entrySet()) {
            CompoundTag o = new CompoundTag();
            o.putUUID("Owner", me.getKey());
            ListTag entries = new ListTag();
            for (Entry e : me.getValue()) {
                CompoundTag t = new CompoundTag();
                t.putString("Dim", e.dimension());
                t.put("Entity", e.entity());
                entries.add(t);
            }
            o.put("Entries", entries);
            owners.add(o);
        }
        tag.put("Owners", owners);
        return tag;
    }

    private static OwnerAwayStash load(CompoundTag tag) {
        OwnerAwayStash data = new OwnerAwayStash();
        ListTag owners = tag.getList("Owners", Tag.TAG_COMPOUND);
        for (int i = 0; i < owners.size(); i++) {
            CompoundTag o = owners.getCompound(i);
            if (!o.hasUUID("Owner")) {
                continue;
            }
            List<Entry> list = new ArrayList<>();
            ListTag entries = o.getList("Entries", Tag.TAG_COMPOUND);
            for (int j = 0; j < entries.size(); j++) {
                CompoundTag t = entries.getCompound(j);
                list.add(new Entry(t.getString("Dim"), t.getCompound("Entity")));
            }
            if (!list.isEmpty()) {
                data.stash.put(o.getUUID("Owner"), list);
            }
        }
        return data;
    }

    public static OwnerAwayStash get(MinecraftServer server) {
        return server.getLevel(Level.OVERWORLD).getDataStorage()
                .computeIfAbsent(OwnerAwayStash::load, OwnerAwayStash::new, DATA_NAME);
    }
}
