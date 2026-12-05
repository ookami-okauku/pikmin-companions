package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.SpawnPlacementRegisterEvent;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.food.FoodProperties;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// イモガエル(yellow_wollyhop)の登録。
// 自然に出る(ユーザーの指定: チャッピー・ウジンコと同じく地上と洞窟): 地上は forge/biome_modifier/add_yellow_wollyhop.json(重み20・1匹)、
// 洞窟は各 worldgen/biome の spawners(重み20・1匹。洞窟の中は CaveSpawner も同じ一覧から出す)
public class Wollyhops {

    // ★自然に出るとき、近くに別のイモガエルがいたら出さない距離(ブロック)
    private static final double SPAWN_SPACING = 64.0D;        // 地上
    private static final double CAVE_SPAWN_SPACING = 20.0D;   // 洞窟の中

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, PikminCompanionsMod.MODID);

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);

    // 大きさ: 横1.5 × 高さ1.4(モデルの体 24px・高さ 22px)
    public static final RegistryObject<EntityType<YellowWollyhopEntity>> YELLOW_WOLLYHOP =
            ENTITY_TYPES.register("yellow_wollyhop",
                    () -> EntityType.Builder.of(YellowWollyhopEntity::new, MobCategory.MONSTER)
                            .sized(1.5F, 1.4F)
                            .clientTrackingRange(10)
                            .build(PikminCompanionsMod.MODID + ":yellow_wollyhop"));

    // スポーンエッグ(色: 体の黄色と、背中の緑)
    // 生のイモガエルの肉: 連れ歩き中のピクミンに使うと1匹増える(食べられない)。イモガエルが3〜5個落とす(loot_tables/entities/yellow_wollyhop.json)
    public static final RegistryObject<Item> YELLOW_WOLLYHOP_MEAT =
            ITEMS.register("yellow_wollyhop_meat", () -> new MultiplyMeatItem(new Item.Properties(), () -> PikminEntity.WOLLYHOP_MEAT_AMOUNT));

    // 焼いたイモガエルの肉: 食べ物(焼いたウジンコの肉と同じ回復量。絵は焼いた足だけ。ユーザーの指定: 足が食べられるので)
    public static final RegistryObject<Item> COOKED_YELLOW_WOLLYHOP_MEAT =
            ITEMS.register("cooked_yellow_wollyhop_meat", () -> new Item(new Item.Properties()
                    .food(new FoodProperties.Builder().nutrition(8).saturationMod(0.8F).meat().build())));

    public static final RegistryObject<Item> YELLOW_WOLLYHOP_SPAWN_EGG =
            ITEMS.register("yellow_wollyhop_spawn_egg",
                    () -> new ForgeSpawnEggItem(YELLOW_WOLLYHOP, 0xF4C030, 0x5C9E30, new Item.Properties()));

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener(Wollyhops::onAttributes);
        bus.addListener(Wollyhops::onCreativeTab);
        bus.addListener(Wollyhops::onSpawnPlacements);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(YELLOW_WOLLYHOP.get(), YellowWollyhopEntity.createAttributes().build());
    }

    // 出現できる場所の条件: 昼夜・明るさは問わない。足元が立てるブロックならよい(ピースフルでは出ない)
    private static void onSpawnPlacements(SpawnPlacementRegisterEvent event) {
        event.register(YELLOW_WOLLYHOP.get(), SpawnPlacements.Type.ON_GROUND,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Wollyhops::checkSpawnRules,
                SpawnPlacementRegisterEvent.Operation.OR);
    }

    private static boolean checkSpawnRules(EntityType<YellowWollyhopEntity> type, ServerLevelAccessor level,
                                           MobSpawnType reason, BlockPos pos, RandomSource random) {
        if (level.getDifficulty() == Difficulty.PEACEFUL
                || !Mob.checkMobSpawnRules(type, level, reason, pos, random)) {
            return false;
        }
        if (reason == MobSpawnType.NATURAL) {
            double spacing = CaveTravel.isCave(level.getLevel()) ? CAVE_SPAWN_SPACING : SPAWN_SPACING;
            if (!level.getEntitiesOfClass(YellowWollyhopEntity.class, new AABB(pos).inflate(spacing)).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(YELLOW_WOLLYHOP_SPAWN_EGG);
        }
        if (event.getTabKey() == CreativeModeTabs.FOOD_AND_DRINKS) {
            event.accept(YELLOW_WOLLYHOP_MEAT);
            event.accept(COOKED_YELLOW_WOLLYHOP_MEAT);
        }
    }
}
