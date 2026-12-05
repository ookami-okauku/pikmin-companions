package com.pikmin.companions;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.AABB;

// ペレット草。段階0(芽)・1(双葉)は1マス、段階2(つぼみ)・3(ペレット)は縦2マス(下と上)
// ブロックエンティティ(GeckoLibの絵)は、下だけが持つ。上は、見えない当たり判定だけ
public class PelletPosyBlock extends BaseEntityBlock implements BonemealableBlock {

    // 育ち具合: 0 = 芽、1 = 双葉、2 = つぼみ、3 = ペレットができた
    public static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 3);

    // ペレットの色の番号(0〜7)。PelletPosies.COLORS の並び順
    public static final IntegerProperty COLOR = IntegerProperty.create("color", 0, 7);

    // 下か上か
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;

    // ペレットの大きさ(1・5・10)
    public static final EnumProperty<PelletSize> SIZE = EnumProperty.create("size", PelletSize.class);

    // ---- 数字を変えると、育つ速さなどが変わる ----

    // 芽からペレットができるまでの、おおよその全体の時間(分)。草ブロックでも耕した土でも、同じ
    private static final float GROW_MINUTES_ONE = 10.0F;     // 1ペレット草
    private static final float GROW_MINUTES_FIVE = 15.0F;    // 5ペレット草
    private static final float GROW_MINUTES_TEN = 20.0F;     // 10ペレット草

    // そのうち、つぼみから花(ペレットができる)までの時間(分)。収穫したあと、次に実るまでの時間にもなる
    // (芽 → 双葉 → つぼみ の2回は、全体からこの時間を引いた残りを、2等分する)
    private static final float BUD_MINUTES_ONE = 5.0F;
    private static final float BUD_MINUTES_FIVE = 8.0F;
    private static final float BUD_MINUTES_TEN = 10.0F;

    // ペレットの色が、次の色に変わる間隔(tick。80 = 4秒)
    private static final int COLOR_CYCLE_TICKS = 80;

    // 収穫したあと、戻る段階(2 = つぼみ、1 = 双葉、0 = 芽。小さいほど、次に実るまで長い)
    private static final int HARVEST_RESET_STAGE = 2;

    // ペレットを取るときに、ピクミン・オッチンを探す範囲(ペレット草から、ブロック)
    private static final double FOLLOWER_RANGE = 10.0D;

    // 選択の枠
    private static final VoxelShape SHAPE_SPROUT = Block.box(5.0D, 0.0D, 5.0D, 11.0D, 5.0D, 11.0D);
    private static final VoxelShape SHAPE_STEM = Block.box(4.0D, 0.0D, 4.0D, 12.0D, 16.0D, 12.0D);
    private static final VoxelShape SHAPE_UPPER = Block.box(3.0D, 0.0D, 3.0D, 13.0D, 16.0D, 13.0D);

    public PelletPosyBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(STAGE, 0)
                .setValue(COLOR, 0)
                .setValue(HALF, DoubleBlockHalf.LOWER)
                .setValue(SIZE, PelletSize.ONE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(STAGE, COLOR, HALF, SIZE);
    }

    // 中身(ブロックエンティティ)は、下だけが持つ
    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? new PelletPosyBlockEntity(pos, state) : null;
    }

    // 下だけ、GeckoLibのモデルで描く。上は見えない
    @Override
    public RenderShape getRenderShape(BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER
                ? RenderShape.ENTITYBLOCK_ANIMATED : RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (state.getValue(HALF) == DoubleBlockHalf.UPPER) {
            return SHAPE_UPPER;
        }
        return state.getValue(STAGE) == 0 ? SHAPE_SPROUT : SHAPE_STEM;
    }

    // ぶつからない(通り抜けられる)
    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    // 草ブロックと耕した土の上だけに、立てる。上は、下の部分の上だけ
    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockState below = level.getBlockState(pos.below());
        if (state.getValue(HALF) == DoubleBlockHalf.UPPER) {
            return below.is(this) && below.getValue(HALF) == DoubleBlockHalf.LOWER;
        }
        return below.is(Blocks.GRASS_BLOCK) || below.is(Blocks.FARMLAND);
    }

    // 上下の部分が欠けたら、全部消える(壊す・ピストン・爆発などで、一部だけ残らないように)
    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                  LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(HALF) == DoubleBlockHalf.UPPER) {
            if (direction == Direction.DOWN
                    && !(neighborState.is(this) && neighborState.getValue(HALF) == DoubleBlockHalf.LOWER)) {
                return Blocks.AIR.defaultBlockState();
            }
        } else {
            // 縦2マスの段階の下は、上がなければ消える
            if (direction == Direction.UP && state.getValue(STAGE) >= 2
                    && !(neighborState.is(this) && neighborState.getValue(HALF) == DoubleBlockHalf.UPPER)) {
                return Blocks.AIR.defaultBlockState();
            }
            if (direction == Direction.DOWN && !this.canSurvive(state, level, pos)) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    // どの部分から見ても、下の部分の位置を返す
    private static BlockPos lowerPos(BlockPos pos, BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
    }

    // ---- 育つ ----

    // 育つのは、下の部分で、まだペレットができていないときだけ
    @Override
    public boolean isRandomlyTicking(BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER && state.getValue(STAGE) < 3;
    }

    @Override
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        float total;
        float bud;
        switch (state.getValue(SIZE)) {
            case FIVE -> { total = GROW_MINUTES_FIVE; bud = BUD_MINUTES_FIVE; }
            case TEN -> { total = GROW_MINUTES_TEN; bud = BUD_MINUTES_TEN; }
            default -> { total = GROW_MINUTES_ONE; bud = BUD_MINUTES_ONE; }
        }
        // いまの1回の成長にかかる時間(分): つぼみ → 花は bud、それより前は、残りを2等分
        float stepMinutes = state.getValue(STAGE) == 2 ? bud : (total - bud) / 2.0F;
        stepMinutes = Math.max(stepMinutes, 0.1F);

        // その時間になるような確率(ランダムtickは、標準の設定で、1つのブロックに、平均して約1365tickごとに来る)
        float chance = Math.min(1.0F, 1.1378F / stepMinutes);
        if (random.nextFloat() < chance) {
            this.grow(level, pos, state);
        }
    }

    // 次の段階へ進める(上に空きがなくて、のびられないときは false)
    private boolean grow(ServerLevel level, BlockPos pos, BlockState state) {
        int stage = state.getValue(STAGE);
        if (stage >= 3) {
            return false;
        }
        int next = stage + 1;
        BlockState newState = state.setValue(STAGE, next);

        if (next == 2) {
            // つぼみになるとき、上の1マスが必要(先に上を置いて、あとから下を変える)
            BlockPos above = pos.above();
            if (level.isOutsideBuildHeight(above)) {
                return false;
            }
            BlockState aboveState = level.getBlockState(above);
            if (!aboveState.canBeReplaced() || !aboveState.getFluidState().isEmpty()) {
                return false;
            }
            level.setBlock(above, this.defaultBlockState().setValue(HALF, DoubleBlockHalf.UPPER), Block.UPDATE_ALL);
        }
        if (next == 3) {
            // ペレットができたとき、最初の色は、ランダム
            newState = newState.setValue(COLOR, level.random.nextInt(PelletPosies.COLORS.length));
        }
        level.setBlock(pos, newState, Block.UPDATE_ALL);

        level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                pos.getX() + 0.5D, pos.getY() + (next >= 2 ? 1.2D : 0.4D), pos.getZ() + 0.5D,
                4, 0.25D, 0.25D, 0.25D, 0.0D);

        // ペレットができて、咲いたとき(骨粉でも、時間でも)に、音を鳴らす
        if (next == 3) {
            level.playSound(null, pos, PikminSounds.PELLET_POSY_BLOOM.get(), SoundSource.BLOCKS, 0.8F, 1.0F);
        }
        return true;
    }

    // ---- ペレットの色が、4秒ごとに変わる ----

    // 置かれたとき(育って、ペレットができたときも)、色を変える時計を始める
    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean isMoving) {
        super.onPlace(state, level, pos, oldState, isMoving);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel
                && state.getValue(HALF) == DoubleBlockHalf.LOWER && state.getValue(STAGE) == 3
                && !serverLevel.getBlockTicks().hasScheduledTick(pos, this)) {
            serverLevel.scheduleTick(pos, this, COLOR_CYCLE_TICKS);
        }
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(HALF) != DoubleBlockHalf.LOWER || state.getValue(STAGE) != 3) {
            return;
        }
        int next = (state.getValue(COLOR) + 1) % PelletPosies.COLORS.length;
        level.setBlock(pos, state.setValue(COLOR, next), Block.UPDATE_CLIENTS);

        // 新しい色の、小さな粒と、やさしい音(音階のように、色ごとに音が高くなる)
        int rgb = PelletPosies.COLORS[next].getOnionRgb();
        Vector3f rgbVec = new Vector3f(((rgb >> 16) & 255) / 255.0F,
                ((rgb >> 8) & 255) / 255.0F, (rgb & 255) / 255.0F);
        level.sendParticles(new DustParticleOptions(rgbVec, 1.0F),
                pos.getX() + 0.5D, pos.getY() + 1.55D, pos.getZ() + 0.5D,
                5, 0.3D, 0.2D, 0.3D, 0.0D);
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS,
                0.5F, 0.7F + next * 0.1F);

        if (!level.getBlockTicks().hasScheduledTick(pos, this)) {
            level.scheduleTick(pos, this, COLOR_CYCLE_TICKS);
        }
    }

    // ペレットを取るのに必要なピクミンの数
    private static int requiredPikmin(PelletSize size) {
        return switch (size) {
            case FIVE -> 5;
            case TEN -> 10;
            default -> 1;
        };
    }

    // 近くの、自分の連れ歩き中のピクミンの数
    private static int countFollowers(Level level, Player player, BlockPos pos) {
        return level.getEntitiesOfClass(PikminEntity.class,
                new AABB(pos).inflate(FOLLOWER_RANGE),
                p -> p.isAlive() && player.getUUID().equals(p.getOwnerUUID())
                        && p.isFollowing() && !p.isThrown()).size();
    }

    // 近くに、自分のオッチン(連れ歩き中、または乗っている)がいるか
    private static boolean hasOatchiNearby(Level level, Player player, BlockPos pos) {
        return !level.getEntitiesOfClass(OatchiEntity.class,
                new AABB(pos).inflate(FOLLOWER_RANGE),
                o -> o.isAlive() && o.isOwnedBy(player)
                        && (o.isFollowing() || o.isVehicle())).isEmpty();
    }

    // ---- 収穫(右クリック) ----

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos,
                                 Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        BlockPos lower = lowerPos(pos, state);
        BlockState lowerState = level.getBlockState(lower);
        if (!lowerState.is(this) || lowerState.getValue(STAGE) != 3) {
            return InteractionResult.PASS;   // まだ実っていない
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }

        // ピクミンが足りないと、取れない(オッチンが近くにいれば、大きさに関係なく取れる)
        int required = requiredPikmin(lowerState.getValue(SIZE));
        if (!hasOatchiNearby(level, player, lower)) {
            int count = countFollowers(level, player, lower);
            if (count < required) {
                player.displayClientMessage(PikminText.msg("posy_need", count, required), true);
                return InteractionResult.CONSUME;
            }
        }

        // そのときの色のペレットを、1個渡す(持ち物がいっぱいなら、足元に落とす)
        PikminColor color = PelletPosies.COLORS[lowerState.getValue(COLOR)];
        ItemStack pellet = new ItemStack(PikminOnions.pelletItem(color, lowerState.getValue(SIZE)));
        if (!player.getInventory().add(pellet)) {
            player.drop(pellet, false);
        }

        // 実る前の状態に戻る(消えない)
        level.setBlock(lower, lowerState.setValue(STAGE, HARVEST_RESET_STAGE).setValue(COLOR, 0), Block.UPDATE_ALL);
        if (HARVEST_RESET_STAGE < 2) {
            level.setBlock(lower.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);   // のびた部分を、なくす
        }

        level.playSound(null, lower, SoundEvents.SWEET_BERRY_BUSH_PICK_BERRIES, SoundSource.BLOCKS,
                1.0F, 0.8F + level.random.nextFloat() * 0.4F);
        if (level instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                    lower.getX() + 0.5D, lower.getY() + 1.5D, lower.getZ() + 0.5D,
                    6, 0.3D, 0.3D, 0.3D, 0.0D);
        }
        return InteractionResult.CONSUME;
    }

    // ---- 骨粉(1回で、1段階進む) ----

    @Override
    public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state, boolean isClient) {
        BlockPos lower = lowerPos(pos, state);
        BlockState lowerState = level.getBlockState(lower);
        if (!lowerState.is(this) || lowerState.getValue(STAGE) >= 3) {
            return false;
        }
        if (lowerState.getValue(STAGE) == 1) {
            // つぼみになるには、上に空きが必要
            BlockState above = level.getBlockState(lower.above());
            return above.canBeReplaced() && above.getFluidState().isEmpty();
        }
        return true;
    }

    @Override
    public boolean isBonemealSuccess(Level level, RandomSource random, BlockPos pos, BlockState state) {
        return true;
    }

    @Override
    public void performBonemeal(ServerLevel level, RandomSource random, BlockPos pos, BlockState state) {
        BlockPos lower = lowerPos(pos, state);
        BlockState lowerState = level.getBlockState(lower);
        if (lowerState.is(this)) {
            this.grow(level, lower, lowerState);
        }
    }
}