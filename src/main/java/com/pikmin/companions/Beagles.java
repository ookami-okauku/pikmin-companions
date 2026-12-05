package com.pikmin.companions;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// ビーグル号(ピクミン関連のアイテムと交換できる。オッチンを出せる)
public class Beagles {
    public static final String MOD = "pikmin_companions_mod";

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, MOD);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MOD);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, MOD);

    public static final RegistryObject<Block> SS_BEAGLE =
            BLOCKS.register("ss_beagle", SsBeagleBlock::new);

    public static final RegistryObject<Item> SS_BEAGLE_ITEM =
            ITEMS.register("ss_beagle", () -> new BlockItem(SS_BEAGLE.get(), new Item.Properties()));

    // 資材(ビーグル号で、アイテムと交換する)
    public static final RegistryObject<Item> RAW_MATERIAL =
            ITEMS.register("raw_material", () -> new Item(new Item.Properties()));

    public static final RegistryObject<BlockEntityType<SsBeagleBlockEntity>> SS_BEAGLE_BE =
            BLOCK_ENTITY_TYPES.register("ss_beagle",
                    () -> BlockEntityType.Builder.of(SsBeagleBlockEntity::new, SS_BEAGLE.get()).build(null));

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITY_TYPES.register(bus);
    }
}