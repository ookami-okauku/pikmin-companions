package com.pikmin.companions;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

// 連れ歩けるピクミンの上限を、プレイヤーごとに保存する(ワールドのデータ)
public class FollowLimit extends SavedData {

    public static final int INITIAL = 20;   // 最初の上限
    public static final int STEP = 5;       // ガーリップ1個で増える数
    public static final int MAX = 100;      // 最大

    private static final String DATA_NAME = "pikmin_companions_follow_limit";

    private final Map<UUID, Integer> limits = new HashMap<>();

    public static FollowLimit get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(FollowLimit::load, FollowLimit::new, DATA_NAME);
    }

    public int getLimit(UUID player) {
        return this.limits.getOrDefault(player, INITIAL);
    }

    public boolean isMax(UUID player) {
        return this.getLimit(player) >= MAX;
    }

    // 上限を STEP 増やす(MAX まで)。増えたあとの上限を返す
    public int increase(UUID player) {
        int next = Math.min(MAX, this.getLimit(player) + STEP);
        this.limits.put(player, next);
        this.setDirty();
        return next;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        CompoundTag players = new CompoundTag();
        for (Map.Entry<UUID, Integer> entry : this.limits.entrySet()) {
            players.putInt(entry.getKey().toString(), entry.getValue());
        }
        tag.put("Players", players);
        return tag;
    }

    public static FollowLimit load(CompoundTag tag) {
        FollowLimit data = new FollowLimit();
        CompoundTag players = tag.getCompound("Players");
        for (String key : players.getAllKeys()) {
            try {
                int value = Math.max(INITIAL, Math.min(MAX, players.getInt(key)));
                data.limits.put(UUID.fromString(key), value);
            } catch (IllegalArgumentException ignored) {
                // 壊れた項目は、飛ばす
            }
        }
        return data;
    }
}