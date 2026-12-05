package com.pikmin.companions;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

// オニヨンの中のピクミンの数を、プレイヤーごと・色ごとに保存する(ワールドのデータ)
// 花・つぼみで入っている数も、覚えておく
public class OnionStorage extends SavedData {

    // 色ごとの上限
    public static final int MAX_PER_COLOR = 9999;

    private static final String DATA_NAME = "pikmin_companions_onion_counts";

    private final Map<UUID, EnumMap<PikminColor, Integer>> data = new HashMap<>();

    // 花・つぼみで入っている数。[0] = 花、[1] = つぼみ(残りは、葉)
    private final Map<UUID, EnumMap<PikminColor, int[]>> stages = new HashMap<>();

    // 名前・ベテランを覚えておくピクミン(色ごと、入った順)。PikminEntity.saveProfile。出すときに前から使う(ユーザーの指定)
    private final Map<UUID, EnumMap<PikminColor, java.util.List<CompoundTag>>> profiles = new HashMap<>();

    // 入れたピクミン1匹の、育ち具合と、名前・ベテランを覚える(addPikmin で入った分だけ呼ぶ)
    public void remember(UUID player, PikminColor color, PikminEntity pikmin) {
        this.addStage(player, color, pikmin.getGrowthStage());
        this.addProfile(player, color, pikmin);
    }

    public void addProfile(UUID player, PikminColor color, PikminEntity pikmin) {
        CompoundTag profile = pikmin.saveProfile();
        if (profile == null) {
            return;
        }
        this.profiles.computeIfAbsent(player, k -> new EnumMap<>(PikminColor.class))
                .computeIfAbsent(color, k -> new java.util.ArrayList<>()).add(profile);
        this.setDirty();
    }

    // 出すピクミン1匹の、名前・ベテラン(なければ null)
    @javax.annotation.Nullable
    public CompoundTag takeProfile(UUID player, PikminColor color) {
        EnumMap<PikminColor, java.util.List<CompoundTag>> byColor = this.profiles.get(player);
        java.util.List<CompoundTag> list = byColor == null ? null : byColor.get(color);
        if (list == null || list.isEmpty()) {
            return null;
        }
        this.setDirty();
        return list.remove(0);
    }

    // オニヨンの中で使われている、自動の名前の番号
    public java.util.List<Integer> usedAutoNames(UUID player) {
        java.util.List<Integer> used = new java.util.ArrayList<>();
        EnumMap<PikminColor, java.util.List<CompoundTag>> byColor = this.profiles.get(player);
        if (byColor != null) {
            for (java.util.List<CompoundTag> list : byColor.values()) {
                for (CompoundTag t : list) {
                    if (t.contains("Name")) {
                        used.add(PikminEntity.autoNameIndex(net.minecraft.network.chat.Component.Serializer.fromJson(t.getString("Name"))));
                    }
                }
            }
        }
        return used;
    }

