package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import com.pikmin.companions.client.ClientThrowHud;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;

// トツゲキ笛: いま選んでいる色の、連れ歩き中のピクミンが、照準の向きに突進する
// ヒカリを選んでいるときは、3秒長押しして離すと、フラッシュバーストになる
public class PikminChargeItem extends Item {

    // フラッシュバーストに必要な、長押しの時間(tick。60tick = 3秒)
    private static final int FLASH_CHARGE_TICKS = 60;

    public PikminChargeItem(Item.Properties properties) {
        super(properties);
    }

    // いま選んでいる色(画面側では、HUDが覚えている色を使う)
    @Nullable
    private static PikminColor selectedColor(Level level, Player player) {
        if (level.isClientSide) {
            return DistExecutor.unsafeCallWhenOn(Dist.CLIENT, () -> () -> ClientThrowHud.getSelected());
        }
        return PikminThrowSelection.getSelected(player);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        // ★追加: しゃがみ+右クリック: 対象(ピクミンの色・オッチン)を、次に切り替える
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
                PikminThrowSelection.cycle(serverPlayer);
            }
            player.getCooldowns().addCooldown(this, 5);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        // ★追加: オッチンが対象のとき
        if (oatchiSelected(level, player)) {
            // 乗って突進しているときは、押した瞬間に、キャンセル
            if (player.getVehicle() instanceof OatchiEntity ridden && ridden.isRushing()) {
                if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
                    serverPlayer.displayClientMessage(OatchiEntity.cancelRush(serverPlayer), true);
                }
                player.getCooldowns().addCooldown(this, 10);
                return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
            }
            // それ以外は、長押しを始める(2秒ためて離すと、突進)
            // 乗っていないときは、オッチンが、プレイヤーの前に出て、狙う
            if (!level.isClientSide && player instanceof ServerPlayer aimPlayer) {
                OatchiEntity.beginAim(aimPlayer);
            }
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }

        // ヒカリを選んでいるときは、長押しを始める(離したときに、突進かフラッシュバーストになる)
        if (selectedColor(level, player) == PikminColor.GLOW) {
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }

        // 他の色は、これまでどおり、押した瞬間に突進する
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            this.charge(level, serverPlayer);
        }

        // 連続で使えるよう、クールダウンはほぼなし(2tick = 0.1秒)
        player.getCooldowns().addCooldown(this, 2);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    // 長押しできる時間(十分に長くしておく)
    @Override
    public int getUseDuration(ItemStack stack) {
        return 72000;
    }

    // 長押し中の構え(角笛を吹く構え)
    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.TOOT_HORN;
    }

    private static Component cooldownText(ServerPlayer player) {
        int seconds = (FlashBurst.cooldownRemaining(player) + 19) / 20;
        return PikminText.msg("flash_cooldown", seconds);
    }

    // 近くの、連れ歩き中のヒカリピクミン(すでに光の塊になっているものは除く)
    private static List<GlowPikminEntity> findGlows(ServerPlayer player) {
        List<GlowPikminEntity> glows = new ArrayList<>();
        for (PikminEntity pikmin : PikminThrowSelection.findThrowable(player)) {
            if (pikmin instanceof GlowPikminEntity glow && !glow.isFlashMerged()) {
                glows.add(glow);
            }
        }
        return glows;
    }

    // 長押し中: 1秒ごとに進み具合を出す。3秒たったら、ヒカリピクミンが、光の塊になる
    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide || !(entity instanceof ServerPlayer player)) {
            return;
        }
        int held = this.getUseDuration(stack) - remainingUseDuration;

        // ★追加: オッチンが対象のとき
        if (PikminThrowSelection.isOatchiSelected(player)) {
            this.oatchiHoldTick(player, held);
            return;
        }

        boolean cooling = FlashBurst.cooldownRemaining(player) > 0;

        if (held >= FLASH_CHARGE_TICKS) {
            if (FlashBurst.isHolding(player)) {
                return;   // すでに、光の塊を持っている
            }
            if (cooling) {
                if (held == FLASH_CHARGE_TICKS) {
                    player.displayClientMessage(cooldownText(player), true);
                }
                return;
            }
            List<GlowPikminEntity> glows = findGlows(player);
            if (glows.isEmpty()) {
                if (held == FLASH_CHARGE_TICKS) {
                    player.displayClientMessage(PikminText.msg("flash_no_glow"), true);
                }
                return;
            }
            // 準備完了: ヒカリピクミンが消えて、頭の上の光の塊になる
            FlashBurst.gather(player, glows);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.8F, 1.6F);
            player.displayClientMessage(PikminText.msg("flash_ready"), true);
            return;
        }

        if (cooling) {
            return;
        }
        if (held > 0 && held % 20 == 0) {
            player.displayClientMessage(PikminText.msg("flash_charging",
                    held / 20, FLASH_CHARGE_TICKS / 20), true);
        }
        // ためている間、プレイヤーのまわりに、光の粒を出す
        if (held % 4 == 0 && level instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.END_ROD,
                    player.getX(), player.getY() + 1.0D, player.getZ(),
                    2, 0.4D, 0.5D, 0.4D, 0.01D);
        }
    }

    // 離したとき: 光の塊を持っていたら、発動。3秒より短ければ、通常の突進
    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (level.isClientSide || !(entity instanceof ServerPlayer player)) {
            return;
        }
        int held = this.getUseDuration(stack) - timeLeft;

        // ★追加: オッチンが対象のとき
        if (PikminThrowSelection.isOatchiSelected(player)) {
            this.oatchiRelease(player, held);
            player.getCooldowns().addCooldown(this, 2);
            return;
        }

        if (FlashBurst.isHolding(player)) {
            int count = FlashBurst.launchHeld(player);
            if (count > 0) {
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        PikminSounds.CHARGING_HORN.get(), SoundSource.PLAYERS, 1.0F, 1.0F);
                player.displayClientMessage(PikminText.msg("flash_burst", count), true);
            }
        } else if (held >= FLASH_CHARGE_TICKS
                && PikminThrowSelection.getSelected(player) == PikminColor.GLOW) {
            // 3秒ためたが、準備完了にならなかった(クールタイム中・ヒカリがいない): 何もしない
            if (FlashBurst.cooldownRemaining(player) > 0) {
                player.displayClientMessage(cooldownText(player), true);
            }
        } else {
            this.charge(level, player);
        }
        player.getCooldowns().addCooldown(this, 2);
    }

    // ---- オッチンが対象のとき ----

    // ためる時間(tick。40tick = 2秒)
    private static final int OATCHI_CHARGE_TICKS = 40;

    // オッチンが対象か(画面側では、HUDが覚えている対象と、乗っているかで判断する)
    private static boolean oatchiSelected(Level level, Player player) {
        if (player.getVehicle() instanceof OatchiEntity) {
            return true;
        }
        if (level.isClientSide) {
            return DistExecutor.unsafeCallWhenOn(Dist.CLIENT, () -> () -> ClientThrowHud.isSelectedOatchi());
        }
        return PikminThrowSelection.isOatchiSelected(player);
    }

    // 長押し中: 進み具合を出す。2秒たったら、準備完了
    private void oatchiHoldTick(ServerPlayer player, int held) {
        OatchiEntity.updateAim(player);   // 狙う向きを、いまのレティクルの向きに合わせる
        int cooldown = OatchiEntity.rushCooldownOf(player);
        if (cooldown > 0) {
            // クールタイム中: 準備完了にならない。残りの秒数を出す
            if (held % 10 == 0) {
                player.displayClientMessage(PikminText.msg("oatchi_rush_cooldown", (cooldown + 19) / 20), true);
            }
            return;
        }
        if (held == OATCHI_CHARGE_TICKS) {
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.8F, 1.2F);
            player.displayClientMessage(PikminText.msg("oatchi_charge_ready"), true);
        } else if (held > 0 && held < OATCHI_CHARGE_TICKS && held % 20 == 0) {
            player.displayClientMessage(PikminText.msg("oatchi_charging",
                    held / 20, OATCHI_CHARGE_TICKS / 20), true);
        }
    }

    // 離したとき: 2秒ためていたら、突進。ためていなければ、乗っていないときだけ、ただ走る
    private void oatchiRelease(ServerPlayer player, int held) {
        OatchiEntity.endAim(player);   // 狙うのをやめる(そのあと、突進・移動)
        boolean ridden = OatchiEntity.getRidden(player) != null;
        Component message;
        if (held >= OATCHI_CHARGE_TICKS) {
            message = OatchiEntity.chargedRush(player);
        } else if (ridden) {
            player.displayClientMessage(PikminText.msg("oatchi_ride_hint"), true);
            return;
        } else {
            message = OatchiEntity.plainMove(player);
        }
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                PikminSounds.CHARGING_HORN.get(), SoundSource.PLAYERS, 1.0F, 1.0F);
        player.displayClientMessage(message, true);
    }

    // 通常の突進: 選んでいる色の、連れ歩き中のピクミンを、全員突進させる
    private void charge(Level level, ServerPlayer player) {

        PikminColor color = PikminThrowSelection.getSelected(player);

        int count = 0;
        if (color != null) {
            double yawRad = Math.toRadians(player.getYRot());
            Vec3 look = new Vec3(-Math.sin(yawRad), 0.0D, Math.cos(yawRad));

            // ロックオンレンズを持っていて、レティクルの近くに敵がいれば、その敵を追いかけて突進する(ユーザーの指定)
            LivingEntity lockTarget = LockOnLensItem.hasLens(player) ? LockOnLensItem.findTarget(player) : null;

            List<PikminEntity> list = PikminThrowSelection.findThrowable(player);
            for (PikminEntity pikmin : list) {
                if (pikmin.getPikminColor() != color) {
                    continue;
                }
                if (pikmin instanceof GlowPikminEntity glow && glow.isFlashMerged()) {
                    continue;   // 光の塊になっている最中は、突進しない
                }
                pikmin.startCharge(look, lockTarget);
                if (level instanceof ServerLevel serverLevel) {
                    serverLevel.sendParticles(ParticleTypes.CRIT,
                            pikmin.getX(), pikmin.getY() + 0.3D, pikmin.getZ(),
                            5, 0.15D, 0.15D, 0.15D, 0.1D);
                }
                count++;
            }
        }

        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                PikminSounds.CHARGING_HORN.get(), SoundSource.PLAYERS, 1.0F, 1.0F);

        if (count > 0) {
            // 突進する色の声(1回の指示で、1回だけ)
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    PikminSounds.CHARGE.get(color).get(), SoundSource.PLAYERS, 1.0F, 1.0F);
            player.displayClientMessage(PikminText.msg("charge_done",
                    PikminText.pikminName(color), count), true);
            // 突進した色がいなくなるので、投げる色の選択と表示を更新する
            PikminThrowSelection.update(player);
        } else {
            player.displayClientMessage(PikminText.msg("charge_none"), true);
        }
    }
}