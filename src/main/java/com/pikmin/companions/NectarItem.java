package com.pikmin.companions;

import java.util.Comparator;
import java.util.List;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

// 大地のエキス: 連れ歩き中のピクミンに使うと、近くのピクミンが花になる
public class NectarItem extends Item {

    // 1個で、花にできる数
    private static final int MAX_TARGETS = 10;

    // 右クリックしたピクミンから、この範囲のピクミンが対象(ブロック)
    private static final double RANGE = 6.0D;

    public NectarItem(Item.Properties properties) {
        super(properties);
    }

    // 使う。clicked は、右クリックしたピクミン
    public static void apply(ServerPlayer player, PikminEntity clicked, ItemStack stack) {
        // ヒカリピクミンには、使えない(エキスは、減らない)
        if (clicked instanceof GlowPikminEntity) {
            player.displayClientMessage(PikminText.msg("nectar_not_glow"), true);
            return;
        }
        if (!clicked.isFollowing()) {
            player.displayClientMessage(PikminText.msg("nectar_need_following"), true);
            return;
        }
        if (!(clicked.level() instanceof ServerLevel level)) {
            return;
        }

        // 近くの、自分の連れ歩き中で、まだ花ではないピクミン(つぼみ・花の絵がある色だけ)
        List<PikminEntity> targets = level.getEntitiesOfClass(
                PikminEntity.class,
                clicked.getBoundingBox().inflate(RANGE),
                p -> p.isAlive()
                        && p.isFollowing()
                        && !p.isThrown()
                        && p.supportsGrowth()
                        && p.getGrowthStage() < PikminEntity.STAGE_FLOWER
                        && player.getUUID().equals(p.getOwnerUUID())
                        && !(p instanceof GlowPikminEntity)
                        && p.distanceToSqr(clicked) <= RANGE * RANGE);
        if (targets.isEmpty()) {
            player.displayClientMessage(PikminText.msg("nectar_none_nearby"), true);
            return;   // エキスは、減らない
        }

        // 右クリックしたピクミンに近い順に、10匹まで
        targets.sort(Comparator.comparingDouble(p -> p.distanceToSqr(clicked)));
        int count = Math.min(MAX_TARGETS, targets.size());
        for (int i = 0; i < count; i++) {
            PikminEntity pikmin = targets.get(i);
            pikmin.setGrowthStage(PikminEntity.STAGE_FLOWER);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                    pikmin.getX(), pikmin.getY() + pikmin.getBbHeight(), pikmin.getZ(),
                    6, 0.2D, 0.2D, 0.2D, 0.0D);
        }

        level.playSound(null, clicked.getX(), clicked.getY(), clicked.getZ(),
                PikminSounds.UPGRADE_PIKMIN.get(), SoundSource.NEUTRAL, 1.0F, 1.0F);
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        player.swing(InteractionHand.MAIN_HAND, true);
        player.displayClientMessage(PikminText.msg("nectar_done", count), true);
    }
}