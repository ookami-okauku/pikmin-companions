package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.network.PacketDistributor;

// プレイヤーごとの「対象」(ピクミンの色、または、オッチン)を管理する
public class PikminThrowSelection {

    // 投げられるピクミン・動かせるオッチンを探す範囲(ブロック)
    public static final double RANGE = 10.0D;

    // 対象: ピクミンの色。color が null のときは、オッチン
    private record Target(@Nullable PikminColor color) {
        boolean isOatchi() {
            return this.color == null;
        }

        String id() {
            return this.color == null ? ThrowHudPacket.OATCHI_ID : this.color.getId();
        }

        // 切り替える順番(オッチンは、いちばん最初)
        int order() {
            return this.color == null ? Integer.MIN_VALUE : this.color.getOnionOrder();
        }

        Component name() {
            return this.color == null ? PikminText.oatchiName() : PikminText.pikminName(this.color);
        }
    }

    // 選んでいるピクミンの色(ワールドを閉じると、最初の状態に戻る)
    private static final Map<UUID, PikminColor> SELECTED = new HashMap<>();

    // オッチンを選んでいるプレイヤー
    private static final Set<UUID> OATCHI_SEL = new HashSet<>();

    // オッチンに乗っているあいだの記録(降りたあとに、元の対象に戻すため)
    private static final Set<UUID> WAS_RIDING = new HashSet<>();
    private static final Set<UUID> RIDE_WAS_OATCHI = new HashSet<>();

    // 最後に画面へ送った内容(変わったときだけ送るために覚えておく)
    private static final Map<UUID, String> LAST_HUD = new HashMap<>();

    // 投げられるピクミン: 自分の仲間で、連れ歩き中で、飛んでいる最中ではなく、範囲内にいるもの
    public static List<PikminEntity> findThrowable(Player player) {
        return player.level().getEntitiesOfClass(
                PikminEntity.class,
                player.getBoundingBox().inflate(RANGE),
                pikmin -> pikmin.isAlive()
                        && pikmin.isFollowing()
                        && !pikmin.isThrown()
                        && player.getUUID().equals(pikmin.getOwnerUUID())
                        && pikmin.distanceToSqr(player) <= RANGE * RANGE
        );
    }

    // 選んだ色のうち、いちばん近い1匹(いなければ null)
    @Nullable
    public static PikminEntity findNearest(Player player, PikminColor color) {
        PikminEntity nearest = null;
        double nearestDist = Double.MAX_VALUE;
        for (PikminEntity pikmin : findThrowable(player)) {
            if (pikmin.getPikminColor() != color) {
                continue;
            }
            double dist = pikmin.distanceToSqr(player);
            if (dist < nearestDist) {
                nearestDist = dist;
                nearest = pikmin;
            }
        }
        return nearest;
    }

    // いま選んでいるピクミンの色(なければ、または、オッチンを選んでいるときは null)
    // オッチンに乗っているときは、ハンドで使う色を返す
    @Nullable
    public static PikminColor getSelected(Player player) {
        if (isOatchiSelectedForHand(player)) {
            return null;
        }
        return SELECTED.get(player.getUUID());
    }

    // 笛の対象がオッチンか(乗っているときは、いつもオッチン)
    public static boolean isOatchiSelected(Player player) {
        return OatchiEntity.getRidden(player) != null || OATCHI_SEL.contains(player.getUUID());
    }

    // ハンドの対象がオッチンか(乗っているときは、ピクミンだけなので、いつも false)
    public static boolean isOatchiSelectedForHand(Player player) {
        return OatchiEntity.getRidden(player) == null && OATCHI_SEL.contains(player.getUUID());
    }

    // 色ごとの、投げられる数を数える
    private static EnumMap<PikminColor, Integer> count(List<PikminEntity> list) {
        EnumMap<PikminColor, Integer> counts = new EnumMap<>(PikminColor.class);
        for (PikminEntity pikmin : list) {
            counts.merge(pikmin.getPikminColor(), 1, Integer::sum);
        }
        return counts;
    }

