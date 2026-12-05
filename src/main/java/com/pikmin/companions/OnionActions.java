package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

// オニヨン(と、ヒカリヅカ)の出し入れに関する、サーバー側の処理
public class OnionActions {

    // 連れ歩けるピクミンの、最大の上限(全色の合計)。実際の上限は、プレイヤーごとに決まる(followLimit)
    public static final int MAX_FOLLOWING = FollowLimit.MAX;

    // そのプレイヤーの、いまの連れ歩きの上限(最初は20。ガーリップで増える)
    public static int followLimit(ServerPlayer player) {
        return FollowLimit.get(player.serverLevel()).getLimit(player.getUUID());
    }

    // ピクミンを入れられる範囲(オニヨンからのブロック数)
    public static final double STORE_RANGE = 10.0D;

    // 画面を操作できる、オニヨンまでの距離(2乗。8ブロック)
    private static final double REACH_SQR = 64.0D;

    // オニヨンの出口の高さ(土台からのブロック数)。球根の下側(浮いているときの底)に合わせている
    private static final double EXIT_HEIGHT = 2.0D;

    // 上の部分の当たり判定の、下の高さ(土台から。少し余裕を持たせている)。この下におさまるように出す
    private static final double EXIT_CEILING = 2.6D;

    // ヒカリヅカの出口: 横の穴(ブロックの中心からの距離と、底からの高さ)
    private static final double MOUND_EXIT_DISTANCE = 0.8D;
    private static final double MOUND_EXIT_HEIGHT = 0.1D;

    // 飛び出す勢い(横の最小・最大 / 上向き)
    private static final double LAUNCH_HORIZONTAL_MIN = 0.30D;
    private static final double LAUNCH_HORIZONTAL_MAX = 0.45D;
    private static final double LAUNCH_UP = 0.35D;

    // 自分の仲間のピクミンの数を、色ごとに数える(読み込まれている全ワールド)
    // 連れ歩き中と解散中を数え、まだオニヨンから出ていない分(順番待ち)も含める
    public static EnumMap<PikminColor, Integer> countFollowingByColor(ServerPlayer player) {
        EnumMap<PikminColor, Integer> map = new EnumMap<>(PikminColor.class);
        for (ServerLevel level : player.server.getAllLevels()) {
            for (PikminEntity pikmin : level.getEntities(
                    EntityTypeTest.forClass(PikminEntity.class),
                    p -> p.isAlive()
                            && player.getUUID().equals(p.getOwnerUUID()))) {
                map.merge(pikmin.getPikminColor(), 1, Integer::sum);
            }
        }
        // 地面に埋まっている芽も数える(ユーザーの指定。PikminSprouts)
        for (ServerLevel level : player.server.getAllLevels()) {
            for (PikminSproutEntity sprout : level.getEntities(
                    EntityTypeTest.forClass(PikminSproutEntity.class),
                    s -> s.isAlive() && player.getUUID().equals(s.getOwnerId()))) {
                map.merge(sprout.getColor(), 1, Integer::sum);
            }
        }
        for (PikminColor color : PikminColor.values()) {
            int pending = OnionSpawnQueue.pendingCount(player.getUUID(), color);
            if (pending > 0) {
                map.merge(color, pending, Integer::sum);
            }
        }
        return map;
    }

    // 自分の仲間のピクミンの合計数
    public static int countFollowing(ServerPlayer player) {
        int total = 0;
        for (int n : countFollowingByColor(player).values()) {
            total += n;
        }
        return total;
    }

    // ★追加: その場所で出し入れできる色。ヒカリヅカならヒカリだけ、オニヨンならオニヨンの色
    //        (どちらでもなければ null)
    @Nullable
    private static EnumSet<PikminColor> colorsAt(ServerLevel level, BlockPos pos) {
        if (level.getBlockState(pos).is(PikminOnions.LUMIKNOLL.get())) {
            return EnumSet.of(PikminColor.GLOW);
        }
        if (level.getBlockEntity(pos) instanceof OnionBlockEntity onion) {
            return onionColors(onion);
        }
        return null;
    }

