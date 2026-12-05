package com.pikmin.companions;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// 洞窟のギミック「火を吹く穴」「毒を吹き出す穴」の登録(HazardVentEntity)。テスト用にスポーンエッグもある
public class HazardVents {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, PikminCompanionsMod.MODID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);

    public static final Map<HazardVentEntity.Kind, RegistryObject<EntityType<HazardVentEntity>>> VENTS =
            new EnumMap<>(HazardVentEntity.Kind.class);
    public static final Map<HazardVentEntity.Kind, RegistryObject<Item>> SPAWN_EGGS =
            new EnumMap<>(HazardVentEntity.Kind.class);

    // ★スポーンエッグの色(地の色・点の色)
    private static final int[][] EGG_COLORS = {
            {0x402018, 0xF08020},   // 火
            {0x302838, 0x90C030}};  // 毒

    static {
        for (HazardVentEntity.Kind kind : HazardVentEntity.Kind.values()) {
            RegistryObject<EntityType<HazardVentEntity>> type = ENTITY_TYPES.register(kind.id,
                    () -> EntityType.Builder.<HazardVentEntity>of(
                                    (t, level) -> new HazardVentEntity(t, level, kind), MobCategory.MISC)
                            .sized(HazardVentEntity.VENT_WIDTH, HazardVentEntity.VENT_HEIGHT)
                            .fireImmune()
                            .clientTrackingRange(8)
                            .build(PikminCompanionsMod.MODID + ":" + kind.id));
            VENTS.put(kind, type);
            int[] c = EGG_COLORS[kind.ordinal()];
            SPAWN_EGGS.put(kind, ITEMS.register(kind.id + "_spawn_egg",
                    () -> new ForgeSpawnEggItem(type, c[0], c[1], new Item.Properties())));
        }
    }

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener(HazardVents::onAttributes);
        bus.addListener(HazardVents::onCreativeTab);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        for (HazardVentEntity.Kind kind : HazardVentEntity.Kind.values()) {
            event.put(VENTS.get(kind).get(), HazardVentEntity.createAttributes(kind).build());
        }
    }

    private static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            for (RegistryObject<Item> egg : SPAWN_EGGS.values()) {
                event.accept(egg);
            }
        }
    }
}