    // 選べる対象を、並び順(オニヨンの色の順 → オッチン)で返す
    private static List<Target> targets(Player player, Map<PikminColor, Integer> counts) {
        List<PikminColor> colors = new ArrayList<>(counts.keySet());
        colors.sort(Comparator.comparingInt(PikminColor::getOnionOrder));
        List<Target> list = new ArrayList<>();
        if (!OatchiEntity.findOrderable(player).isEmpty()) {
            list.add(new Target(null));   // オッチンは、いちばん最初(連れ歩き中のオッチンだけ)
        }
        for (PikminColor color : colors) {
            list.add(new Target(color));
        }
        return list;
    }

    // current の「次」の対象(current が null なら先頭)。最後まで行ったら先頭に戻る
    private static Target nextAfter(List<Target> targets, @Nullable Target current) {
        if (current != null) {
            for (Target t : targets) {
                if (t.order() > current.order()) {
                    return t;
                }
            }
        }
        return targets.get(0);
    }

    // 何も選んでいないときの最初の選択: ピクミンの色があれば、その先頭(オッチンは、手で切り替えたときに出る)
    private static Target firstPreferColor(List<Target> targets) {
        for (Target t : targets) {
            if (!t.isOatchi()) {
                return t;
            }
        }
        return targets.get(0);
    }

    @Nullable
    private static Target currentTarget(UUID id) {
        if (OATCHI_SEL.contains(id)) {
            return new Target(null);
        }
        PikminColor color = SELECTED.get(id);
        return color == null ? null : new Target(color);
    }

    private static void apply(UUID id, Target target) {
        if (target.isOatchi()) {
            OATCHI_SEL.add(id);
            SELECTED.remove(id);
        } else {
            OATCHI_SEL.remove(id);
            SELECTED.put(id, target.color());
        }
    }

    private static int countOf(Target target, Map<PikminColor, Integer> counts) {
        return target.isOatchi() ? 1 : counts.getOrDefault(target.color(), 0);
    }

    // 「赤ピクミン (3匹)」「オッチン」のような説明
    private static Component describe(Target target, Map<PikminColor, Integer> counts) {
        if (target.isOatchi()) {
            return target.name();
        }
        return PikminText.msg("target_count", target.name(), counts.getOrDefault(target.color(), 0));
    }

    // 選んでいる対象が、まだ使えるか確認する。いなくなっていたら、次の対象に自動で切り替える
    // (一定間隔と、投げた直後に呼ばれる)
    public static void update(ServerPlayer player) {
        UUID id = player.getUUID();

        // オッチンに乗っているあいだ: ハンドは、ピクミンの色だけ(笛は、オッチン)
        // (オッチンを選んでいた記録は、そのまま残すので、降りたら、元に戻る)
        if (OatchiEntity.getRidden(player) != null) {
            EnumMap<PikminColor, Integer> ridingCounts = count(findThrowable(player));
            PikminColor selectedColor = SELECTED.get(id);
            if (selectedColor == null || ridingCounts.getOrDefault(selectedColor, 0) <= 0) {
                List<PikminColor> colors = new ArrayList<>(ridingCounts.keySet());
                colors.sort(Comparator.comparingInt(PikminColor::getOnionOrder));
                if (colors.isEmpty()) {
                    SELECTED.remove(id);
                    selectedColor = null;
                } else {
                    PikminColor pick = colors.get(0);
                    if (selectedColor != null) {
                        for (PikminColor c : colors) {
                            if (c.getOnionOrder() > selectedColor.getOnionOrder()) {
                                pick = c;
                                break;
                            }
                        }
                    }
                    selectedColor = pick;
                    SELECTED.put(id, pick);
                }
            }
            // 次の候補(ピクミンの色が2色以上いるとき)
            PikminColor nextColor = null;
            List<PikminColor> allColors = new ArrayList<>(ridingCounts.keySet());
            allColors.sort(Comparator.comparingInt(PikminColor::getOnionOrder));
            if (selectedColor != null && allColors.size() >= 2) {
                nextColor = allColors.get(0);
                for (PikminColor c : allColors) {
                    if (c.getOnionOrder() > selectedColor.getOnionOrder()) {
                        nextColor = c;
                        break;
                    }
                }
            }
            sendHud(player,
                    selectedColor == null ? null : new Target(selectedColor),
                    selectedColor == null ? 0 : ridingCounts.getOrDefault(selectedColor, 0),
                    nextColor == null ? null : new Target(nextColor),
                    nextColor == null ? 0 : ridingCounts.getOrDefault(nextColor, 0));
            return;
        }

        EnumMap<PikminColor, Integer> counts = count(findThrowable(player));
        List<Target> targets = targets(player, counts);
        Target current = currentTarget(id);

        // いなくなっている(または、まだ何も選んでいない)ときだけ、選び直す
        if (current == null || !targets.contains(current)) {
            if (targets.isEmpty()) {
                SELECTED.remove(id);
                OATCHI_SEL.remove(id);
                current = null;
            } else {
                Target next = nextAfter(targets, current);   // 何も選んでいないときは、先頭(オッチンがいれば、オッチン)
                apply(id, next);
                if (current != null) {
                    player.displayClientMessage(PikminText.msg("target_switched",
                            current.name(), describe(next, counts)), true);
                } else {
                    player.displayClientMessage(PikminText.msg("target_now",
                            describe(next, counts)), true);
                }
                current = next;
            }
        }

        sendHudFor(player, counts, targets, current);
    }

