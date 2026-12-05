package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.item.Item;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.SpawnPlacementRegisterEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;


// チャッピーの登録(大きさ・ステータス・スポーンエッグ・出現の条件)
public class Bulborbs {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, PikminCompanionsMod.MODID);

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);

    // 自然に出るとき、この範囲(ブロック)に別のチャッピーがいたら、出さない(出すぎを防ぐ)
    private static final double SPAWN_SPACING = 96.0D;
    // ★どうくつの中では、この範囲(ブロック)にする(どうくつは狭いので、96だと数匹しか出ない)
    private static final double CAVE_SPAWN_SPACING = 20.0D;

    // 当たり判定: 横2.0 × 縦2.4 ブロック
    public static final RegistryObject<EntityType<BulborbEntity>> BULBORB =
            ENTITY_TYPES.register("bulborb",
                    () -> EntityType.Builder.of(BulborbEntity::new, MobCategory.MONSTER)
                            .sized(2.0F, 2.4F)
                            .clientTrackingRange(10)
                            .build(PikminCompanionsMod.MODID + ":bulborb"));

    // オレンジのチャッピー: 見た目(モデル・アニメ・絵)以外は、赤いチャッピーと同じ(同じ BulborbEntity を使う)。
    // 落とすもの(肉)も同じ(loot_tables/entities/orange_bulborb.json)
    public static final RegistryObject<EntityType<BulborbEntity>> ORANGE_BULBORB =
            ENTITY_TYPES.register("orange_bulborb",
                    () -> EntityType.Builder.of(BulborbEntity::new, MobCategory.MONSTER)
                            .sized(2.0F, 2.4F)
                            .clientTrackingRange(10)
                            .build(PikminCompanionsMod.MODID + ":orange_bulborb"));

    // 生のチャッピー肉: ピクミンに使うと、オニヨンの中のピクミンが増える(食べられない)
    public static final RegistryObject<Item> BULBORB_MEAT =
            ITEMS.register("bulborb_meat", () -> new MultiplyMeatItem(new Item.Properties(), () -> PikminEntity.MEAT_AMOUNT));

    // 生のテンテンチャッピー肉(テンテンチャッピーが落とす): チャッピーの肉と同じ(ピクミンに使うと増える・食べられない)。
    // 焼くと、焼いたチャッピーの肉になる(ユーザーの指定)
    public static final RegistryObject<Item> ORANGE_BULBORB_MEAT =
            ITEMS.register("orange_bulborb_meat", () -> new MultiplyMeatItem(new Item.Properties(), () -> PikminEntity.MEAT_AMOUNT));

    // 焼いたチャッピー肉: 食べ物(ステーキと同じ回復量)
    public static final RegistryObject<Item> COOKED_BULBORB_MEAT =
            ITEMS.register("cooked_bulborb_meat", () -> new Item(new Item.Properties()
                    .food(new FoodProperties.Builder().nutrition(8).saturationMod(0.8F).build())));

    // スポーンエッグ(色: 体の赤と、模様の白)
    public static final RegistryObject<Item> BULBORB_SPAWN_EGG =
            ITEMS.register("bulborb_spawn_egg",
                    () -> new ForgeSpawnEggItem(BULBORB, 0xE02020, 0xF5F5F5, new Item.Properties()));

    // オレンジのチャッピーのスポーンエッグ(色: 体のオレンジと、模様の白)
    public static final RegistryObject<Item> ORANGE_BULBORB_SPAWN_EGG =
            ITEMS.register("orange_bulborb_spawn_egg",
                    () -> new ForgeSpawnEggItem(ORANGE_BULBORB, 0xF08020, 0xF5F5F5, new Item.Properties()));

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener(Bulborbs::onAttributes);
        bus.addListener(Bulborbs::onSpawnPlacements);
        bus.addListener(Bulborbs::onCreativeTab);
    }

    // スポーンエッグを、クリエイティブの「スポーンエッグ」のタブに入れる
    private static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(BULBORB_SPAWN_EGG);
            event.accept(ORANGE_BULBORB_SPAWN_EGG);
        }
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(BULBORB.get(), BulborbEntity.createAttributes().build());
        event.put(ORANGE_BULBORB.get(), BulborbEntity.createAttributes().build());
    }

    // 出現できる場所の条件: 昼夜・明るさは問わない。足元が、立てるブロックならよい(ピースフルでは出ない)
    private static void onSpawnPlacements(SpawnPlacementRegisterEvent event) {
        event.register(BULBORB.get(), SpawnPlacements.Type.ON_GROUND,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Bulborbs::checkSpawnRules,
                SpawnPlacementRegisterEvent.Operation.OR);
        event.register(ORANGE_BULBORB.get(), SpawnPlacements.Type.ON_GROUND,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Bulborbs::checkSpawnRules,
                SpawnPlacementRegisterEvent.Operation.OR);
    }

    private static boolean checkSpawnRules(EntityType<BulborbEntity> type, ServerLevelAccessor level,
                                           MobSpawnType reason, BlockPos pos, RandomSource random) {
        if (level.getDifficulty() == Difficulty.PEACEFUL
                || !Mob.checkMobSpawnRules(type, level, reason, pos, random)) {
            return false;
        }
        // 自然に出るときは、近くに別のチャッピーがいたら、出さない
        if (reason == MobSpawnType.NATURAL) {
            double spacing = CaveTravel.isCave(level.getLevel()) ? CAVE_SPAWN_SPACING : SPAWN_SPACING;
            AABB box = new AABB(pos).inflate(spacing);
            if (!level.getEntitiesOfClass(BulborbEntity.class, box).isEmpty()) {
                return false;
            }
        }
        return true;
    }
}