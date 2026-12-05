package com.pikmin.companions;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// バクダン岩(投げると、数秒後に爆発する)
public class BombRocks {
    public static final String MOD = "pikmin_companions_mod";

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MOD);
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MOD);

    public static final RegistryObject<Item> BOMB_ROCK =
            ITEMS.register("bomb_rock", () -> new BombRockItem(new Item.Properties().stacksTo(16)));

    public static final RegistryObject<EntityType<BombRockEntity>> BOMB_ROCK_ENTITY =
            ENTITY_TYPES.register("bomb_rock",
                    () -> EntityType.Builder.<BombRockEntity>of(BombRockEntity::new, MobCategory.MISC)
                            .sized(0.5F, 0.5F)
                            .clientTrackingRange(8)
                            .updateInterval(2)
                            .build(MOD + ":bomb_rock"));

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        ENTITY_TYPES.register(bus);
    }
}