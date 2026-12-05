package com.pikmin.companions;

import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

// 同じ相手を大勢のピクミンで殴ると、1匹ぶんのダメージが小さくなる(ユーザーの指定: 100匹で囲むとボスが瞬殺だった)。
// 相手ごとに「最近 WINDOW_TICKS の間に殴ったピクミン」を数え、FREE_COUNT 匹まではそのまま、
// それより多いと 1匹ぶん × (FREE_COUNT ÷ 匹数) ^ EXPONENT にする。
// (EXPONENT 0.5 のとき: 20匹 0.71倍・50匹 0.45倍・100匹 0.32倍。合計は 10匹ぶん × √(匹数 ÷ 10))
// 使う所: ピクミンの殴る攻撃・くっついて殴る(PikminEntity.doHurtTarget)、岩ピクミンの頭突き(RockPikminEntity.headbuttHit)。
// 投げて当てたダメージ・ウジンコなどの一撃には、かけない。サーバー側だけで使う。
public final class PikminCrowdDamage {

    // ★この数までは、ダメージが減らない
    public static final int FREE_COUNT = 10;

    // ★減り方の強さ(大きいほど、大勢のときに減る。0 で減らない、1 で何匹いても合計が FREE_COUNT 匹ぶん)
    public static final double EXPONENT = 0.5D;

    // ★「いっしょに殴っている」と数える時間(tick)。殴る間隔(1秒 = 20)より少し長く
    public static final int WINDOW_TICKS = 30;

    // 相手 → (ピクミンのエンティティ番号 → 最後に殴った時刻)。相手が消えたら自動で忘れる
    private static final Map<Entity, Map<Integer, Long>> RECENT = new WeakHashMap<>();

    private PikminCrowdDamage() {
    }

    // ピクミンが相手を殴る直前に呼ぶ。殴ったことを覚えて、ダメージにかける倍率(0〜1)を返す
    public static double recordAndGetFactor(PikminEntity attacker, Entity target) {
        long now = target.level().getGameTime();
        Map<Integer, Long> hits = RECENT.computeIfAbsent(target, t -> new HashMap<>());
        hits.put(attacker.getId(), now);

        Iterator<Map.Entry<Integer, Long>> it = hits.entrySet().iterator();
        while (it.hasNext()) {
            long when = it.next().getValue();
            if (now - when > WINDOW_TICKS || when > now) {   // 古い記録(と、時刻が巻き戻ったとき)は消す
                it.remove();
            }
        }
        return factorFor(hits.size());
    }

    // 殴っている数から、1匹ぶんの倍率を出す
    public static double factorFor(int attackers) {
        if (attackers <= FREE_COUNT) {
            return 1.0D;
        }
        return Math.pow((double) FREE_COUNT / attackers, EXPONENT);
    }
}
