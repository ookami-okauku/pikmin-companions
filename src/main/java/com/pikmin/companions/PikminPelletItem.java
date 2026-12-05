package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

// 色ごとのペレット(1・5・10)。ピクミンに使うと、オニヨンの中のピクミンが増える。
// 草ブロックか耕した土の上面を右クリックすると、ペレット草として植わる
public class PikminPelletItem extends Item {

    private final PikminColor color;
    private final PelletSize size;

    public PikminPelletItem(Item.Properties properties, PikminColor color) {
        this(properties, color, PelletSize.ONE);
    }

    public PikminPelletItem(Item.Properties properties, PikminColor color, PelletSize size) {
        super(properties);
        this.color = color;
        this.size = size;
    }

    public PikminColor getColor() {
        return this.color;
    }

    public PelletSize getSize() {
        return this.size;
    }

    // 草ブロックか耕した土の上面を右クリックすると、ペレット草(芽)として植わる
    // (ヒカリペレットは、植えられない)
    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (this.color == PikminColor.GLOW || context.getClickedFace() != Direction.UP) {
            return InteractionResult.PASS;
        }
        Level level = context.getLevel();
        BlockPos ground = context.getClickedPos();
        BlockState groundState = level.getBlockState(ground);
        if (!groundState.is(Blocks.GRASS_BLOCK) && !groundState.is(Blocks.FARMLAND)) {
            return InteractionResult.PASS;
        }

        // 植える場所(上の1マスが、空いている・つぶせる草などで、水ではないこと)
        BlockPos plantPos = ground.above();
        BlockState atPlant = level.getBlockState(plantPos);
        if (!atPlant.canBeReplaced() || !atPlant.getFluidState().isEmpty()) {
            return InteractionResult.PASS;
        }
        // 芽の状態で、ペレットの大きさと同じ大きさのペレット草を植える
        BlockState posy = PelletPosies.PELLET_POSY.get().defaultBlockState()
                .setValue(PelletPosyBlock.SIZE, this.size);
        if (!posy.canSurvive(level, plantPos)) {
            return InteractionResult.PASS;
        }

        if (!level.isClientSide) {
            level.setBlock(plantPos, posy, 3);
            level.playSound(null, plantPos, SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 1.0F, 1.0F);
            if (context.getPlayer() == null || !context.getPlayer().getAbilities().instabuild) {
                context.getItemInHand().shrink(1);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}