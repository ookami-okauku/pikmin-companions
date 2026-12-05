package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

// 見張り砲台のアイテム: ブロックの面を右クリックすると、そこに置く(向きは、置いた人が向いている方)
public class SentryTurretItem extends Item {

    public SentryTurretItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        BlockPos pos = context.getClickedPos().relative(context.getClickedFace());
        double x = pos.getX() + 0.5D;
        double y = pos.getY();
        double z = pos.getZ() + 0.5D;
        // 置く場所に、ブロックや生き物がないか
        AABB box = ManAtLegs.SENTRY_TURRET.get().getDimensions().makeBoundingBox(x, y, z);
        if (!level.noCollision(box) || !level.getEntities(null, box).isEmpty()) {
            return InteractionResult.FAIL;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        SentryTurretEntity turret = ManAtLegs.SENTRY_TURRET.get().create(level);
        if (turret == null) {
            return InteractionResult.FAIL;
        }
        float yaw = player.getYRot();
        turret.moveTo(x, y, z, yaw, 0.0F);
        turret.setup(player, yaw);
        level.addFreshEntity(turret);
        level.playSound(null, x, y, z, ManAtLegsSounds.OPEN.get(), SoundSource.NEUTRAL, 0.8F, 1.5F);
        ItemStack stack = context.getItemInHand();
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        return InteractionResult.CONSUME;
    }
}
