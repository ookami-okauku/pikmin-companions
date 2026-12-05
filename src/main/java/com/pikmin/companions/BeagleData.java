package com.pikmin.companions;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

// ビーグル号の、プレイヤーごとの記録(出したオッチン・クールタイム・入っているオッチン・解放した取引)。ワールドに保存される
public class BeagleData extends SavedData {
    private static final String NAME = "pikmin_companions_beagle";

    private static class Entry {
        @Nullable
        UUID oatchi;            // ビーグル号で出して、いま外にいるオッチン
        long cooldownEnd;       // この時刻(ゲーム時間)まで、出せない
        @Nullable
        CompoundTag stored;     // ビーグル号に入っているオッチン(状態を丸ごと保存)
        final Set<String> unlocks = new HashSet<>();   // 解放した取引の名前(BeagleMerchant.Unlock の id)
    }

    private final Map<UUID, Entry> entries = new HashMap<>();

    public static BeagleData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(BeagleData::load, BeagleData::new, NAME);
    }

    private Entry entry(UUID player) {
        return this.entries.computeIfAbsent(player, k -> new Entry());
    }

    public long getCooldownEnd(UUID player) {
        Entry e = this.entries.get(player);
        return e == null ? 0L : e.cooldownEnd;
    }

    @Nullable
    public UUID getOatchi(UUID player) {
        Entry e = this.entries.get(player);
        return e == null ? null : e.oatchi;
    }

    public void setOatchi(UUID player, @Nullable UUID oatchi) {
        this.entry(player).oatchi = oatchi;
        this.setDirty();
    }

    public boolean hasStored(UUID player) {
        Entry e = this.entries.get(player);
        return e != null && e.stored != null;
    }

    @Nullable
    public CompoundTag getStored(UUID player) {
        Entry e = this.entries.get(player);
        return e == null ? null : e.stored;
    }

    public void setStored(UUID player, @Nullable CompoundTag tag) {
        this.entry(player).stored = tag;
        this.setDirty();
    }

    // 取引を解放しているか(ボスの証を渡したか)
    public boolean hasUnlock(UUID player, String unlockId) {
        Entry e = this.entries.get(player);
        return e != null && e.unlocks.contains(unlockId);
    }

    // 取引を解放する。もう解放していたら false
    public boolean addUnlock(UUID player, String unlockId) {
        boolean added = this.entry(player).unlocks.add(unlockId);
        if (added) {
            this.setDirty();
        }
        return added;
    }

    // オッチンが倒れた: 持ち主のクールタイムを始める
    public void onOatchiDeath(UUID oatchi, long cooldownEnd) {
        for (Entry e : this.entries.values()) {
            if (oatchi.equals(e.oatchi)) {
                e.oatchi = null;
                e.cooldownEnd = cooldownEnd;
                this.setDirty();
            }
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Entry> me : this.entries.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putUUID("Player", me.getKey());
            if (me.getValue().oatchi != null) {
                t.putUUID("Oatchi", me.getValue().oatchi);
            }
            t.putLong("CooldownEnd", me.getValue().cooldownEnd);
            if (me.getValue().stored != null) {
                t.put("Stored", me.getValue().stored);
            }
            ListTag unlocks = new ListTag();
            for (String id : me.getValue().unlocks) {
                unlocks.add(StringTag.valueOf(id));
            }
            t.put("Unlocks", unlocks);
            list.add(t);
        }
        tag.put("Entries", list);
        return tag;
    }

    public static BeagleData load(CompoundTag tag) {
        BeagleData data = new BeagleData();
        ListTag list = tag.getList("Entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            Entry e = new Entry();
            if (t.hasUUID("Oatchi")) {
                e.oatchi = t.getUUID("Oatchi");
            }
            e.cooldownEnd = t.getLong("CooldownEnd");
            if (t.contains("Stored", Tag.TAG_COMPOUND)) {
                e.stored = t.getCompound("Stored");
            }
            ListTag unlocks = t.getList("Unlocks", Tag.TAG_STRING);
            for (int j = 0; j < unlocks.size(); j++) {
                e.unlocks.add(unlocks.getString(j));
            }
            data.entries.put(t.getUUID("Player"), e);
        }
        return data;
    }
}