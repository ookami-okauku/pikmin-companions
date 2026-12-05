package com.pikmin.companions;

import java.util.EnumMap;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

// 仕切弁ボックス。横2×2・高さ1マス(4ブロック)でできていて、上の面が地面と同じ高さになる。
// 右クリックでふたが開き、開いた穴に入ると、どうくつの世界へ行く(どうくつの中のボックスは、元の世界へ帰る)
public class ValveBoxBlock extends BaseEntityBlock {

    public static final EnumProperty<ValveBoxPart> PART = EnumProperty.create("part", ValveBoxPart.class);
    public static final BooleanProperty OPEN = BooleanProperty.create("open");
    // 地下への穴のとき: true = 上の階へもどる穴、false = 下の階へ行く穴(仕切弁ボックスでは使わない)
    public static final BooleanProperty UP = BooleanProperty.create("up");

    // ★開いた穴の形(2×2全体を、横0〜32・高さ0〜16のマス目で表したもの。モデルと同じ大きさ)
    private static final int WALL = 3;    // 外の壁の厚さ
    private static final int FLOOR = 4;   // 穴の底の高さ
    private static final int SIZE = 32;   // 2×2全体の横幅

    // ★穴に入ったと判定する高さ(ボックスの下の面から、この高さより足が下に来たら移動する)
    private static final double ENTER_HEIGHT = 0.5D;
    // ★オッチンに乗っているときは、ふちの上(ボックスの上の面)に乗っても、体の真ん中が穴の上なら移動する
    // (オッチンの体は穴とほぼ同じ幅なので、穴に落ちにくい)。ボックスの上の面から、この高さまで
    private static final double RIM_ENTER_HEIGHT = 1.1D;

    // ★ふたの開け閉めの音の大きさ
    private static final float LID_VOLUME = 1.0F;

    // 開いているときの、部分ごとの当たり判定(閉じているときは、ふつうのブロックと同じ)
    private static final Map<ValveBoxPart, VoxelShape> OPEN_SHAPES = new EnumMap<>(ValveBoxPart.class);

    static {
        int[][] boxes = {
                // x1, y1, z1, x2, y2, z2
                {0, 0, 0, WALL, 16, SIZE},                       // 西の壁
                {SIZE - WALL, 0, 0, SIZE, 16, SIZE},             // 東の壁
                {WALL, 0, 0, SIZE - WALL, 16, WALL},             // 北の壁
                {WALL, 0, SIZE - WALL, SIZE - WALL, 16, SIZE},   // 南の壁
                {WALL, 0, WALL, SIZE - WALL, FLOOR, SIZE - WALL} // 底
        };
        for (ValveBoxPart part : ValveBoxPart.values()) {
            int ox = part.dx * 16;
            int oz = part.dz * 16;
            VoxelShape shape = Shapes.empty();
            for (int[] b : boxes) {
                int x1 = Math.max(b[0] - ox, 0);
                int x2 = Math.min(b[3] - ox, 16);
                int z1 = Math.max(b[2] - oz, 0);
                int z2 = Math.min(b[5] - oz, 16);
                if (x1 < x2 && z1 < z2) {
                    shape = Shapes.or(shape, Block.box(x1, b[1], z1, x2, b[4], z2));
                }
            }
            OPEN_SHAPES.put(part, shape.optimize());
        }
    }

    // 下の階への穴(地下への穴)か。false なら仕切弁ボックス(地上とどうくつの行き来)
    private final boolean deeper;

    public ValveBoxBlock(Properties properties) {
        this(properties, false);
    }

    public ValveBoxBlock(Properties properties, boolean deeper) {
        super(properties);
        this.deeper = deeper;
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(PART, ValveBoxPart.MAIN).setValue(OPEN, false).setValue(UP, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART, OPEN, UP);
    }

