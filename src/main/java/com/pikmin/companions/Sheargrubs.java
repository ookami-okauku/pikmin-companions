package com.pikmin.companions;

import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.entity.SpawnPlacementRegisterEvent;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// ウジンコ(地面から出てくる、はさみの小さな敵)の登録
public class Sheargrubs {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, PikminCompanionsMod.MODID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);

    // ウジンコ♂(当たり判定は、横0.9・高さ0.5ブロック)
    public static final RegistryObject<EntityType<SheargrubMaleEntity>> SHEARGRUB_MALE =
            ENTITY_TYPES.register("sheargrub_male", () ->
                    EntityType.Builder.<SheargrubMaleEntity>of(SheargrubMaleEntity::new, MobCategory.MONSTER)
                            .sized(0.9F, 0.5F)
                            .clientTrackingRange(8)
                            .build("sheargrub_male"));

    // ウジンコ♀(おとなしい。当たり判定は♂と同じ)
    public static final RegistryObject<EntityType<SheargrubFemaleEntity>> SHEARGRUB_FEMALE =
            ENTITY_TYPES.register("sheargrub_female", () ->
                    EntityType.Builder.<SheargrubFemaleEntity>of(SheargrubFemaleEntity::new, MobCategory.MONSTER)
                            .sized(0.9F, 0.5F)
                            .clientTrackingRange(8)
                            .build("sheargrub_female"));

    // 生のウジンコの肉: ピクミンに使うと、オニヨンの中のピクミンが増える(食べられない)
    public static final RegistryObject<Item> SHEARGRUB_MEAT =
            ITEMS.register("sheargrub_meat", () -> new MultiplyMeatItem(new Item.Properties(), () -> PikminEntity.SHEARGRUB_MEAT_AMOUNT));

    // 焼いたウジンコの肉: 食べ物(焼き豚肉と同じ回復量)。♂の肉・♀の肉のどちらを焼いてもこれになる(ユーザーの指定。
    // 前の「焼いたウジンコ♀の肉」はなくした。前のセーブのものは LegacyItemReturn でこれに置きかえる)
    public static final RegistryObject<Item> COOKED_SHEARGRUB_MEAT =
            ITEMS.register("cooked_sheargrub_meat", () -> new Item(new Item.Properties()
                    .food(new FoodProperties.Builder().nutrition(8).saturationMod(0.8F).build())));

    // 生のウジンコ♀の肉: ピクミンに使うと、オニヨンの中のピクミンが増える(食べられない)
    public static final RegistryObject<Item> SHEARGRUB_FEMALE_MEAT =
            ITEMS.register("sheargrub_female_meat", () -> new MultiplyMeatItem(new Item.Properties(), () -> PikminEntity.SHEARGRUB_FEMALE_MEAT_AMOUNT));

    // スポーンエッグ(紫と茶色)
    public static final RegistryObject<Item> SHEARGRUB_MALE_SPAWN_EGG =
            ITEMS.register("sheargrub_male_spawn_egg", () ->
                    new ForgeSpawnEggItem(SHEARGRUB_MALE, 0x7B3FA8, 0xC49A6C, new Item.Properties()));

    // ウジンコ♀のスポーンエッグ(うす紫と、クリーム色)
    public static final RegistryObject<Item> SHEARGRUB_FEMALE_SPAWN_EGG =
            ITEMS.register("sheargrub_female_spawn_egg", () ->
                    new ForgeSpawnEggItem(SHEARGRUB_FEMALE, 0xC9A0DC, 0xEAD9B5, new Item.Properties()));

    public static void register(IEventBus modEventBus) {
        ENTITY_TYPES.register(modEventBus);
        ITEMS.register(modEventBus);
        modEventBus.addListener(Sheargrubs::onAttributes);
        modEventBus.addListener(Sheargrubs::onCreativeTab);
        modEventBus.addListener(Sheargrubs::onSpawnPlacements);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(SHEARGRUB_MALE.get(), SheargrubMaleEntity.createAttributes().build());
        event.put(SHEARGRUB_FEMALE.get(), SheargrubMaleEntity.createAttributes().build()); // ♀も♂と同じ強さ
    }

    // 自然に出現するときの、ルールを登録する(明るさ・時間に関係なく、地上でも洞窟でも出る)
    private static void onSpawnPlacements(SpawnPlacementRegisterEvent event) {
        event.register(SHEARGRUB_MALE.get(),
                SpawnPlacements.Type.ON_GROUND,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                SheargrubMaleEntity::checkSpawnRules,
                SpawnPlacementRegisterEvent.Operation.REPLACE);
        event.register(SHEARGRUB_FEMALE.get(),
                SpawnPlacements.Type.ON_GROUND,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                SheargrubFemaleEntity::checkFemaleSpawnRules,
                SpawnPlacementRegisterEvent.Operation.REPLACE);
    }

    // スポーンエッグを、クリエイティブの「スポーンエッグ」タブに入れる
    private static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(SHEARGRUB_MALE_SPAWN_EGG);
            event.accept(SHEARGRUB_FEMALE_SPAWN_EGG);
        }
        if (event.getTabKey() == CreativeModeTabs.FOOD_AND_DRINKS) {
            event.accept(SHEARGRUB_MEAT);
            event.accept(COOKED_SHEARGRUB_MEAT);
            event.accept(SHEARGRUB_FEMALE_MEAT);
        }
    }
}