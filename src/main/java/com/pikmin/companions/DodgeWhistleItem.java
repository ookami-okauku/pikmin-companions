package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

// カイヒ笛。使うと、まわりのプレイヤーと、自分のピクミン・オッチンが、
// 使った人が向いている方向(レティクルの方向)の、反対がわへジャンプしてよける。
// 範囲は、ふつう DODGE_RANGE。持ち物にワイド笛があれば、ピクミン笛と同じように広がる
public class DodgeWhistleItem extends Item {

    // ★届く範囲(ブロック。ワイド笛があれば、ワイド笛の範囲)
    private static final double DODGE_RANGE = 10.0D;
    // ★ジャンプの強さ: 横(後ろへ。0.96 でおよそ7ブロック進む。0.55 でおよそ4ブロック)と、上
    private static final double DODGE_HORIZONTAL = 0.96D;
    private static final double DODGE_VERTICAL = 0.42D;
    // ★連打を防ぐ時間(tick)
    private static final int COOLDOWN_TICKS = 20;
    // ★笛の音の大きさと高さ
    private static final float SOUND_VOLUME = 1.0F;
    private static final float SOUND_PITCH = 1.5F;
    // ★ジャンプした人・ピクミン・オッチンの足元に出す煙の数
    private static final int PUFF_COUNT = 6;

    public DodgeWhistleItem(Item.Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
            double range = PowerWhistleItem.whistleRange(player, DODGE_RANGE);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    PikminSounds.PIKMIN_WHISTLE.get(), SoundSource.PLAYERS, SOUND_VOLUME, SOUND_PITCH);
            PikminWhistleItem.spawnRangeRing(serverLevel, player, range);

            // 向いている方向(横だけ)の反対。真上・真下を見ていても、体の向きで決まる
            float yaw = player.getYRot() * Mth.DEG_TO_RAD;
            Vec3 back = new Vec3(Mth.sin(yaw), 0.0D, -Mth.cos(yaw));
            Vec3 motion = new Vec3(back.x * DODGE_HORIZONTAL, DODGE_VERTICAL, back.z * DODGE_HORIZONTAL);

            for (Entity e : targets(serverLevel, player, range)) {
                dodge(serverLevel, e, motion);
            }
        }
        player.getCooldowns().addCooldown(this, COOLDOWN_TICKS);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    // ジャンプさせるもの: 範囲の中のプレイヤー(使った人も)・自分のピクミン・自分のオッチン。
    // 何かに乗っているもの(オッチンに乗ったプレイヤーなど)は、乗り物といっしょに動くので、のぞく。倒れているピクミンも、のぞく
    private static List<Entity> targets(ServerLevel level, Player player, double range) {
        double rangeSqr = range * range;
        List<Entity> list = new ArrayList<>();
        for (Player p : level.players()) {
            if (!p.isSpectator() && !p.isPassenger() && p.distanceToSqr(player) <= rangeSqr) {
                list.add(p);
            }
        }
        list.addAll(level.getEntitiesOfClass(PikminEntity.class, player.getBoundingBox().inflate(range),
                p -> p.isAlive() && !p.isPassenger() && !p.isThrown() && !p.isDowned()
                        && player.getUUID().equals(p.getOwnerUUID()) && p.distanceToSqr(player) <= rangeSqr));
        list.addAll(level.getEntitiesOfClass(OatchiEntity.class, player.getBoundingBox().inflate(range),
                o -> o.isAlive() && !o.isPassenger() && o.isOwnedBy(player) && o.distanceToSqr(player) <= rangeSqr));
        return list;
    }

    // ジャンプさせる(プレイヤーや、プレイヤーが乗ったオッチンは、画面の側で動くので、hurtMarked で動きを送る)
    private static void dodge(ServerLevel level, Entity e, Vec3 motion) {
        if (e instanceof PikminEntity pikmin) {
            pikmin.getNavigation().stop();   // 歩いている途中でも、ジャンプを優先する
        }
        e.setDeltaMovement(motion);
        e.setOnGround(false);
        e.hasImpulse = true;
        e.hurtMarked = true;
        level.sendParticles(ParticleTypes.CLOUD, e.getX(), e.getY() + 0.1D, e.getZ(),
                PUFF_COUNT, 0.2D, 0.05D, 0.2D, 0.02D);
    }
}