    // 中身(ブロックエンティティ)は、MAIN だけが持つ
    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART) == ValveBoxPart.MAIN ? new ValveBoxBlockEntity(pos, state) : null;   // 種類は state のブロックで決まる
    }

    // MAIN だけ、GeckoLib のモデルで2×2全体を描く。ほかは見えない
    @Override
    public RenderShape getRenderShape(BlockState state) {
        return state.getValue(PART) == ValveBoxPart.MAIN ? RenderShape.ENTITYBLOCK_ANIMATED : RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(OPEN) ? OPEN_SHAPES.get(state.getValue(PART)) : Shapes.block();
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return this.getShape(state, level, pos, context);
    }

    // MAIN の位置(どの部分から見ても)
    public static BlockPos mainPos(BlockPos pos, BlockState state) {
        ValveBoxPart part = state.getValue(PART);
        return pos.offset(-part.dx, 0, -part.dz);
    }

    // 置くとき: クリックした場所が北西のすみ。東・南・南東の3マスが空いていなければ、置けない
    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        Level level = context.getLevel();
        for (ValveBoxPart part : ValveBoxPart.values()) {
            if (part != ValveBoxPart.MAIN
                    && !level.getBlockState(pos.offset(part.dx, 0, part.dz)).canBeReplaced(context)) {
                return null;
            }
        }
        return this.defaultBlockState();
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                            @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide) {
            placeRest(level, state, pos, state.getValue(OPEN));
        }
    }

    // MAIN 以外の3マスを置く
    private static void placeRest(LevelAccessor level, BlockState mainState, BlockPos main, boolean open) {
        BlockState base = mainState.setValue(OPEN, open);
        for (ValveBoxPart part : ValveBoxPart.values()) {
            if (part != ValveBoxPart.MAIN) {
                level.setBlock(main.offset(part.dx, 0, part.dz), base.setValue(PART, part), Block.UPDATE_ALL);
            }
        }
    }

    // 4マスをまとめて置く(どうくつの中に、帰りのボックスを作るとき)
    public static void placeWhole(LevelAccessor level, BlockPos main, boolean open) {
        placeWhole(level, ValveBoxes.VALVE_BOX.get(), main, open);
    }

    // 4マスをまとめて置く(block = 仕切弁ボックスか、地下への穴)
    public static void placeWhole(LevelAccessor level, Block block, BlockPos main, boolean open) {
        placeWhole(level, block.defaultBlockState(), main, open);
    }

    // 4マスをまとめて置く(state = MAIN の形。地下への穴の上り・下りも、ここで決まる)
    public static void placeWhole(LevelAccessor level, BlockState state, BlockPos main, boolean open) {
        BlockState mainState = state.setValue(PART, ValveBoxPart.MAIN).setValue(OPEN, open);
        level.setBlock(main, mainState, Block.UPDATE_ALL);
        placeRest(level, mainState, main, open);
    }

    public boolean isDeeper() {
        return this.deeper;
    }

    // ふたを開け閉めする(4マスとも)
    public static void setOpen(Level level, BlockPos main, boolean open) {
        for (ValveBoxPart part : ValveBoxPart.values()) {
            BlockPos p = main.offset(part.dx, 0, part.dz);
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof ValveBoxBlock) {
                level.setBlock(p, s.setValue(OPEN, open), Block.UPDATE_ALL);
            }
        }
    }

    // となりの部分が欠けたら、4マスとも消える(ピストン・爆発などで、一部だけ残らないように)
    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                  LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        ValveBoxPart part = state.getValue(PART);
        int ndx = part.dx + direction.getStepX();
        int ndz = part.dz + direction.getStepZ();
        boolean shouldBePart = direction.getAxis().isHorizontal()
                && ndx >= 0 && ndx <= 1 && ndz >= 0 && ndz <= 1;
        if (shouldBePart && !(neighborState.is(this)
                && neighborState.getValue(PART) == ValveBoxPart.of(ndx, ndz))) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    // 壊れにくさは ValveBoxes.java(サバイバルでは壊せない)。クリエイティブで壊すと、4マスは updateShape で消える

    // 右クリック: ふたを開ける・閉める
    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos,
                                 Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            boolean open = !state.getValue(OPEN);
            BlockPos main = mainPos(pos, state);
            setOpen(level, main, open);
            level.playSound(null, main.getX() + 1.0D, main.getY() + 1.0D, main.getZ() + 1.0D,
                    open ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.IRON_TRAPDOOR_CLOSE,
                    SoundSource.BLOCKS, LID_VOLUME, 1.0F);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    // 開いた穴の中に、プレイヤー(またはプレイヤーが乗ったオッチン)が入ったら、移動する
    @Override
    public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        tryEnter(state, level, pos, entity, ENTER_HEIGHT);
    }

    // ボックスの上を歩いたとき(オッチンに乗っているときだけ、ふちの上からでも入れる)
    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (entity instanceof OatchiEntity) {
            tryEnter(state, level, pos, entity, RIM_ENTER_HEIGHT);
        }
        super.stepOn(level, pos, state, entity);
    }

    // 体の真ん中が穴の上にあって、足がこの高さより下なら、どうくつへ移動する
    private static void tryEnter(BlockState state, Level level, BlockPos pos, Entity entity, double enterHeight) {
        if (level.isClientSide || !state.getValue(OPEN)) {
            return;
        }
        ServerPlayer player = null;
        if (entity instanceof ServerPlayer p && !p.isPassenger()) {
            player = p;
        } else if (entity instanceof OatchiEntity && entity.getFirstPassenger() instanceof ServerPlayer p) {
            player = p;
        }
        if (player == null || player.isSpectator()) {
            return;
        }
        BlockPos main = mainPos(pos, state);
        double inner = WALL / 16.0D;
        double outer = (SIZE - WALL) / 16.0D;
        double x = entity.getX() - main.getX();
        double z = entity.getZ() - main.getZ();
        if (entity.getY() < main.getY() + enterHeight
                && x > inner && x < outer && z > inner && z < outer) {
            CaveTravel.travel(player, main, ((ValveBoxBlock) state.getBlock()).isDeeper(), state.getValue(UP));
        }
    }
}
