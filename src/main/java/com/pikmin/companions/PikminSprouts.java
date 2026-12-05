package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// ピクミンの芽(ユーザーの指定): 連れ歩きの上限に空きがあるときに、ペレット・肉などで増やすと、
// 空きの数だけ芽がオニヨンから吹き出して地面に埋まる(あまりはオニヨンの中へ)。持ち主が右クリックで引き抜く。
// 芽は「外に出ているピクミン」に数える(OnionActions.countFollowingByColor)
public final class PikminSprouts {

    public static final String MOD = PikminCompanionsMod.MODID;

    // ★オニヨンの、芽が吹き出す高さ(土台からのブロック数。てっぺんの少し上)・ヒカリヅカの高さ
    private static final double ONION_TOP_HEIGHT = 3.2D;
    private static final double MOUND_TOP_HEIGHT = 1.1D;
    // ★落ちる場所の候補: オニヨンの真ん中から1マス〜この距離のマス(2.3 = となりの8マス + その外の十字ぞいの12マス)。
    // オニヨンのまわり1ブロックくらい(ユーザーの指定)
    private static final double SPOT_RANGE_MAX = 2.3D;
    // ★落ちる場所のばらつき(マスの真ん中から ± ブロック)
    private static final double SPOT_JITTER = 0.2D;
    // ★地面を探す高さ: 土台より上 CLEAR_UP マスから、下 SCAN_DOWN マスまで。
    // 土台より上(1マス目から CLEAR_UP まで)は芽が飛ぶ所なので、ブロックがあればそのマスはだめ(壁・天井)。
    // 地面は土台と同じ高さのブロック(段差1)から下 SCAN_DOWN まで
    private static final int CLEAR_UP = 5;
    private static final int SCAN_DOWN = 3;
    // ★オニヨンを置くのに必要な、芽が埋まれる場所の数(候補は20マス。これより少ないと置けない)。
    // 10 = 幅3の通路・壁ぎわは置ける、幅2の通路・すみっこは置けない
    public static final int MIN_SPROUT_SPOTS = 10;
    // ★芽を出す位置: てっぺんの真ん中からの横の距離(オニヨンの上に乗らないように、ふちの外から出す)
    private static final double START_OFFSET = 1.1D;
    // ★吹き出す上向きの勢い(0.45 = てっぺんから約2.5ブロック上がる)。落ちる速さは PikminSproutEntity.FALL_SPEED_MAX
    private static final double LAUNCH_UP = 0.45D;
    // 落ちるまでの時間の計算の上限(tick)
    private static final int MAX_FLIGHT_TICKS = 400;

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MOD);
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, MOD);

    // ★芽の当たり判定(横・高さ)。埋まったあとは、地面の上に出ている葉っぱのあたり
    public static final RegistryObject<EntityType<PikminSproutEntity>> SPROUT =
            ENTITY_TYPES.register("pikmin_sprout",
                    () -> EntityType.Builder.<PikminSproutEntity>of(PikminSproutEntity::new, MobCategory.MISC)
                            .sized(0.4F, 0.4F)
                            .clientTrackingRange(8)
                            .updateInterval(2)
                            .build(MOD + ":pikmin_sprout"));

    // 引き抜く音(sounds/pikmin_sprout/pluck.ogg、FFmpeg で合成)
    public static final RegistryObject<SoundEvent> PLUCK = SOUNDS.register("pikmin_sprout_pluck",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(MOD, "pikmin_sprout_pluck")));

    private PikminSprouts() {
    }

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
        SOUNDS.register(bus);
    }

    // オニヨン(ヒカリヅカ)から、芽を count 個吹き出す。吹き出せた数を返す(落ちられる場所がなければ 0)
    public static int launch(ServerLevel level, ServerPlayer owner, BlockPos onionPos, PikminColor color, int count) {
        if (count <= 0) {
            return 0;
        }
        List<Vec3> spots = landingSpots(level, onionPos);
        if (spots.isEmpty()) {
            return 0;
        }
        boolean mound = level.getBlockState(onionPos).is(PikminOnions.LUMIKNOLL.get());
        double y = onionPos.getY() + (mound ? MOUND_TOP_HEIGHT : ONION_TOP_HEIGHT);
        double cx = onionPos.getX() + 0.5D;
        double cz = onionPos.getZ() + 0.5D;
        int launched = 0;
        for (int i = 0; i < count; i++) {
            PikminSproutEntity sprout = SPROUT.get().create(level);
            if (sprout == null) {
                continue;
            }
            sprout.setup(owner.getUUID(), color);
            // 落ちる場所: 芽が埋まれるマスの1つ(少しばらつかせる)
            Vec3 spot = spots.get(level.random.nextInt(spots.size()));
            double tx = spot.x + (level.random.nextDouble() * 2.0D - 1.0D) * SPOT_JITTER;
            double tz = spot.z + (level.random.nextDouble() * 2.0D - 1.0D) * SPOT_JITTER;
            double angle = Math.atan2(tz - cz, tx - cx);
            // てっぺんのふちから出す(真ん中から出すと、落ちるときにオニヨンの上に乗ってしまう)
            double x = cx + Math.cos(angle) * START_OFFSET;
            double z = cz + Math.sin(angle) * START_OFFSET;
            sprout.moveTo(x, y, z, level.random.nextFloat() * 360.0F, 0.0F);
            // ふさがっていたら、少しずつ上へ
            for (int up = 0; up < 8 && !level.noCollision(sprout); up++) {
                sprout.setPos(x, sprout.getY() + 0.25D, z);
            }
            // 落ちる場所の高さに着くまでの時間で、残りの横の距離を割った速さ
            int ticks = flightTicks(sprout.getY(), spot.y);
            sprout.setDeltaMovement((tx - x) / ticks, LAUNCH_UP, (tz - z) / ticks);
            level.addFreshEntity(sprout);
            launched++;
        }
        if (launched > 0) {
            level.sendParticles(ParticleTypes.POOF, cx, y, cz, 6, 0.2D, 0.1D, 0.2D, 0.03D);
            level.playSound(null, cx, y, cz, SoundEvents.SLIME_JUMP, SoundSource.NEUTRAL, 0.8F, 1.3F);
        }
        return launched;
    }

    // オニヨンを置ける(まわりに芽が埋まれる場所が MIN_SPROUT_SPOTS 以上ある)か。OnionBlockItem.place から
    public static boolean hasRoomForSprouts(Level level, BlockPos onionPos) {
        return landingSpots(level, onionPos).size() >= MIN_SPROUT_SPOTS;
    }

    // オニヨンのまわり(真ん中から 1〜SPOT_RANGE_MAX のマス)で、芽が埋まれる場所(マスの真ん中・地面の上の高さ)。
    // 上(土台 + CLEAR_UP)から下(土台 − SCAN_DOWN)へ見て、最初に当たり判定のあるブロックが地面。
    // 土台より上にブロックがある(壁・低い天井)、地面が オニヨン・ヒカリヅカ・フェンス・塀・フェンスゲート、
    // 途中に水・溶岩がある、地面がない、ならだめ
    public static List<Vec3> landingSpots(Level level, BlockPos onionPos) {
        List<Vec3> spots = new ArrayList<>();
        int r = (int) Math.ceil(SPOT_RANGE_MAX);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist < 1.0D || dist > SPOT_RANGE_MAX) {
                    continue;
                }
                for (int dy = CLEAR_UP; dy >= -SCAN_DOWN; dy--) {
                    BlockPos pos = onionPos.offset(dx, dy, dz);
                    BlockState state = level.getBlockState(pos);
                    if (!state.getFluidState().isEmpty()) {
                        break;   // 水・溶岩
                    }
                    VoxelShape shape = state.getCollisionShape(level, pos);
                    if (shape.isEmpty()) {
                        continue;
                    }
                    if (dy > 0) {
                        break;   // 芽が飛ぶ所がふさがっている(壁・天井)
                    }
                    if (!isUnplantable(state) && shape.max(Direction.Axis.Y) <= 1.0D) {
                        spots.add(new Vec3(pos.getX() + 0.5D, pos.getY() + shape.max(Direction.Axis.Y), pos.getZ() + 0.5D));
                    }
                    break;
                }
            }
        }
        return spots;
    }

    // 芽が埋まってはいけないブロック(PikminSproutEntity と同じ)
    public static boolean isUnplantable(BlockState state) {
        return state.is(PikminOnions.ONION.get()) || state.is(PikminOnions.LUMIKNOLL.get())
                || state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS) || state.is(BlockTags.FENCE_GATES);
    }

    // 高さ startY から LAUNCH_UP で飛んで、groundY に落ちるまでの tick 数(PikminSproutEntity.tickFlying と同じ計算)
    private static int flightTicks(double startY, double groundY) {
        double y = startY;
        double vy = LAUNCH_UP;
        int ticks = 0;
        while (ticks < MAX_FLIGHT_TICKS) {
            vy = Math.max(vy - PikminSproutEntity.GRAVITY, -PikminSproutEntity.FALL_SPEED_MAX);
            y += vy;
            ticks++;
            if (vy < 0.0D && y <= groundY) {
                break;
            }
        }
        return Math.max(ticks, 1);
    }

    // 持ち主が抜けたとき(OwnerLeaveReturn から): 読みこまれている芽をオニヨンへ戻す
    public static void returnAll(MinecraftServer server, UUID owner) {
        List<PikminSproutEntity> list = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            list.addAll(level.getEntities(EntityTypeTest.forClass(PikminSproutEntity.class),
                    s -> s.isAlive() && owner.equals(s.getOwnerId())));
        }
        for (PikminSproutEntity sprout : list) {
            sprout.returnToOnion();
        }
    }
}
