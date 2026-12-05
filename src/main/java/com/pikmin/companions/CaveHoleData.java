package com.pikmin.companions;

import java.util.HashMap;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;

// どうくつの世界ごとに、各階の「下への穴」の位置を覚えておく(上りの穴から1つ上の階へ戻ったとき、その穴のとなりに着くため)。
// ワールドの data フォルダに、pikmin_cave_holes.dat として保存される
public class CaveHoleData extends SavedData {

    private static final String FILE_NAME = "pikmin_cave_holes";

    // 区画(CaveArea.CELL_SIZE ごと)→ その階の下への穴(MAIN の位置)
    private final Map<Long, BlockPos> downHoles = new HashMap<>();

    public static CaveHoleData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(CaveHoleData::load, CaveHoleData::new, FILE_NAME);
    }

    private static long key(int x, int z) {
        return ChunkPos.asLong(Math.floorDiv(x, CaveArea.CELL_SIZE), Math.floorDiv(z, CaveArea.CELL_SIZE));
    }

    // (x, z) がある階の、下への穴(まだ作っていなければ null)
    @Nullable
    public BlockPos getDownHole(int x, int z) {
        return this.downHoles.get(key(x, z));
    }

    public void setDownHole(BlockPos main) {
        this.downHoles.put(key(main.getX(), main.getZ()), main.immutable());
        this.setDirty();
    }

    // 区画(=階)→ 大地のエキスの卵を置いた「入った回」の番号(入るたびに1つ増える。古い回の卵は消える)
    private final Map<Long, Integer> eggVisits = new HashMap<>();

    public int getEggVisit(int x, int z) {
        return this.eggVisits.getOrDefault(key(x, z), 0);
    }

    // 次の回にする(新しい番号を返す)
    public int nextEggVisit(int x, int z) {
        int visit = this.getEggVisit(x, z) + 1;
        this.eggVisits.put(key(x, z), visit);
        this.setDirty();
        return visit;
    }

    private static CaveHoleData load(CompoundTag tag) {
        CaveHoleData data = new CaveHoleData();
        ListTag eggs = tag.getList("EggVisits", Tag.TAG_COMPOUND);
        for (int i = 0; i < eggs.size(); i++) {
            CompoundTag e = eggs.getCompound(i);
            data.eggVisits.put(e.getLong("Cell"), e.getInt("Visit"));
        }
        ListTag list = tag.getList("DownHoles", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            data.downHoles.put(e.getLong("Cell"), BlockPos.of(e.getLong("Pos")));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<Long, BlockPos> e : this.downHoles.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("Cell", e.getKey());
            c.putLong("Pos", e.getValue().asLong());
            list.add(c);
        }
        tag.put("DownHoles", list);
        ListTag eggs = new ListTag();
        for (Map.Entry<Long, Integer> e : this.eggVisits.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("Cell", e.getKey());
            c.putInt("Visit", e.getValue());
            eggs.add(c);
        }
        tag.put("EggVisits", eggs);
        return tag;
    }
}