    // しゃがみ+右クリック: 次の対象に手動で切り替える
    public static void cycle(ServerPlayer player) {
        UUID id = player.getUUID();

        // 乗っているとき: ピクミンの色だけを、次の色に切り替える(笛の対象は、オッチンのまま)
        if (OatchiEntity.getRidden(player) != null) {
            EnumMap<PikminColor, Integer> ridingCounts = count(findThrowable(player));
            List<PikminColor> colors = new ArrayList<>(ridingCounts.keySet());
            colors.sort(Comparator.comparingInt(PikminColor::getOnionOrder));
            if (colors.isEmpty()) {
                player.displayClientMessage(PikminText.msg("throw_none"), true);
                return;
            }
            PikminColor current = SELECTED.get(id);
            PikminColor pick = colors.get(0);
            if (current != null) {
                for (PikminColor c : colors) {
                    if (c.getOnionOrder() > current.getOnionOrder()) {
                        pick = c;
                        break;
                    }
                }
            }
            SELECTED.put(id, pick);
            player.displayClientMessage(PikminText.msg("throw_color",
                    PikminText.pikminName(pick), ridingCounts.getOrDefault(pick, 0)), true);
            update(player);   // 画面の表示を、更新する
            return;
        }

        EnumMap<PikminColor, Integer> counts = count(findThrowable(player));
        List<Target> targets = targets(player, counts);
        if (targets.isEmpty()) {
            SELECTED.remove(id);
            OATCHI_SEL.remove(id);
            player.displayClientMessage(PikminText.msg("target_none"), true);
            sendHudFor(player, counts, targets, null);
            return;
        }

        Target next = nextAfter(targets, currentTarget(id));
        apply(id, next);
        player.displayClientMessage(PikminText.msg("target_now", describe(next, counts)), true);
        sendHudFor(player, counts, targets, next);
    }

    // 画面に「いまの対象・次の候補」を知らせる準備
    private static void sendHudFor(ServerPlayer player, Map<PikminColor, Integer> counts,
                                   List<Target> targets, @Nullable Target selected) {
        // 次の候補は、選べる対象が2つ以上あるときだけ
        Target next = null;
        if (selected != null && targets.size() >= 2) {
            next = nextAfter(targets, selected);
        }
        sendHud(player,
                selected, selected == null ? 0 : countOf(selected, counts),
                next, next == null ? 0 : countOf(next, counts));
    }

    // 画面へ送る(前回送った内容と同じなら送らない)
    private static void sendHud(ServerPlayer player, @Nullable Target selected, int selectedCount,
                                @Nullable Target next, int nextCount) {
        String selectedId = selected == null ? "" : selected.id();
        String nextId = next == null ? "" : next.id();

        String key = selectedId + "|" + selectedCount + "|" + nextId + "|" + nextCount;
        if (key.equals(LAST_HUD.get(player.getUUID()))) {
            return;
        }
        LAST_HUD.put(player.getUUID(), key);

        PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new ThrowHudPacket(selectedId, selectedCount, nextId, nextCount));
    }

    // ログアウトしたときに、覚えている内容を消す
    public static void clear(UUID uuid) {
        SELECTED.remove(uuid);
        OATCHI_SEL.remove(uuid);
        WAS_RIDING.remove(uuid);
        RIDE_WAS_OATCHI.remove(uuid);
        LAST_HUD.remove(uuid);
    }
}