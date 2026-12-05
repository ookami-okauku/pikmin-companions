package com.pikmin.companions;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

// ビーグル号のインベントリ(全プレイヤー共通。ワールドに保存される。ビーグル号を壊しても消えない)
public class BeagleStorage extends SavedData {
    private static final String NAME = "pikmin_companions_beagle_storage";
    public static final int ROWS = 6;
    public static final int SIZE = ROWS * 9;

    private final SimpleContainer container = new SimpleContainer(SIZE);

    public BeagleStorage() {
        // 中身が変わったら、保存する印を付ける
        this.container.addListener(c -> this.setDirty());
    }

    public static BeagleStorage get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(BeagleStorage::load, BeagleStorage::new, NAME);
    }

    public SimpleContainer getContainer() {
        return this.container;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (int i = 0; i < SIZE; i++) {
            ItemStack stack = this.container.getItem(i);
            if (!stack.isEmpty()) {
                CompoundTag t = new CompoundTag();
                t.putInt("Slot", i);
                stack.save(t);
                list.add(t);
            }
        }
        tag.put("Items", list);
        return tag;
    }

    public static BeagleStorage load(CompoundTag tag) {
        BeagleStorage data = new BeagleStorage();
        ListTag list = tag.getList("Items", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            int slot = t.getInt("Slot");
            if (slot >= 0 && slot < SIZE) {
                data.container.setItem(slot, ItemStack.of(t));
            }
        }
        return data;
    }
}