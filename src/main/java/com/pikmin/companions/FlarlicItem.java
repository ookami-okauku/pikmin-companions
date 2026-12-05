package com.pikmin.companions;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

// ガーリップ: オニヨンに使うと、連れ歩けるピクミンの上限が5増える(最大100)
// 上限のときに使うと、大地のエキスとゲキカラスプレーがもらえる
public class FlarlicItem extends Item {

    // 上限のときのお礼の数(最小〜最大)
    private static final int NECTAR_MIN = 4;
    private static final int NECTAR_MAX = 6;
    private static final int SPRAY_MIN = 1;
    private static final int SPRAY_MAX = 3;

    public FlarlicItem(Item.Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!(level.getBlockState(pos).getBlock() instanceof OnionBlock)) {
            return InteractionResult.PASS;   // オニヨン以外には、使えない
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (context.getPlayer() instanceof ServerPlayer player && level instanceof ServerLevel serverLevel) {
            apply(player, serverLevel, pos, context.getItemInHand());
        }
        return InteractionResult.CONSUME;
    }

    private static void apply(ServerPlayer player, ServerLevel level, BlockPos pos, ItemStack stack) {
        FollowLimit limits = FollowLimit.get(level);
        UUID id = player.getUUID();
        double x = pos.getX() + 0.5D;
        double y = pos.getY() + 1.0D;
        double z = pos.getZ() + 0.5D;

        if (!limits.isMax(id)) {
            // 上限を増やす
            int before = limits.getLimit(id);
            int after = limits.increase(id);
            level.playSound(null, x, y, z, MultiplySounds.PIKMIN_MULTIPLY.get(), SoundSource.NEUTRAL, 1.0F, 1.0F);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, x, y, z, 12, 0.4D, 0.5D, 0.4D, 0.0D);
            player.displayClientMessage(PikminText.msg("flarlic_up", before, after), true);
        } else {
            // もう上限: お礼に、大地のエキスとゲキカラスプレー
            int nectar = NECTAR_MIN + level.random.nextInt(NECTAR_MAX - NECTAR_MIN + 1);
            int spray = SPRAY_MIN + level.random.nextInt(SPRAY_MAX - SPRAY_MIN + 1);
            give(player, new ItemStack(PikminOnions.NECTAR.get(), nectar));
            give(player, new ItemStack(PikminOnions.SPICY_SPRAY.get(), spray));
            level.playSound(null, x, y, z, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 1.0F, 1.2F);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, x, y, z, 12, 0.4D, 0.5D, 0.4D, 0.0D);
            player.displayClientMessage(PikminText.msg("flarlic_max", nectar, spray), true);
        }

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        player.swing(InteractionHand.MAIN_HAND, true);
    }

    // 持ち物に入れる(入りきらない分は、足元に落とす)
    private static void give(ServerPlayer player, ItemStack stack) {
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }
}