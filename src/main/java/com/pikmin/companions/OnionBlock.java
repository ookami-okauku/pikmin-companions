package com.pikmin.companions;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

// オニヨンのブロック。縦3マス(土台・中・上)でできていて、中身(ブロックエンティティ)は土台だけが持つ
public class OnionBlock extends BaseEntityBlock {

    // どの部分か
    public static final EnumProperty<OnionPart> PART = EnumProperty.create("part", OnionPart.class);

    // 選択の枠(3マスとも同じ、少し細い縦長の箱)
    private static final VoxelShape SELECT_SHAPE = Block.box(2.0D, 0.0D, 2.0D, 14.0D, 16.0D, 14.0D);

    // 「上」の部分の当たり判定(球根の下側から上)。足のあたりには当たり判定がない
    private static final VoxelShape TOP_COLLISION = Block.box(0.0D, 10.0D, 0.0D, 16.0D, 16.0D, 16.0D);

    public OnionBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(PART, OnionPart.BASE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART);
    }

    // 中身(ブロックエンティティ)は、土台だけが持つ
    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART) == OnionPart.BASE ? new OnionBlockEntity(pos, state) : null;
    }

    // 土台だけ、GeckoLibのモデルで描く。中と上は見えない
    @Override
    public RenderShape getRenderShape(BlockState state) {
        return state.getValue(PART) == OnionPart.BASE ? RenderShape.ENTITYBLOCK_ANIMATED : RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SELECT_SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(PART) == OnionPart.TOP ? TOP_COLLISION : Shapes.empty();
    }

    // 置くとき: 上の2マスが空いていなければ、置けない
    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        Level level = context.getLevel();
        if (pos.getY() > level.getMaxBuildHeight() - 3) {
            return null;
        }
        if (!level.getBlockState(pos.above()).canBeReplaced(context)
                || !level.getBlockState(pos.above(2)).canBeReplaced(context)) {
            return null;
        }
        return this.defaultBlockState().setValue(PART, OnionPart.BASE);
    }

    // 置いたあと: 上の2マスを置いて、使える色を土台にコピーする
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                            @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide) {
            level.setBlock(pos.above(),
                    this.defaultBlockState().setValue(PART, OnionPart.MIDDLE), Block.UPDATE_ALL);
            level.setBlock(pos.above(2),
                    this.defaultBlockState().setValue(PART, OnionPart.TOP), Block.UPDATE_ALL);

            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof OnionBlockEntity onion) {
                onion.setColors(OnionBlockItem.readColors(stack));
            }
        }
    }

    // どの部分から見ても、土台の位置を返す
    private static BlockPos basePos(BlockPos pos, BlockState state) {
        return switch (state.getValue(PART)) {
            case BASE -> pos;
            case MIDDLE -> pos.below();
            case TOP -> pos.below(2);
        };
    }

    // 上下の部分が欠けたら、3マスとも消える(ピストン・爆発などで、一部だけ残らないように)
    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                  LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        OnionPart part = state.getValue(PART);
        OnionPart expected = null;
        if (direction == Direction.UP) {
            expected = switch (part) {
                case BASE -> OnionPart.MIDDLE;
                case MIDDLE -> OnionPart.TOP;
                case TOP -> null;
            };
        } else if (direction == Direction.DOWN) {
            expected = switch (part) {
                case BASE -> null;
                case MIDDLE -> OnionPart.BASE;
                case TOP -> OnionPart.MIDDLE;
            };
        }
        if (expected != null
                && !(neighborState.is(this) && neighborState.getValue(PART) == expected)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    // サーバーで、置いたあとも、まわりに芽が埋まれる場所があるかを調べる(OnionBlockEntity.serverTick)
    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || state.getValue(PART) != OnionPart.BASE) {
            return null;
        }
        return createTickerHelper(type, PikminOnions.ONION_BLOCK_ENTITY.get(), OnionBlockEntity::serverTick);
    }

    // 壊すとき: サバイバルなら、色の入ったオニヨンを1個落とす(3マスは updateShape で消える)
    @Override
    public void playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && !player.isCreative()) {
            BlockEntity be = level.getBlockEntity(basePos(pos, state));
            if (be instanceof OnionBlockEntity onion) {
                popResource(level, basePos(pos, state), OnionBlockItem.withColors(
                        PikminOnions.ONION_ITEM.get(), onion.getColors().toArray(new PikminColor[0])));
            }
        }
        super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos,
                                 Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }

        // ガーリップを持っているときは、画面を開かずに、アイテム側の処理に任せる
        if (player.getItemInHand(hand).is(PikminOnions.FLARLIC.get())) {
            return InteractionResult.PASS;
        }

        // どの部分を右クリックしても、土台の中身で、画面を開く
        if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel) {
            BlockPos base = basePos(pos, state);
            BlockEntity be = level.getBlockEntity(base);
            if (be instanceof OnionBlockEntity onion) {
                PikminNetwork.CHANNEL.send(
                        net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> serverPlayer),
                        OnionActions.createScreenPacket(serverPlayer, base, onion));
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}