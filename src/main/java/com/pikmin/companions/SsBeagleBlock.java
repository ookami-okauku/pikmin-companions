package com.pikmin.companions;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.server.level.ServerPlayer;

// ビーグル号: 3ブロックの高さで、浮かんでいる。3つ目のブロックだけ、当たり判定がある
public class SsBeagleBlock extends BaseEntityBlock {
    public static final EnumProperty<BeaglePart> PART = EnumProperty.create("part", BeaglePart.class);
    private static final VoxelShape SHAPE = Block.box(0.5D, 0.0D, 0.5D, 15.5D, 16.0D, 15.5D);

    public SsBeagleBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_RED)
                .strength(3.0F, 3600000.0F)      // 爆発では、壊れない
                .sound(SoundType.METAL)
                .noOcclusion()
                .lightLevel(state -> 7)
                .pushReaction(PushReaction.BLOCK));
        this.registerDefaultState(this.stateDefinition.any().setValue(PART, BeaglePart.LOWER));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART);
    }

    // ---- 表示・形 ----

    @Override
    public RenderShape getRenderShape(BlockState state) {
        // モデルは、いちばん下の部分だけが、表示する
        return state.getValue(PART) == BeaglePart.LOWER ? RenderShape.ENTITYBLOCK_ANIMATED : RenderShape.INVISIBLE;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART) == BeaglePart.LOWER ? new SsBeagleBlockEntity(pos, state) : null;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        // 3つ目だけ、当たり判定がある(下の2つは、くぐれる)
        return state.getValue(PART) == BeaglePart.UPPER ? SHAPE : Shapes.empty();
    }

    // ---- 置く ----

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        if (pos.getY() > level.getMaxBuildHeight() - 3) {
            return null;
        }
        // 上の2ブロックが、空いているときだけ置ける
        if (!level.getBlockState(pos.above()).canBeReplaced(ctx)
                || !level.getBlockState(pos.above(2)).canBeReplaced(ctx)) {
            return null;
        }
        return this.defaultBlockState().setValue(PART, BeaglePart.LOWER);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlock(pos.above(), state.setValue(PART, BeaglePart.MIDDLE), flags);
        level.setBlock(pos.above(2), state.setValue(PART, BeaglePart.UPPER), flags);
    }

    // ---- こわす ----

    // 1つでも欠けたら、残りも消える
    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbor,
                                  LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        BeaglePart part = state.getValue(PART);
        if (dir == Direction.UP && part != BeaglePart.UPPER) {
            if (!neighbor.is(this) || neighbor.getValue(PART) != part.above()) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        if (dir == Direction.DOWN && part != BeaglePart.LOWER) {
            if (!neighbor.is(this) || neighbor.getValue(PART) != part.below()) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        return super.updateShape(state, dir, neighbor, level, pos, neighborPos);
    }

    // どの部分を壊しても、いちばん下を、ドロップありで壊す
    @Override
    public void playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide) {
            BeaglePart part = state.getValue(PART);
            if (part != BeaglePart.LOWER) {
                level.destroyBlock(pos.below(part.ordinal()), !player.isCreative(), player);
            }
        }
        super.playerWillDestroy(level, pos, state, player);
    }

    // ドロップ: いちばん下の部分だけが、ビーグル号のアイテムを出す(道具は、いらない)
    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return state.getValue(PART) == BeaglePart.LOWER
                ? List.of(new ItemStack(Beagles.SS_BEAGLE_ITEM.get()))
                : List.of();
    }

    // ---- 右クリック(段階2・3で、中身を作る) ----

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            if (player.isShiftKeyDown()) {
                // どの高さを押しても、いちばん下の位置から、オッチンが出る
                BlockPos lower = pos.below(state.getValue(PART).ordinal());
                BeagleOatchi.summon(serverPlayer, lower);
            } else {
                // ボスの証を持っているときは、渡して取引を解放する(解放済みなら、ふつうに取引画面)
                ItemStack held = player.getItemInHand(hand);
                BeagleMerchant.Unlock unlock = BeagleMerchant.Unlock.byKeyItem(held);
                if (unlock != null && BeagleMerchant.tryUnlock(serverPlayer, held, unlock)) {
                    return InteractionResult.CONSUME;
                }
                BeagleMerchant.open(serverPlayer);   // 取引画面
            }
        }
        return InteractionResult.CONSUME;
    }
}