package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// 地上に自然に出る、シザイの塊(ピクミンを連れて右クリックすると、シザイが出る)
public class RawLumps {
    public static final String MOD = "pikmin_companions_mod";

    // ---- 出現の設定 ----
    private static final int CHECK_INTERVAL = 200;      // 何tickごとに、出すか考えるか(200 = 10秒)
    private static final int SPAWN_CHANCE = 10;         // 考えるたびに、1/N の確率で出す(大きいほど出にくい)
    private static final double MIN_DIST = 12.0D;       // プレイヤーから、これ以上離れた場所に出す
    private static final double MAX_DIST = 32.0D;       // プレイヤーから、これ以内に出す
    private static final double NEAR_RANGE = 64.0D;     // この範囲に、すでに1つあれば、出さない

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MOD);

    public static final RegistryObject<EntityType<RawLumpEntity>> RAW_LUMP =
            ENTITY_TYPES.register("raw_lump",
                    () -> EntityType.Builder.of(RawLumpEntity::new, MobCategory.MISC)
                            .sized(1.0F, 0.6F)
                            .clientTrackingRange(8)
                            .build(MOD + ":raw_lump"));

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
        bus.addListener(RawLumps::onAttributes);
        MinecraftForge.EVENT_BUS.addListener(RawLumps::onLevelTick);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(RAW_LUMP.get(), Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)
                .build());
    }

    // 昼夜に関係なく、プレイヤーの近くの地上に、ときどき出す
    private static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        if (level.dimension() != Level.OVERWORLD || level.getGameTime() % CHECK_INTERVAL != 0) {
            return;
        }

        RandomSource random = level.random;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || random.nextInt(SPAWN_CHANCE) != 0) {
                continue;
            }
            // 近くに、すでにあるなら、出さない
            if (!level.getEntitiesOfClass(RawLumpEntity.class,
                    player.getBoundingBox().inflate(NEAR_RANGE)).isEmpty()) {
                continue;
            }

            double angle = random.nextDouble() * Math.PI * 2.0D;
            double dist = MIN_DIST + random.nextDouble() * (MAX_DIST - MIN_DIST);
            int x = Mth.floor(player.getX() + Math.cos(angle) * dist);
            int z = Mth.floor(player.getZ() + Math.sin(angle) * dist);
            if (!level.hasChunkAt(new BlockPos(x, 64, z))) {
                continue;
            }

            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos pos = new BlockPos(x, y, z);
            BlockPos below = pos.below();
            if (!level.getBlockState(pos).isAir()
                    || !level.canSeeSky(pos)
                    || !level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                continue;
            }

            RawLumpEntity lump = RAW_LUMP.get().create(level);
            if (lump == null) {
                continue;
            }
            lump.moveTo(x + 0.5D, y, z + 0.5D, random.nextFloat() * 360.0F, 0.0F);
            level.addFreshEntity(lump);
        }
    }
}