    // ★追加: オニヨンの色のうち、オニヨンで出し入れする色だけ(ヒカリは除く)
    private static EnumSet<PikminColor> onionColors(OnionBlockEntity onion) {
        EnumSet<PikminColor> colors = onion.getColors();
        colors.removeIf(c -> !c.usesOnion());
        return colors;
    }

    // 使える色のうち、仲間が1匹もいない色(中・連れ歩き・解散中がすべて0匹)は、
    // 中に1匹増やす。これで、各色につき必ず1匹は出せる
    private static void ensureMinimum(ServerPlayer player, Collection<PikminColor> colors, OnionStorage storage,
                                      EnumMap<PikminColor, Integer> followingByColor) {
        for (PikminColor color : colors) {
            if (followingByColor.getOrDefault(color, 0) == 0
                    && storage.getCount(player.getUUID(), color) == 0) {
                storage.addPikmin(player.getUUID(), color, 1);
            }
        }
    }

    // オニヨンに入れられるピクミン: 範囲内の、自分の連れ歩き中で、投げられていないもの
    public static List<PikminEntity> findStorable(ServerLevel level, ServerPlayer player, BlockPos pos) {
        Vec3 center = Vec3.atCenterOf(pos);
        return level.getEntitiesOfClass(
                PikminEntity.class,
                new AABB(pos).inflate(STORE_RANGE),
                p -> p.isAlive()
                        && p.isFollowing()
                        && !p.isThrown()
                        && player.getUUID().equals(p.getOwnerUUID())
                        && p.distanceToSqr(center) <= STORE_RANGE * STORE_RANGE
        );
    }

    // 画面に送る手紙を作る(オニヨン)
    public static OpenOnionScreenPacket createScreenPacket(ServerPlayer player, BlockPos pos, OnionBlockEntity onion) {
        return createScreenPacket(player, pos, onionColors(onion));
    }

    // ★追加: 画面に送る手紙を作る(色の一覧を指定する。ヒカリヅカは、ヒカリだけ)
    public static OpenOnionScreenPacket createScreenPacket(ServerPlayer player, BlockPos pos,
                                                           Collection<PikminColor> colors) {
        ServerLevel level = player.serverLevel();
        OnionStorage storage = OnionStorage.get(level);
        List<PikminEntity> storable = findStorable(level, player, pos);
        EnumMap<PikminColor, Integer> followingByColor = countFollowingByColor(player);
        ensureMinimum(player, colors, storage, followingByColor);

        int total = 0;
        for (int n : followingByColor.values()) {
            total += n;
        }

        List<OpenOnionScreenPacket.ColorInfo> infos = new ArrayList<>();

        // 画面の並びは、オニヨンの色の並び順(下の色から)にそろえる
        List<PikminColor> sortedColors = new ArrayList<>(colors);
        sortedColors.sort(Comparator.comparingInt(PikminColor::getOnionOrder));
        for (PikminColor color : sortedColors) {
            int nearby = 0;
            for (PikminEntity pikmin : storable) {
                if (pikmin.getPikminColor() == color) {
                    nearby++;
                }
            }
            infos.add(new OpenOnionScreenPacket.ColorInfo(
                    color,
                    storage.getCount(player.getUUID(), color),
                    nearby,
                    followingByColor.getOrDefault(color, 0)));
        }
        return new OpenOnionScreenPacket(pos, total, followLimit(player), infos);
    }

