package com.pikmin.companions;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// ダマグモインフェルノ(Groovy Long Legs)の登録。ふつうの洞窟のいちばん深い階のボス(CaveTravel.placeBoss)。ほかはスポーンエッグ
public class GroovyLongLegs {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, PikminCompanionsMod.MODID);

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);

    // 大きさ: 本体の箱は 横2 × 高さ2(GroovyLongLegsEntity.CORE_*。攻撃が当たるのは、頭と足の箱 = GroovyLongLegsPart)
    public static final RegistryObject<EntityType<GroovyLongLegsEntity>> GROOVY_LONG_LEGS =
            ENTITY_TYPES.register("groovy_long_legs",
                    () -> EntityType.Builder.of(GroovyLongLegsEntity::new, MobCategory.MONSTER)
                            .sized(GroovyLongLegsEntity.CORE_WIDTH, GroovyLongLegsEntity.CORE_HEIGHT)
                            .clientTrackingRange(10)
                            .build(PikminCompanionsMod.MODID + ":groovy_long_legs"));

    // スポーンエッグ(色: 紺色の毛糸と、水色の目)
    public static final RegistryObject<Item> GROOVY_LONG_LEGS_SPAWN_EGG =
            ITEMS.register("groovy_long_legs_spawn_egg",
                    () -> new ForgeSpawnEggItem(GROOVY_LONG_LEGS, 0x1A2346, 0x9BE1FA, new Item.Properties()));

    // 演奏の証(倒すと落とす。数は loot_tables/entities/groovy_long_legs.json)。
    // ビーグル号に渡すと、ヘッドランプの交換が増える(BeagleMerchant.Unlock.GROOVY_LONG_LEGS)
    public static final RegistryObject<Item> GROOVY_LONG_LEGS_EMBLEM =
            ITEMS.register("groovy_long_legs_emblem",
                    () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    // ヘッドランプ(頭の装備。装備するとあたりが明るく照らされる。ユーザーの指定。HeadlampItem・HeadlampLight)
    public static final RegistryObject<Item> HEADLAMP =
            ITEMS.register("headlamp",
                    () -> new HeadlampItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener(GroovyLongLegs::onAttributes);
        bus.addListener(GroovyLongLegs::onCreativeTab);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(GROOVY_LONG_LEGS.get(), GroovyLongLegsEntity.createAttributes().build());
    }

    private static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(GROOVY_LONG_LEGS_SPAWN_EGG);
        }
    }
}
