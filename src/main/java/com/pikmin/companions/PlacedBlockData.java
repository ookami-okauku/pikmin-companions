package com.pikmin.companions;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

// プレイヤーなどが置いたブロック(シザイが出ない場所)の記録。ディメンションごとに、ワールドに保存される
public class PlacedBlockData extends SavedData {
    private static final String NAME = "pikmin_companions_placed";

    private final LongOpenHashSet placed = new LongOpenHashSet();

    public static PlacedBlockData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(PlacedBlockData::load, PlacedBlockData::new, NAME);
    }

    public void add(BlockPos pos) {
        if (this.placed.add(pos.asLong())) {
            this.setDirty();
        }
    }

    // 記録されていれば、消して、true を返す
    public boolean remove(BlockPos pos) {
        boolean removed = this.placed.remove(pos.asLong());
        if (removed) {
            this.setDirty();
        }
        return removed;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putLongArray("Placed", this.placed.toLongArray());
        return tag;
    }

    public static PlacedBlockData load(CompoundTag tag) {
        PlacedBlockData data = new PlacedBlockData();
        for (long l : tag.getLongArray("Placed")) {
            data.placed.add(l);
        }
        return data;
    }
}