    // 「決定」が押されたとき: 色ごとの「連れていく数」に合わせて、出し入れする
    public static void confirm(ServerPlayer player, BlockPos pos, Map<PikminColor, Integer> targets) {
        ServerLevel level = player.serverLevel();

        // 近くにあって、本物のオニヨン(またはヒカリヅカ)か確認する
        if (!level.isLoaded(pos) || player.distanceToSqr(Vec3.atCenterOf(pos)) > REACH_SQR) {
            return;
        }
        EnumSet<PikminColor> colors = colorsAt(level, pos);   // ★変更
        if (colors == null) {
            return;
        }

        OnionStorage storage = OnionStorage.get(level);
        List<PikminEntity> storable = findStorable(level, player, pos);
        EnumMap<PikminColor, Integer> followingByColor = countFollowingByColor(player);
        ensureMinimum(player, colors, storage, followingByColor);
        boolean changed = false;

        // ① 先に「入れる」: 連れている数が、目標より多い色
        for (PikminColor color : colors) {
            Integer want = targets.get(color);
            if (want == null) {
                continue;
            }
            int following = followingByColor.getOrDefault(color, 0);
            int toStore = following - Mth.clamp(want, 0, MAX_FOLLOWING);
            if (toStore <= 0) {
                continue;
            }

            // 近くにいる、その色のピクミンだけが入れる
            List<PikminEntity> candidates = new ArrayList<>();
            for (PikminEntity pikmin : storable) {
                if (pikmin.getPikminColor() == color) {
                    candidates.add(pikmin);
                }
            }
            toStore = Math.min(toStore, candidates.size());

            // 実際に入った数だけ、ピクミンを消す(中が上限なら、入らない)
            int added = storage.addPikmin(player.getUUID(), color, toStore);
            for (int i = 0; i < added; i++) {
                // 花・つぼみは、育ち具合を覚えてから、入れる
                storage.remember(player.getUUID(), color, candidates.get(i));   // 名前・ベテランも覚える
                candidates.get(i).discard();
            }
            followingByColor.merge(color, -added, Integer::sum);
            if (added > 0) {
                changed = true;
            }
        }

        // ② 次に「出す」: 連れている数が、目標より少ない色
        int total = 0;
        for (int n : followingByColor.values()) {
            total += n;
        }
        for (PikminColor color : colors) {
            Integer want = targets.get(color);
            if (want == null) {
                continue;
            }
            int following = followingByColor.getOrDefault(color, 0);
            int toTake = Mth.clamp(want, 0, MAX_FOLLOWING) - following;
            toTake = Math.min(toTake, followLimit(player) - total);   // 合計が、そのプレイヤーの上限まで
            if (toTake <= 0) {
                continue;
            }

            // ★追加: 日光があたる場所では、ヒカリピクミンは出られない
            if (color == PikminColor.GLOW && GlowPikminEntity.isSunlit(level, pos.above())) {
                player.displayClientMessage(PikminText.msg("glow_sunlit"), true);
                continue;
            }

            // 中の数をすぐに減らして、出す分は順番待ちの列に入れる
            int removed = storage.removePikmin(player.getUUID(), color, toTake);
            OnionSpawnQueue.enqueue(player, level, pos, color, removed);
            total += removed;
            if (removed > 0) {
                changed = true;
            }
        }

        if (changed) {
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.6F, 1.2F);
        }
    }

    // 出口からピクミンを1匹飛び出させて、連れ歩き状態にする(順番待ちの列から呼ばれる)
    static void spawnPikmin(ServerLevel level, ServerPlayer player, BlockPos onionPos, PikminColor color) {
        PikminEntity pikmin = color.getEntityType().create(level);
        if (pikmin == null) {
            return;
        }

        // ★追加: ヒカリヅカは、小山の上の穴から出す
        boolean mound = level.getBlockState(onionPos).is(PikminOnions.LUMIKNOLL.get());

        // 飛び出す向きと勢い(ヒカリヅカは、東西南北の4つの穴の、どれかから)
        double angle = mound
                ? level.random.nextInt(4) * (Math.PI / 2.0D)
                : level.random.nextDouble() * Math.PI * 2.0D;
        double speed = LAUNCH_HORIZONTAL_MIN
                + level.random.nextDouble() * (LAUNCH_HORIZONTAL_MAX - LAUNCH_HORIZONTAL_MIN);

        // 出口の位置(ヒカリヅカは、選んだ穴の、すぐ外)
        double x = onionPos.getX() + 0.5D + (mound ? Math.cos(angle) * MOUND_EXIT_DISTANCE : 0.0D);
        // 背が高いピクミンは、頭が上の部分の当たり判定にぶつからない高さまで、出口を下げる
        double y = mound
                ? onionPos.getY() + MOUND_EXIT_HEIGHT
                : Math.min(onionPos.getY() + EXIT_HEIGHT,
                onionPos.getY() + EXIT_CEILING - pikmin.getBbHeight());
        double z = onionPos.getZ() + 0.5D + (mound ? Math.sin(angle) * MOUND_EXIT_DISTANCE : 0.0D);
        float yaw = level.random.nextFloat() * 360.0F;

        // 背が高い・幅のあるピクミンは、出口で体がぶつかることがある。
        // そのときは、飛び出す向きに少し外へ、少し上下へずらして、ぶつからない場所を探す
        boolean placed = false;
        for (double push : new double[] {0.0D, 0.25D, 0.5D}) {
            for (double up : new double[] {0.0D, -0.1D, -0.2D}) {
                pikmin.moveTo(x + Math.cos(angle) * push, y + up, z + Math.sin(angle) * push, yaw, 0.0F);
                if (level.noCollision(pikmin)) {
                    placed = true;
                    break;
                }
            }
            if (placed) {
                break;
            }
        }

        if (placed) {
            // 外向きにポンと飛び出す
            pikmin.setDeltaMovement(Math.cos(angle) * speed, LAUNCH_UP, Math.sin(angle) * speed);
            pikmin.hurtMarked = true;
            level.sendParticles(ParticleTypes.POOF, x, y + 0.3D, z, 4, 0.15D, 0.1D, 0.15D, 0.02D);
        } else {
            // どうしても、ふさがっているときは、周りの地面に出す
            placeAround(level, onionPos, pikmin);
        }

        pikmin.setOwner(player);
        pikmin.setFollowing(true);

        // 花・つぼみで入っていた分は、その育ち具合で出す(花 → つぼみ → 葉 の順)
        int stage = OnionStorage.get(level).takeStage(player.getUUID(), color);
        if (stage > PikminEntity.STAGE_LEAF && pikmin.supportsGrowth()) {
            pikmin.setGrowthStage(stage);
        }
        // 名前・ベテランを覚えていた子は、そのまま出す。名前は住人にしたときだけつける(ユーザーの指定)ので、ここではつけない
        net.minecraft.nbt.CompoundTag profile = OnionStorage.get(level).takeProfile(player.getUUID(), color);
        if (profile != null) {
            pikmin.loadProfile(profile);
        }

        level.addFreshEntity(pikmin);
    }

    // オニヨンの周り(1.5〜3ブロック)の、立てる場所にピクミンを置く
    private static void placeAround(ServerLevel level, BlockPos onionPos, PikminEntity pikmin) {
        for (int attempt = 0; attempt < 12; attempt++) {
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double dist = 1.5D + level.random.nextDouble() * 1.5D;
            double x = onionPos.getX() + 0.5D + Math.cos(angle) * dist;
            double z = onionPos.getZ() + 0.5D + Math.sin(angle) * dist;

            // 上下2ブロックの範囲で、足元が固い地面の場所を探す
            for (int dy = 2; dy >= -2; dy--) {
                BlockPos feet = BlockPos.containing(x, onionPos.getY() + dy, z);
                BlockPos below = feet.below();
                if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                    continue;
                }
                pikmin.moveTo(x, feet.getY(), z, level.random.nextFloat() * 360.0F, 0.0F);
                if (level.noCollision(pikmin)) {
                    return;
                }
            }
        }
        // 見つからなければ、オニヨンの真上に出す
        pikmin.moveTo(onionPos.getX() + 0.5D, onionPos.getY() + 1.0D, onionPos.getZ() + 0.5D,
                level.random.nextFloat() * 360.0F, 0.0F);
    }
}