    // ワールドの保存データを取得する(なければ新しく作る)
    public static OnionStorage get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(OnionStorage::load, OnionStorage::new, DATA_NAME);
    }

    public int getCount(UUID player, PikminColor color) {
        EnumMap<PikminColor, Integer> counts = this.data.get(player);
        return counts == null ? 0 : counts.getOrDefault(color, 0);
    }

    // 増やす。実際に増えた数を返す(上限を超える分は増えない)
    public int addPikmin(UUID player, PikminColor color, int amount) {
        int current = this.getCount(player, color);
        int added = Math.max(0, Math.min(amount, MAX_PER_COLOR - current));
        if (added > 0) {
            this.data.computeIfAbsent(player, k -> new EnumMap<>(PikminColor.class))
                    .put(color, current + added);
            this.setDirty();
        }
        return added;
    }

    // 減らす。実際に減った数を返す(入っている数より多くは減らない)
    public int removePikmin(UUID player, PikminColor color, int amount) {
        int current = this.getCount(player, color);
        int removed = Math.max(0, Math.min(amount, current));
        if (removed > 0) {
            this.data.computeIfAbsent(player, k -> new EnumMap<>(PikminColor.class))
                    .put(color, current - removed);
            this.setDirty();
        }
        return removed;
    }

    // 入れたピクミン1匹の、育ち具合を覚える(花・つぼみのときだけ)。addPikmin で入った分だけ、呼ぶ
    public void addStage(UUID player, PikminColor color, int stage) {
        int index;
        if (stage == PikminEntity.STAGE_FLOWER) {
            index = 0;
        } else if (stage == PikminEntity.STAGE_BUD) {
            index = 1;
        } else {
            return;   // 葉は、覚えない
        }
        this.stages.computeIfAbsent(player, k -> new EnumMap<>(PikminColor.class))
                .computeIfAbsent(color, k -> new int[2])[index]++;
        this.setDirty();
    }

    // 出すピクミン1匹の、育ち具合を決める。花 → つぼみ → 葉 の順に、出ていく
    public int takeStage(UUID player, PikminColor color) {
        EnumMap<PikminColor, int[]> byColor = this.stages.get(player);
        int[] counts = (byColor == null) ? null : byColor.get(color);
        if (counts == null) {
            return PikminEntity.STAGE_LEAF;
        }
        if (counts[0] > 0) {
            counts[0]--;
            this.setDirty();
            return PikminEntity.STAGE_FLOWER;
        }
        if (counts[1] > 0) {
            counts[1]--;
            this.setDirty();
            return PikminEntity.STAGE_BUD;
        }
        return PikminEntity.STAGE_LEAF;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        CompoundTag players = new CompoundTag();
        for (Map.Entry<UUID, EnumMap<PikminColor, Integer>> entry : this.data.entrySet()) {
            CompoundTag counts = new CompoundTag();
            for (Map.Entry<PikminColor, Integer> c : entry.getValue().entrySet()) {
                counts.putInt(c.getKey().getId(), c.getValue());
            }
            players.put(entry.getKey().toString(), counts);
        }
        tag.put("Players", players);

        // 花・つぼみの数
        CompoundTag stagePlayers = new CompoundTag();
        for (Map.Entry<UUID, EnumMap<PikminColor, int[]>> entry : this.stages.entrySet()) {
            CompoundTag counts = new CompoundTag();
            for (Map.Entry<PikminColor, int[]> c : entry.getValue().entrySet()) {
                counts.putIntArray(c.getKey().getId(), c.getValue());
            }
            stagePlayers.put(entry.getKey().toString(), counts);
        }
        tag.put("Stages", stagePlayers);

        // 名前・ベテラン
        CompoundTag profilePlayers = new CompoundTag();
        for (Map.Entry<UUID, EnumMap<PikminColor, java.util.List<CompoundTag>>> entry : this.profiles.entrySet()) {
            CompoundTag byColor = new CompoundTag();
            for (Map.Entry<PikminColor, java.util.List<CompoundTag>> c : entry.getValue().entrySet()) {
                net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
                list.addAll(c.getValue());
                byColor.put(c.getKey().getId(), list);
            }
            profilePlayers.put(entry.getKey().toString(), byColor);
        }
        tag.put("Profiles", profilePlayers);
        return tag;
    }

    public static OnionStorage load(CompoundTag tag) {
        OnionStorage storage = new OnionStorage();
        CompoundTag players = tag.getCompound("Players");
        for (String key : players.getAllKeys()) {
            UUID uuid;
            try {
                uuid = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            CompoundTag counts = players.getCompound(key);
            EnumMap<PikminColor, Integer> map = new EnumMap<>(PikminColor.class);
            for (PikminColor color : PikminColor.values()) {
                if (counts.contains(color.getId())) {
                    map.put(color, counts.getInt(color.getId()));
                }
            }
            storage.data.put(uuid, map);
        }

        // 花・つぼみの数(古いデータには、ないので、そのときは全部が葉)
        CompoundTag stagePlayers = tag.getCompound("Stages");
        for (String key : stagePlayers.getAllKeys()) {
            UUID uuid;
            try {
                uuid = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            CompoundTag counts = stagePlayers.getCompound(key);
            EnumMap<PikminColor, int[]> map = new EnumMap<>(PikminColor.class);
            for (PikminColor color : PikminColor.values()) {
                int[] saved = counts.getIntArray(color.getId());
                if (saved.length == 2) {
                    map.put(color, new int[] {Math.max(0, saved[0]), Math.max(0, saved[1])});
                }
            }
            storage.stages.put(uuid, map);
        }

        CompoundTag profilePlayers = tag.getCompound("Profiles");
        for (String key : profilePlayers.getAllKeys()) {
            UUID uuid;
            try {
                uuid = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            CompoundTag byColor = profilePlayers.getCompound(key);
            EnumMap<PikminColor, java.util.List<CompoundTag>> map = new EnumMap<>(PikminColor.class);
            for (PikminColor color : PikminColor.values()) {
                net.minecraft.nbt.ListTag list = byColor.getList(color.getId(), net.minecraft.nbt.Tag.TAG_COMPOUND);
                if (!list.isEmpty()) {
                    java.util.List<CompoundTag> out = new java.util.ArrayList<>();
                    for (int i = 0; i < list.size(); i++) {
                        out.add(list.getCompound(i));
                    }
                    map.put(color, out);
                }
            }
            storage.profiles.put(uuid, map);
        }
        return storage;
    }
}