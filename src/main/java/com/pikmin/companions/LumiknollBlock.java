package com.pikmin.companions;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.network.PacketDistributor;

// ヒカリヅカ: 地面に置く小山。ヒカリピクミンを出し入れする
// 日光があたっていないときだけ、穴が光って、まわりを少し照らす
public class LumiknollBlock extends Block {

    // 光っているか(日光があたっていないとき true)
    public static final BooleanProperty LIT = BooleanProperty.create("lit");

    // 光っているときの、まわりを照らす明るさ(松明は14)
    public static final int LIGHT_LEVEL = 7;

    // 日光を確かめる間隔(tick。20tick = 1秒)
    private static final int CHECK_INTERVAL = 20;

    // 形(モデルの4段に合わせている)
    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(1.0D, 0.0D, 1.0D, 15.0D, 6.0D, 15.0D),
            Block.box(2.0D, 6.0D, 2.0D, 14.0D, 11.0D, 14.0D),
            Block.box(3.0D, 11.0D, 3.0D, 13.0D, 14.0D, 13.0D),
            Block.box(4.0D, 14.0D, 4.0D, 12.0D, 16.0D, 12.0D));

    public LumiknollBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(LIT, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    // 日光があたっていないか(光るべきか)
    private static boolean shouldBeLit(Level level, BlockPos pos) {
        return !GlowPikminEntity.isSunlit(level, pos.above());
    }

    // 置くとき: その場所の日光に合わせた状態で置く
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(LIT,
                shouldBeLit(context.getLevel(), context.getClickedPos()));
    }

    // 置いたあと: 日光の確認を始める
    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean isMoving) {
        super.onPlace(state, level, pos, oldState, isMoving);
        if (!level.isClientSide && !oldState.is(this)) {
            level.scheduleTick(pos, this, CHECK_INTERVAL);
        }
    }

    // 1秒ごと: 日光を確かめて、状態が違っていたら、切り替える
    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        this.refresh(state, level, pos);
        level.scheduleTick(pos, this, CHECK_INTERVAL);
    }

    private void refresh(BlockState state, ServerLevel level, BlockPos pos) {
        boolean lit = shouldBeLit(level, pos);
        if (state.getValue(LIT) != lit) {
            level.setBlock(pos, state.setValue(LIT, lit), Block.UPDATE_ALL);
        }
    }

    // 下が、固い地面のときだけ置ける
    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos below = pos.below();
        return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    // 下の地面がなくなったら、壊れる
    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                  LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (direction == Direction.DOWN && !state.canSurvive(level, pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    // 右クリック: 出し入れの画面を開く(オニヨンと同じ画面を使う)
    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos,
                                 Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel) {
            // 前から置いてあったヒカリヅカも、ここで、日光の確認を始める
            this.refresh(state, serverLevel, pos);
            if (!serverLevel.getBlockTicks().hasScheduledTick(pos, this)) {
                serverLevel.scheduleTick(pos, this, CHECK_INTERVAL);
            }

            PikminNetwork.CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> serverPlayer),
                    OnionActions.createScreenPacket(serverPlayer, pos, EnumSet.of(PikminColor.GLOW)));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}