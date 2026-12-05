package com.pikmin.companions;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// 野生のオニヨン(自然に生成される。壊すと、その色のオニヨンが出る)
public class WildOnions {
    public static final String MOD = "pikmin_companions_mod";

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, MOD);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, MOD);

    public static final Map<PikminColor, RegistryObject<Block>> WILD = new EnumMap<>(PikminColor.class);

    static {
        for (PikminColor color : PikminColor.values()) {
            if (color == PikminColor.GLOW) {
                continue;   // ヒカリピクミンは、オニヨンではなく、ヒカリヅカから生まれる
            }
            WILD.put(color, BLOCKS.register("wild_onion_" + color.getId(),
                    () -> new WildOnionBlock(color)));
        }
    }

    public static final RegistryObject<BlockEntityType<WildOnionBlockEntity>> WILD_BE =
            BLOCK_ENTITY_TYPES.register("wild_onion",
                    () -> BlockEntityType.Builder.of(WildOnionBlockEntity::new,
                            WILD.values().stream().map(RegistryObject::get).toArray(Block[]::new)).build(null));

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        BLOCK_ENTITY_TYPES.register(bus);
    }
}