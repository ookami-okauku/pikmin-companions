package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

// ヒッコヌキ笛(英語名 Plucking Whistle、ユーザーの指定)。持ち物(オフハンド・アクセサリの枠も)に入れておくと、
// ピクミン笛で呼ぶ(ふつうの右クリック)ときに、笛の範囲の中の自分の芽(地面に埋まったピクミンの芽)と、
// 踏みつぶされて地面に埋まった自分の岩ピクミンも、まとめて一度に引っこ抜く(ユーザーの指定)。
// 解散(しゃがみ+右クリック)では引っこ抜かない。この笛そのものは、右クリックしても何もしない。
// ビーグル号の取引でシザイ120個(BeagleMerchant)
public class PluckingWhistleItem extends Item {

    // ---- まとめて抜くときの音(1匹ずつ鳴らすと大きすぎるので、まとめて少しだけ鳴らす。ユーザーの指定) ----
    // ★鳴らす引き抜く音の数の上限(近い芽から、この数まで)
    private static final int MAX_PLUCK_SOUNDS = 3;
    // ★1つの音の大きさ。抜く数が多いほど、少しずつ大きくする(最小 〜 最大)
    private static final float PLUCK_SOUND_VOLUME_MIN = 0.45F;
    private static final float PLUCK_SOUND_VOLUME_MAX = 0.8F;
    // ★この数を抜くと、音の大きさが最大になる
    private static final int PLUCK_COUNT_FOR_MAX_VOLUME = 20;

    public PluckingWhistleItem(Item.Properties properties) {
        super(properties);
    }

    // 持ち物・オフハンド・アクセサリの枠のどこかに、ヒッコヌキ笛があるか
    public static boolean has(Player player) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.getItem() instanceof PluckingWhistleItem) {
                return true;
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.getItem() instanceof PluckingWhistleItem) {
                return true;
            }
        }
        SimpleContainer box = AccessorySlots.get(player);
        for (int i = 0; i < box.getContainerSize(); i++) {
            if (box.getItem(i).getItem() instanceof PluckingWhistleItem) {
                return true;
            }
        }
        return false;
    }

    // ピクミン笛で呼んだときに呼ぶ(サーバー)。ヒッコヌキ笛を持っていれば、範囲の中の芽をまとめて引っこ抜いて、
    // 抜いた数を返す(持っていない・芽がないときは 0)
    public static int pluckAround(ServerLevel level, Player player, double range) {
        if (!has(player)) {
            return 0;
        }
        List<Entity> targets = targets(level, player, range);
        int count = 0;
        List<Entity> plucked = new ArrayList<>();
        for (Entity e : targets) {
            boolean ok = false;
            if (e instanceof PikminSproutEntity sprout) {
                ok = sprout.pluck(player, false);   // 音は、下でまとめて鳴らす
            } else if (e instanceof PikminEntity pikmin) {
                pikmin.popOutOfGround(player, false);
                ok = true;
            }
            if (ok) {
                count++;
                plucked.add(e);
            }
        }
        if (count > 0) {
            playPluckSounds(level, plucked, count);
        }
        return count;
    }

    // 近い芽から MAX_PLUCK_SOUNDS 個の場所で、少しずつ高さのちがう引き抜く音を鳴らす
    private static void playPluckSounds(ServerLevel level, List<Entity> plucked, int count) {
        float t = Mth.clamp((count - 1) / (float) Math.max(1, PLUCK_COUNT_FOR_MAX_VOLUME - 1), 0.0F, 1.0F);
        float volume = Mth.lerp(t, PLUCK_SOUND_VOLUME_MIN, PLUCK_SOUND_VOLUME_MAX);
        int sounds = Math.min(MAX_PLUCK_SOUNDS, plucked.size());
        for (int i = 0; i < sounds; i++) {
            Entity e = plucked.get(i);
            level.playSound(null, e.getX(), e.getY(), e.getZ(), PikminSprouts.PLUCK.get(),
                    SoundSource.NEUTRAL, volume, 0.85F + i * 0.12F + level.random.nextFloat() * 0.06F);
        }
    }

    // 引っこ抜くもの: 範囲の中の、自分の埋まっている芽と、埋まっている自分のピクミン(岩ピクミン)。近い順
    private static List<Entity> targets(ServerLevel level, Player player, double range) {
        double rangeSqr = range * range;
        UUID me = player.getUUID();
        List<Entity> list = new ArrayList<>();
        list.addAll(level.getEntitiesOfClass(PikminSproutEntity.class, player.getBoundingBox().inflate(range),
                s -> s.isAlive() && s.isPlanted() && me.equals(s.getOwnerId()) && s.distanceToSqr(player) <= rangeSqr));
        list.addAll(level.getEntitiesOfClass(PikminEntity.class, player.getBoundingBox().inflate(range),
                p -> p.isAlive() && p.isBuried() && me.equals(p.getOwnerUUID()) && p.distanceToSqr(player) <= rangeSqr));
        list.sort(Comparator.comparingDouble(e -> e.distanceToSqr(player)));
        return list;
    }
}
