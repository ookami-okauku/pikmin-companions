package com.pikmin.companions;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

// 野生のオニヨンを、すでに見つけたプレイヤーと色(ワールドのデータとして保存する)
public class OnionDiscovery extends SavedData {

    private static final String DATA_NAME = "pikmin_companions_onion_discovery";

    // "プレイヤーUUID|ブロックID" の形で保存する
    private final Set<String> discovered = new HashSet<>();

    public static OnionDiscovery get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(OnionDiscovery::load, OnionDiscovery::new, DATA_NAME);
    }

    private static String key(UUID player, String onionId) {
        return player + "|" + onionId;
    }

    public boolean hasDiscovered(UUID player, String onionId) {
        return this.discovered.contains(key(player, onionId));
    }

    public void markDiscovered(UUID player, String onionId) {
        if (this.discovered.add(key(player, onionId))) {
            this.setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (String entry : this.discovered) {
            list.add(StringTag.valueOf(entry));
        }
        tag.put("found", list);
        return tag;
    }

    public static OnionDiscovery load(CompoundTag tag) {
        OnionDiscovery result = new OnionDiscovery();
        ListTag list = tag.getList("found", Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            result.discovered.add(list.getString(i));
        }
        return result;
    }
}