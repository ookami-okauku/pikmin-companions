package com.pikmin.companions;

import java.util.UUID;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

// 解散したまま放っておく・持ち主が遠くに行ったとき、オッチンはビーグル号へ、ピクミンはオニヨンへ戻る
public class BeagleReturn {
    public static final String WAIT_KEY = "BeagleWait";
    public static final String OFFLINE_KEY = "BeagleOwnerOffline";   // 持ち主がワールドにいない時間(tick)
    public static final int CHECK_INTERVAL = 20;                     // 何tickごとに調べるか

    private static final int OATCHI_IDLE_RETURN_TICKS = 6000;        // オッチン: 解散して放っておく時間(6000tick = 5分)
    private static final int PIKMIN_IDLE_RETURN_TICKS = 6000;        // ピクミン: 同じく(5分)
    private static final double FAR_RETURN_DISTANCE = 96.0D;         // 持ち主が、これより遠いと戻る(ブロック)

    // ---- オッチン ----
    public static void tickOatchi(OatchiEntity oatchi) {
        if (!(oatchi.level() instanceof ServerLevel level)) {
            return;
        }
        UUID owner = oatchi.getBeagleOwnerId();
        if (owner == null || !oatchi.getPersistentData().getBoolean(BeagleOatchi.FROM_BEAGLE)) {
            return;   // ビーグル号で出したオッチンだけが、対象
        }

        // 新しいオッチンを出したあとで、読み込まれた古いオッチン: 消える(バッグの中身は、落ちる)
        if (!oatchi.getUUID().equals(BeagleData.get(level).getOatchi(owner))) {
            level.sendParticles(ParticleTypes.POOF, oatchi.getX(), oatchi.getY() + 0.5D, oatchi.getZ(),
                    10, 0.3D, 0.3D, 0.3D, 0.02D);
            oatchi.hurt(oatchi.damageSources().genericKill(), Float.MAX_VALUE);
            return;
        }

        // 持ち主がワールドから出ている(抜けたときに読みこまれていなかった): しばらく待って、ビーグル号に戻る
        // (ワールドを開いた直後、ホストが入る前に戻してしまわないように、ピクミンと同じ時間待つ)
        if (level.getServer().getPlayerList().getPlayer(owner) == null) {
            int offline = oatchi.getPersistentData().getInt(OFFLINE_KEY) + CHECK_INTERVAL;
            oatchi.getPersistentData().putInt(OFFLINE_KEY, offline);
            if (offline >= OwnerLeaveReturn.OFFLINE_RETURN_TICKS
                    && !oatchi.hasPassenger(e -> e instanceof net.minecraft.world.entity.player.Player)) {
                BeagleOatchi.store(oatchi, null, false);
            }
            return;
        }
        oatchi.getPersistentData().remove(OFFLINE_KEY);

        if (oatchi.isVehicle()) {
            oatchi.getPersistentData().putInt(WAIT_KEY, 0);
            return;
        }

        int wait = oatchi.isWaiting()
                ? oatchi.getPersistentData().getInt(WAIT_KEY) + CHECK_INTERVAL : 0;
        oatchi.getPersistentData().putInt(WAIT_KEY, wait);

        if (wait >= OATCHI_IDLE_RETURN_TICKS || isOwnerFar(level, owner, oatchi)) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
            BeagleOatchi.store(oatchi, player, false);
        }
    }

    // ---- ピクミン ----
    public static void tickPikmin(PikminEntity pikmin) {
        if (!(pikmin.level() instanceof ServerLevel level)) {
            return;
        }
        UUID owner = pikmin.getOwnerUUID();
        if (owner == null) {
            return;
        }
        // 飛んでいる最中・オッチンに乗っているとき・係(ずっと仕事をする)は、数えない
        if (pikmin.isPassenger() || pikmin.isThrown() || pikmin.isHomeBound()) {
            pikmin.getPersistentData().putInt(WAIT_KEY, 0);
            return;
        }

        // 整地・アイテム運びなどの仕事をしている間は「放っておかれている」に数えない
        // (前は整地を5分続けると、解散中で敵がいないので、オニヨンに戻って消えていた)
        boolean waiting = pikmin.isDismissed() && pikmin.getTarget() == null && !isWorking(level, pikmin);
        int wait = waiting ? pikmin.getPersistentData().getInt(WAIT_KEY) + CHECK_INTERVAL : 0;
        pikmin.getPersistentData().putInt(WAIT_KEY, wait);

        if (wait >= PIKMIN_IDLE_RETURN_TICKS || isOwnerFar(level, owner, pikmin)) {
            OnionStorage storage = OnionStorage.get(level);
            int added = storage.addPikmin(owner, pikmin.getPikminColor(), 1);
            if (added > 0) {
                storage.addProfile(owner, pikmin.getPikminColor(), pikmin);   // 名前・ベテランを覚える
                level.sendParticles(ParticleTypes.POOF, pikmin.getX(), pikmin.getY() + 0.3D, pikmin.getZ(),
                        3, 0.1D, 0.1D, 0.1D, 0.02D);
                pikmin.discard();
            } else {
                pikmin.getPersistentData().putInt(WAIT_KEY, 0);   // いっぱいのときは、残る
            }
        }
    }

    // 仕事中か: 整地のブロックに向かっている・たたいている、最近整地をした(次の範囲へ行く時間もふくむ)、
    // アイテムを拾いに行っている・運んでいる、回収役
    private static boolean isWorking(ServerLevel level, PikminEntity pikmin) {
        if (pikmin.getLevelingDigPos() != null || pikmin.getItemCarrier().isBusy()) {
            return true;
        }
        long now = level.getGameTime();
        long last = pikmin.getLevelingWorkTime();
        if (now >= last && now - last <= LevelingDigGoal.FOLLOW_NEXT_TICKS) {
            return true;
        }
        return pikmin.getCollectorRole() != PikminEntity.COLLECT_NONE;
    }

    // 持ち主が、遠い(別のディメンションも含む)。ログアウト中は、遠いとしない
    private static boolean isOwnerFar(ServerLevel level, UUID owner, Entity entity) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
        if (player == null) {
            return false;
        }
        if (player.level() != level) {
            return true;
        }
        return player.distanceToSqr(entity) > FAR_RETURN_DISTANCE * FAR_RETURN_DISTANCE;
    }
}