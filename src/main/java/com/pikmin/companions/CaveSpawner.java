package com.pikmin.companions;

import java.util.Optional;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

// どうくつの中だけの、追加の出現(チャッピー・ウジンコ)。
// マイクラのふつうの出現は、高さ64の狭いどうくつでは、床の高さに当たりにくくて、なかなか出ない。
// そこで、どうくつの中では、SPAWN_INTERVAL ごとに、プレイヤーのまわりの床を探して、
// その場所のバイオームの出現リスト(worldgen/biome の spawners の monster)から、群れを出す
public final class CaveSpawner {

    // ★出現を試す間かく(tick。40 = 2秒に1回)
    private static final int SPAWN_INTERVAL = 40;
    // ★プレイヤーのまわりに、チャッピーとウジンコが、これだけいたら、もう出さない(数える範囲も)
    private static final int MAX_NEARBY = 16;
    private static final double COUNT_RANGE = 64.0D;
    // ★出す場所の、プレイヤーからの横の距離(近すぎると、目の前に急に出る)
    private static final int MIN_DISTANCE = 20;
    private static final int MAX_DISTANCE = 48;
    // ★床を探す、プレイヤーの高さからの上下の範囲
    private static final int SEARCH_HEIGHT = 12;
    // ★1回で、出せる場所を探す回数
    private static final int POSITION_TRIES = 4;
    // ★群れの仲間を、最初の場所から、この範囲(横)に散らす。1匹ごとに探す回数
    private static final int GROUP_SPREAD = 3;
    private static final int GROUP_TRIES = 6;

    private CaveSpawner() {
    }

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener(CaveSpawner::onLevelTick);
    }

    private static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        if (!CaveTravel.isCave(level) || level.getGameTime() % SPAWN_INTERVAL != 0
                || level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || countNearby(level, player) >= MAX_NEARBY) {
                continue;
            }
            for (int i = 0; i < POSITION_TRIES; i++) {
                BlockPos pos = pickFloor(level, player);
                if (pos != null && spawnGroup(level, pos)) {
                    break;
                }
            }
        }
    }

    // プレイヤーのまわりの、チャッピー・ウジンコ(♂も♀も)・イモガエルの数
    private static int countNearby(ServerLevel level, ServerPlayer player) {
        return level.getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(COUNT_RANGE),
                e -> e instanceof BulborbEntity || e instanceof SheargrubMaleEntity || e instanceof YellowWollyhopEntity).size();
    }

    // プレイヤーから少し離れた、どうくつの中の床(空気で、足元が固い場所)
    @Nullable
    private static BlockPos pickFloor(ServerLevel level, ServerPlayer player) {
        RandomSource random = level.random;
        double angle = random.nextDouble() * Math.PI * 2.0D;
        int dist = MIN_DISTANCE + random.nextInt(MAX_DISTANCE - MIN_DISTANCE + 1);
        int x = Mth.floor(player.getX() + Math.cos(angle) * dist);
        int z = Mth.floor(player.getZ() + Math.sin(angle) * dist);
        if (!CaveArea.isInside(x, z)) {
            return null;
        }
        int top = Math.min(player.getBlockY() + SEARCH_HEIGHT, level.getMaxBuildHeight() - 2);
        int bottom = Math.max(player.getBlockY() - SEARCH_HEIGHT, level.getMinBuildHeight() + 1);
        // 上と下のどちらから探すかを、ランダムにする(いつも同じ階にばかり出ないように)
        boolean down = random.nextBoolean();
        for (int i = 0; i <= top - bottom; i++) {
            int y = down ? top - i : bottom + i;
            BlockPos pos = new BlockPos(x, y, z);
            if (isFloor(level, pos)) {
                return pos;
            }
        }
        return null;
    }

    private static boolean isFloor(ServerLevel level, BlockPos pos) {
        BlockState here = level.getBlockState(pos);
        BlockPos below = pos.below();
        return here.isAir() && level.getBlockState(pos.above()).isAir()
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    // その場所のバイオームの出現リストから1つ選んで、群れを出す。1匹でも出たら true
    private static boolean spawnGroup(ServerLevel level, BlockPos pos) {
        RandomSource random = level.random;
        Optional<MobSpawnSettings.SpawnerData> picked =
                level.getBiome(pos).value().getMobSettings().getMobs(MobCategory.MONSTER).getRandom(random);
        if (picked.isEmpty()) {
            return false;
        }
        MobSpawnSettings.SpawnerData data = picked.get();
        int count = data.minCount + random.nextInt(Math.max(1, data.maxCount - data.minCount + 1));
        SpawnGroupData group = null;
        boolean spawned = false;
        for (int n = 0; n < count; n++) {
            for (int t = 0; t < GROUP_TRIES; t++) {
                BlockPos p = n == 0 && t == 0 ? pos : findNear(level, pos, random);
                if (p == null || !SpawnPlacements.checkSpawnRules(data.type, level, MobSpawnType.NATURAL, p, random)) {
                    continue;
                }
                Entity entity = data.type.create(level);
                if (!(entity instanceof Mob mob)) {
                    return spawned;
                }
                mob.moveTo(p.getX() + 0.5D, p.getY(), p.getZ() + 0.5D, random.nextFloat() * 360.0F, 0.0F);
                if (!level.noCollision(mob) || level.containsAnyLiquid(mob.getBoundingBox())) {
                    continue;
                }
                group = mob.finalizeSpawn(level, level.getCurrentDifficultyAt(p), MobSpawnType.NATURAL, group, null);
                level.addFreshEntityWithPassengers(mob);
                spawned = true;
                break;
            }
        }
        return spawned;
    }

    // 群れの仲間を出す、近くの床(高さは上下1まで)
    @Nullable
    private static BlockPos findNear(ServerLevel level, BlockPos base, RandomSource random) {
        int dx = random.nextInt(GROUP_SPREAD * 2 + 1) - GROUP_SPREAD;
        int dz = random.nextInt(GROUP_SPREAD * 2 + 1) - GROUP_SPREAD;
        for (int dy = 1; dy >= -1; dy--) {
            BlockPos p = base.offset(dx, dy, dz);
            if (isFloor(level, p)) {
                return p;
            }
        }
        return null;
    }
}
