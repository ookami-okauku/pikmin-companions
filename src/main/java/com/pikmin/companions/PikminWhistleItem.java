package com.pikmin.companions;

import java.util.List;

import org.joml.Vector3f;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class PikminWhistleItem extends Item {

    // 笛が届く範囲(ブロック)。持ち物にワイド笛があれば、ワイド笛の範囲になる(PowerWhistleItem)
    private static final double WHISTLE_RANGE = 10.0D;

    // リングを作る粒の数(範囲が10ブロックのとき。多いほど滑らか。範囲が広いと、そのぶん増やす)
    private static final int RING_POINTS = 240;

    // 粒の大きさ
    private static final float PARTICLE_SIZE = 2.0F;

    // ★リングを見せる人: 笛を吹いた人から「範囲 + これ」ブロック以内にいる人
    private static final double VIEW_MARGIN = 32.0D;

    public PikminWhistleItem(Item.Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (!level.isClientSide) {
            // ★変更: しゃがみ+右クリックなら、解散。普通の右クリックなら、呼び戻し
            boolean dismiss = player.isShiftKeyDown();

            // 解散のときと、呼び戻しのときで、音を変える
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    dismiss ? PikminSounds.PIKMIN_DISMISS.get() : PikminSounds.PIKMIN_WHISTLE.get(),
                    SoundSource.PLAYERS, 1.0F, 1.0F);

            // 笛が届く範囲(持ち物にワイド笛があれば、その範囲)
            double range = PowerWhistleItem.whistleRange(player, WHISTLE_RANGE);

            // 範囲を示す虹色のリングを出す
            if (level instanceof ServerLevel serverLevel) {
                spawnRangeRing(serverLevel, player, range);
            }

            // 円の範囲で、自分の仲間のピクミンを集める
            List<PikminEntity> pikmins = level.getEntitiesOfClass(
                    PikminEntity.class,
                    player.getBoundingBox().inflate(range),
                    pikmin -> player.getUUID().equals(pikmin.getOwnerUUID())
                            && pikmin.distanceToSqr(player) <= range * range
            );

            // オッチンも、呼ぶ・解散する(先に処理して、数をメッセージに使う)
            int oatchiCount = OatchiEntity.onWhistle(player, range, dismiss);

            if (dismiss) {
                dismissAll(player, pikmins, oatchiCount);
            } else {
                // 持ち物にヒッコヌキ笛があれば、範囲の中の芽(と埋まった岩ピクミン)も引っこ抜く(ユーザーの指定)
                int plucked = level instanceof ServerLevel serverLevel
                        ? PluckingWhistleItem.pluckAround(serverLevel, player, range) : 0;
                callAll(player, pikmins, oatchiCount, plucked);
            }
        }

        // 連打できないように1秒(20tick)のクールダウン
        player.getCooldowns().addCooldown(this, 20);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    // 呼び戻し
    // plucked: ヒッコヌキ笛で引っこ抜く芽の数(メッセージに足す)
    private void callAll(Player player, List<PikminEntity> pikmins, int oatchiCount, int plucked) {
        int count = 0;
        int dancing = 0;
        for (PikminEntity pikmin : pikmins) {
            if (pikmin.isDancing()) {
                dancing++;   // 興奮状態のピクミンは、呼んでも戻らない(数えない・声も出さない。ユーザーの指定)
                continue;
            }
            pikmin.cureByWhistle();   // 毒・ウィザー・火を治して、パニックをやめる
            if (pikmin.isHomeBound()) {
                continue;   // 係・住人は、笛では戻らない(治すだけ。数えない。ユーザーの指定)
            }
            pikmin.callByWhistle();
            count++;
        }

        Component pluckMessage = plucked > 0 ? PikminText.msg("plucking_whistle_count", plucked) : null;
        if (count == 0 && oatchiCount == 0) {
            if (pluckMessage != null) {
                player.displayClientMessage(pluckMessage, true);   // 芽を引っこ抜いただけ
                return;
            }
            if (dancing > 0) {
                return;   // 興奮状態のピクミンしかいない: メッセージを出さない(ユーザーの指定)
            }
        }
        Component message = buildMessage(count, oatchiCount, "whistle_called", "whistle_none");
        if (pluckMessage != null) {
            message = message.copy().append("　").append(pluckMessage);
        }
        player.displayClientMessage(message, true);
    }

    // 解散。連れ歩き中で、飛んでいる最中ではないピクミンだけを、解散状態にする
    private void dismissAll(Player player, List<PikminEntity> pikmins, int oatchiCount) {
        int count = 0;
        for (PikminEntity pikmin : pikmins) {
            if (!pikmin.isAlive() || !pikmin.isFollowing() || pikmin.isThrown()) {
                continue;
            }
            pikmin.setFollowing(false);
            pikmin.getNavigation().stop();
            count++;
        }

        player.displayClientMessage(
                buildMessage(count, oatchiCount, "whistle_dismissed", "whistle_dismiss_none"), true);
    }

    // 「ピクミン3匹・オッチンを呼んだ！」のような文を作る(言語ファイルの鍵を選ぶ)
    private Component buildMessage(int pikminCount, int oatchiCount, String key, String noneKey) {
        if (pikminCount == 0 && oatchiCount == 0) {
            return PikminText.msg(noneKey);
        }
        if (pikminCount > 0 && oatchiCount > 0) {
            return PikminText.msg(key + "_both", pikminCount);
        }
        if (pikminCount > 0) {
            return PikminText.msg(key, pikminCount);
        }
        return PikminText.msg(key + "_oatchi");
    }

    // プレイヤーの足元の高さに、虹色の粒で二重の円を描く
    // (範囲が広いほど、粒を増やす。範囲10ブロックのとき RING_POINTS 個。カイヒ笛も使う)
    public static void spawnRangeRing(ServerLevel level, Player player, double range) {
        double baseY = player.getY() + 0.15D;
        int points = (int) Math.round(RING_POINTS * range / WHISTLE_RANGE);

        for (int i = 0; i < points; i++) {
            float ratio = (float) i / points;          // 0.0 ～ 1.0
            double angle = ratio * Math.PI * 2.0D;

            double x = player.getX() + Math.cos(angle) * range;
            double z = player.getZ() + Math.sin(angle) * range;

            // 角度に応じて色相を変えると虹色になる
            int rgb = Mth.hsvToRgb(ratio, 1.0F, 1.0F);
            float r = ((rgb >> 16) & 255) / 255.0F;
            float g = ((rgb >> 8) & 255) / 255.0F;
            float b = (rgb & 255) / 255.0F;

            DustParticleOptions dust = new DustParticleOptions(new Vector3f(r, g, b), PARTICLE_SIZE);

            // 下の輪と、少し上の輪の2本。
            // ふつうの出し方だと、マイクラは「見る人から32ブロックより遠い粒」を送らない・描かないので、
            // 範囲が広いとき(ワイド笛)も見えるように、遠くまで届く出し方(force = true)で、近くの人それぞれに送る
            for (ServerPlayer viewer : level.players()) {
                if (viewer.distanceToSqr(player) > (range + VIEW_MARGIN) * (range + VIEW_MARGIN)) {
                    continue;
                }
                level.sendParticles(viewer, dust, true, x, baseY, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
                level.sendParticles(viewer, dust, true, x, baseY + 0.4D, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
    }
}