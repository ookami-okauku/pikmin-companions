package com.pikmin.companions;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public class BombRockItem extends Item {
    private static final double THROW_SPEED = 0.9D;   // 投げる強さ
    private static final int COOLDOWN = 20;           // 連続で投げられない時間(tick)

    public BombRockItem(Item.Properties properties) {
        super(properties);
    }

    // 右クリックで、前に投げる
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (!level.isClientSide) {
            BombRockEntity rock = new BombRockEntity(BombRocks.BOMB_ROCK_ENTITY.get(), level);
            rock.setOwner(player);
            rock.setPos(player.getX(), player.getEyeY() - 0.2D, player.getZ());

            Vec3 look = player.getLookAngle();
            Vec3 motion = player.getDeltaMovement();
            rock.setDeltaMovement(look.x * THROW_SPEED + motion.x,
                    look.y * THROW_SPEED + 0.2D,
                    look.z * THROW_SPEED + motion.z);
            level.addFreshEntity(rock);

            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.6F, 0.8F);
        }

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        player.getCooldowns().addCooldown(this, COOLDOWN);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
}