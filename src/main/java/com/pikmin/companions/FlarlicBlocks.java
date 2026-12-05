package com.pikmin.companions;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// 世界に生えるガーリップ(自然に生成される。壊すと、ガーリップのアイテムが出る)
public class FlarlicBlocks {
    public static final String MOD = "pikmin_companions_mod";

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, MOD);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, MOD);

    public static final RegistryObject<Block> FLARLIC =
            BLOCKS.register("flarlic", FlarlicBlock::new);

    public static final RegistryObject<BlockEntityType<FlarlicBlockEntity>> FLARLIC_BE =
            BLOCK_ENTITY_TYPES.register("flarlic",
                    () -> BlockEntityType.Builder.of(FlarlicBlockEntity::new, FLARLIC.get()).build(null));

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        BLOCK_ENTITY_TYPES.register(bus);
    }
}