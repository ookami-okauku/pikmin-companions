package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityTypeTest;

// 拠点の住人の任命・解除(ユーザーの指定: 係と同じ。拠点の杭でピクミンを右クリック / 拠点の設定タブの「住人 +1 / +10 / 全員解除」)。
// 住人をやめると連れ歩きに戻る。「全員解除」は係でない住人だけ(係は畑・家畜・木こりの設定タブでやめさせる)。
// 読みこまれていない住人は、WorkerAssign.Releases の「解除の回」(種類 PikminEntity.WORK_RESIDENT_KEY)で、読みこまれたときにやめる
public final class ResidentAssign {

    // ★まとめて任命できるのは、持ち主が拠点からこの距離(ブロック)以内にいるとき
    private static final double BULK_RANGE = 64.0D;
    // ★まとめて任命するとき、連れ歩き中のピクミンを探す広さ(持ち主から、ブロック)
    private static final double FOLLOWER_SEARCH = 48.0D;

    private ResidentAssign() {
    }

    // 拠点の杭でピクミンを右クリック: 住人(係も)なら外して連れ歩きに、そうでなければ住人にする
    public static void toggle(Player player, PikminEntity pikmin) {
        if (!(pikmin.level() instanceof ServerLevel level)) {
            return;
        }
        if (pikmin.isHomeBound()) {
            pikmin.leaveHome();
            player.displayClientMessage(PikminText.msg("resident_released", PikminText.pikminName(pikmin.getPikminColor())), true);
            level.playSound(null, pikmin.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 0.8F);
            syncAll(player);
            return;
        }
        HomeBase.Base base = HomeBase.get(level).getBase(player.getUUID());
        if (base == null) {
            player.displayClientMessage(PikminText.msg("resident_no_base"), true);
            return;
        }
        pikmin.assignResident();
        player.displayClientMessage(PikminText.msg("resident_set", PikminText.pikminName(pikmin.getPikminColor())), true);
        effect(level, pikmin);
        syncAll(player);
    }

    private static void effect(ServerLevel level, PikminEntity pikmin) {
        level.playSound(null, pikmin.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.7F, 1.2F);
        level.sendParticles(ParticleTypes.HEART, pikmin.getX(), pikmin.getY() + 0.8D, pikmin.getZ(), 3, 0.3D, 0.3D, 0.3D, 0.0D);
    }

    private static boolean canBulkAssign(PikminEntity p, UUID owner) {
        return p.isAlive() && owner.equals(p.getOwnerUUID()) && p.isFollowing() && !p.isHomeBound()
                && !p.isThrown() && !p.isDowned() && !p.isLatched() && !p.isPanicking() && !p.isDancing()
                && !p.isShocked() && !p.isPassenger();
    }

    // 設定タブの「住人 +1 / +10」: 連れ歩き中のピクミンを、持ち主に近い順に住人にする
    public static void bulkAdd(ServerPlayer player, int want) {
        ServerLevel level = player.serverLevel();
        HomeBase.Base base = HomeBase.get(level).getBase(player.getUUID());
        if (base == null) {
            player.displayClientMessage(PikminText.msg("resident_no_base"), true);
            return;
        }
        if (!base.isInside(player.getX(), player.getY(), player.getZ(), BULK_RANGE)) {
            player.displayClientMessage(PikminText.msg("resident_too_far", (int) BULK_RANGE), true);
            return;
        }
        List<PikminEntity> followers = new ArrayList<>(level.getEntitiesOfClass(PikminEntity.class,
                player.getBoundingBox().inflate(FOLLOWER_SEARCH), p -> canBulkAssign(p, player.getUUID())));
        followers.sort(Comparator.comparingDouble(p -> p.distanceToSqr(player)));
        int done = 0;
        for (PikminEntity p : followers) {
            if (done >= want) {
                break;
            }
            p.assignResident();
            level.sendParticles(ParticleTypes.HEART, p.getX(), p.getY() + 0.8D, p.getZ(), 2, 0.3D, 0.3D, 0.3D, 0.0D);
            done++;
        }
        if (done == 0) {
            player.displayClientMessage(PikminText.msg("worker_bulk_none"), true);
            return;
        }
        player.displayClientMessage(PikminText.msg("resident_bulk_added", done), true);
        level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.7F, 1.2F);
    }

    // 設定タブの「全員解除」: 係でない住人を全員、連れ歩きに戻す(読みこまれていない住人も、読みこまれたときに)
    public static void releaseAll(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        WorkerAssign.Releases.get(level).bump(player.getUUID(), PikminEntity.WORK_RESIDENT_KEY, 0L);
        List<? extends PikminEntity> residents = level.getEntities(EntityTypeTest.forClass(PikminEntity.class),
                p -> p.isAlive() && player.getUUID().equals(p.getOwnerUUID()) && p.isResident() && !p.isWorker());
        for (PikminEntity p : residents) {
            p.leaveHome();
        }
        player.displayClientMessage(PikminText.msg("resident_bulk_released", residents.size()), true);
        level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 0.8F);
    }

    // 設定タブの「−1」「−10」: 係でない住人を count 匹まで、連れ歩きに戻す(ユーザーの指定)。
    // 読みこまれている住人のうち、運んでいない・戦っていない子を先に、番号の大きい順
    public static void releaseSome(ServerPlayer player, int count) {
        ServerLevel level = player.serverLevel();
        List<? extends PikminEntity> residents = new java.util.ArrayList<>(level.getEntities(EntityTypeTest.forClass(PikminEntity.class),
                p -> p.isAlive() && player.getUUID().equals(p.getOwnerUUID()) && p.isResident() && !p.isWorker()));
        residents.sort(java.util.Comparator.<PikminEntity>comparingInt(p -> p.getItemCarrier().isBusy() || p.getTarget() != null ? 1 : 0)
                .thenComparing(java.util.Comparator.<PikminEntity>comparingInt(p -> p.getId()).reversed()));
        int n = 0;
        for (PikminEntity p : residents) {
            if (n >= count) {
                break;
            }
            p.leaveHome();
            n++;
        }
        player.displayClientMessage(PikminText.msg("resident_released_some", n), true);
        if (n > 0) {
            level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 0.8F);
        }
    }

    // 設定タブの「拠点を消す」
    public static void removeBase(ServerPlayer player) {
        if (HomeBase.get(player.serverLevel()).removeBase(player.getUUID())) {
            AreaHeight.refreshOwner(player.serverLevel(), player.getUUID());
            player.displayClientMessage(PikminText.msg("home_removed"), true);
            syncAll(player);
        }
    }

    static void syncAll(Player player) {
        HomeBase.syncTo(player);
        FarmArea.syncTo(player);
        PastureArea.syncTo(player);
        LumberData.syncTo(player);
    }
}
