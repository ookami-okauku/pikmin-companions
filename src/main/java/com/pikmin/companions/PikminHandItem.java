package com.pikmin.companions;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import net.minecraft.util.Mth;

public class PikminHandItem extends Item {

    // 横方向に飛ぶ強さ(大きいほど遠くへ飛ぶ)。向く角度に関係なく一定
    private static final double THROW_HORIZONTAL = 1.0D;

    // 上向きの強さ(大きいほど高く上がる)。向く角度に関係なく一定
    private static final double THROW_VERTICAL = 0.45D;

    public PikminHandItem(Item.Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        // ★しゃがみ+右クリック: 投げる色を次の色に切り替える
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
                PikminThrowSelection.cycle(serverPlayer);
            }
            player.getCooldowns().addCooldown(this, 5);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {

            // ★追加: オッチンが対象のときは、投げられない(段階6で、移動・攻撃の指示を作る)
            if (PikminThrowSelection.isOatchiSelectedForHand(serverPlayer)) {
                // オッチンが対象: レティクルの先に、移動か攻撃を指示する
                player.displayClientMessage(OatchiEntity.giveOrder(serverPlayer), true);
                player.getCooldowns().addCooldown(this, 10);
                return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
            }

            // 選んでいる色の中で、いちばん近い1匹を選ぶ
            PikminColor color = PikminThrowSelection.getSelected(serverPlayer);
            PikminEntity target = (color == null)
                    ? null
                    : PikminThrowSelection.findNearest(serverPlayer, color);

            if (target == null) {
                player.displayClientMessage(PikminText.msg("throw_none"), true);
            } else {
                throwPikmin(player, target);
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        PikminSounds.THROW.get(target.getPikminColor()).get(),
                        SoundSource.PLAYERS, 1.0F, 1.0F);

                // 最後の1匹を投げたら、その場で次の色に切り替える
                PikminThrowSelection.update(serverPlayer);
            }
        }

        // 連続で投げられるよう、クールダウンはほぼなし(2tick = 0.1秒)
        player.getCooldowns().addCooldown(this, 2);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    // ピクミンをプレイヤーの目の前に出して、飛ばす
    private void throwPikmin(Player player, PikminEntity pikmin) {
        // 左右の向き(ヨー角)
        double yawRad = Math.toRadians(player.getYRot());
        double dirX = -Math.sin(yawRad);
        double dirZ = Math.cos(yawRad);

        Vec3 eye = player.getEyePosition();

        // 目の少し前から出す(全色、同じ。上下の向きは関係ない)
        double x = eye.x + dirX * 0.6D;
        double y = eye.y - pikmin.getBbHeight() * 0.5D;
        double z = eye.z + dirZ * 0.6D;

        pikmin.stopRiding();   // ★追加: オッチンのお尻に乗っていたら、降りる

        pikmin.getNavigation().stop();
        pikmin.moveTo(x, y, z, player.getYRot(), 0.0F);

        // 全色: 決まった強さ・角度で、山なりに飛ばす(色ごとの高さ倍率つき)
        pikmin.setDeltaMovement(
                dirX * THROW_HORIZONTAL,
                THROW_VERTICAL * pikmin.getThrowHeightMultiplier(),
                dirZ * THROW_HORIZONTAL
        );

        // ロックオンレンズを持っていれば、レティクルの近くの敵をねらう(いなければ、ふつうに投げる)。
        // 飛んでいる間に、横の向きを敵へ曲げる(PikminEntity.steerToLockOn)。
        // 紫は、頂点で止まってから急降下する(PurplePikminEntity.onThrown)
        LivingEntity lockOn = LockOnLensItem.hasLens(player) ? LockOnLensItem.findTarget(player) : null;
        pikmin.setLockOnTarget(lockOn);

        pikmin.fallDistance = 0.0F;
        pikmin.markThrown();        // 「投げられた」目印をつける

        // 青ピクミンを、水の中(目が水の中)から投げたときは、山なりではなく、レティクルの向き(上下も)へまっすぐ泳いで進む
        // (ユーザーの指定。前は地上と同じ山なりで、水から飛び出して陸に上がっていた)
        if (pikmin instanceof BluePikminEntity blue && player.isEyeInFluid(net.minecraft.tags.FluidTags.WATER)) {
            blue.startWaterThrow(player.getLookAngle());
        }
        pikmin.hurtMarked = true;   // 飛ぶ勢いを、画面側にも伝える合図
    }
}