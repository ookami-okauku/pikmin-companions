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
import net.minecraft.world.level.LightLayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// 地下に自然に出る、大地のエキスの卵
public class NectarEggs {
    public static final String MOD = "pikmin_companions_mod";

    // ---- 出現の設定(数字を変えると、出やすさが変わる) ----
    private static final int CHECK_INTERVAL = 100;      // 何tickごとに、出すか考えるか(100 = 5秒)
    private static final int SPAWN_CHANCE = 3;          // 考えるたびに、1/N の確率で出す(大きいほど出にくい)
    private static final int TRIES = 10;                // 1回の「出す」で、場所を探す回数
    private static final double MIN_DIST = 10.0D;       // プレイヤーから、これ以上離れた場所に出す
    private static final double MAX_DIST = 32.0D;       // プレイヤーから、これ以内に出す
    private static final double NEAR_RANGE = 48.0D;     // この範囲に、MAX_NEAR 個あれば、出さない
    private static final int MAX_NEAR = 3;
    private static final int MAX_BLOCK_LIGHT = 7;       // 明るい場所(松明の近くなど)には、出さない

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MOD);

    public static final RegistryObject<EntityType<NectarEggEntity>> NECTAR_EGG =
            ENTITY_TYPES.register("nectar_egg",
                    () -> EntityType.Builder.of(NectarEggEntity::new, MobCategory.MISC)
                            .sized(0.85F, 1.0F)
                            .clientTrackingRange(8)
                            .build(MOD + ":nectar_egg"));

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
        bus.addListener(NectarEggs::onAttributes);
        MinecraftForge.EVENT_BUS.addListener(NectarEggs::onLevelTick);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(NECTAR_EGG.get(), Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)
                .build());
    }

    // プレイヤーの近くの地下に、ときどき出す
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
            // 近くに、すでに多くあるなら、出さない
            if (level.getEntitiesOfClass(NectarEggEntity.class,
                    player.getBoundingBox().inflate(NEAR_RANGE)).size() >= MAX_NEAR) {
                continue;
            }
            for (int i = 0; i < TRIES; i++) {
                if (trySpawn(level, player, random)) {
                    break;
                }
            }
        }
    }

    // プレイヤーの周りの、暗い地下の地面に、1個出してみる(出せたら true)
    private static boolean trySpawn(ServerLevel level, ServerPlayer player, RandomSource random) {
        double angle = random.nextDouble() * Math.PI * 2.0D;
        double dist = MIN_DIST + random.nextDouble() * (MAX_DIST - MIN_DIST);
        int x = Mth.floor(player.getX() + Math.cos(angle) * dist);
        int z = Mth.floor(player.getZ() + Math.sin(angle) * dist);
        int y = player.getBlockY() + random.nextInt(25) - 16;   // プレイヤーの、下16〜上8ブロック
        if (y <= level.getMinBuildHeight() + 1) {
            return false;
        }

        BlockPos pos = new BlockPos(x, y, z);
        if (!level.hasChunkAt(pos)) {
            return false;
        }
        BlockPos below = pos.below();
        if (!level.getBlockState(pos).isAir()
                || !level.getBlockState(pos.above()).isAir()
                || !level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
            return false;
        }
        // 地下の、暗い場所だけ(空が見えない・空の光が届かない・明かりが弱い)
        if (level.canSeeSky(pos)
                || level.getBrightness(LightLayer.SKY, pos) > 0
                || level.getBrightness(LightLayer.BLOCK, pos) > MAX_BLOCK_LIGHT) {
            return false;
        }

        NectarEggEntity egg = NECTAR_EGG.get().create(level);
        if (egg == null) {
            return false;
        }
        egg.moveTo(x + 0.5D, y, z + 0.5D, random.nextFloat() * 360.0F, 0.0F);
        if (!level.noCollision(egg)) {
            return false;
        }
        level.addFreshEntity(egg);
        return true;
    }
}