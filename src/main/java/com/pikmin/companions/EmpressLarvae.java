package com.pikmin.companions;

import javax.annotation.Nullable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

// クイーンチャッピーの幼生(チャッピーの子ども)を産む処理。クイーンチャッピー本体とは分けておく。
// 幼生は BulborbLarvaEntity(EmpressBulblaxes.BULBORB_LARVA)。産む条件を変えるときは canSpawn を直す
public final class EmpressLarvae {

    private EmpressLarvae() {
    }

    // 幼生の種類
    @Nullable
    private static EntityType<?> larvaType() {
        return EmpressBulblaxes.BULBORB_LARVA.get();
    }

    // まわりにいる幼生の数
    public static int countNear(EmpressBulblaxEntity boss, double range) {
        EntityType<?> type = larvaType();
        if (type == null) {
            return 0;
        }
        AABB box = boss.getBoundingBox().inflate(range);
        return boss.level().getEntities((Entity) null, box, e -> e.getType() == type && e.isAlive()).size();
    }

    // ★産むアニメを始めてよいか(いまは、幼生の数が最大より少なければよい)
    public static boolean canSpawn(EmpressBulblaxEntity boss, int max, double range) {
        return countNear(boss, range) < max;
    }

    // 1匹産む(産めたら true)。幼生がまだないときは、何もしない
    public static boolean spawn(EmpressBulblaxEntity boss, Vec3 pos, int max, double range) {
        EntityType<?> type = larvaType();
        if (type == null || !(boss.level() instanceof ServerLevel level) || countNear(boss, range) >= max) {
            return false;
        }
        Entity larva = type.create(level);
        if (larva == null) {
            return false;
        }
        larva.moveTo(pos.x, pos.y, pos.z, boss.getRandom().nextFloat() * 360.0F, 0.0F);
        if (larva instanceof net.minecraft.world.entity.Mob mob) {
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.MOB_SUMMONED, null, null);
        }
        return level.addFreshEntity(larva);
    }
}
