package com.pikmin.companions;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// ペレット草の登録(アイテムは、ありません)
public class PelletPosies {

    // ペレットの色が変わっていく順番(色の番号 0〜7)
    public static final PikminColor[] COLORS = {
            PikminColor.RED, PikminColor.BLUE, PikminColor.YELLOW, PikminColor.PURPLE,
            PikminColor.WHITE, PikminColor.ICE, PikminColor.ROCK, PikminColor.WING
    };

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, PikminCompanionsMod.MODID);

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, PikminCompanionsMod.MODID);

    public static final RegistryObject<Block> PELLET_POSY =
            BLOCKS.register("pellet_posy",
                    () -> new PelletPosyBlock(
                            BlockBehaviour.Properties.of()
                                    .mapColor(MapColor.PLANT)
                                    .noCollission()
                                    .noOcclusion()
                                    .instabreak()                 // 一瞬で壊れる
                                    .sound(SoundType.GRASS)
                                    .pushReaction(PushReaction.DESTROY)
                                    .noLootTable()));             // 壊しても、何も落とさない

    public static final RegistryObject<BlockEntityType<PelletPosyBlockEntity>> PELLET_POSY_BE =
            BLOCK_ENTITY_TYPES.register("pellet_posy",
                    () -> BlockEntityType.Builder.of(PelletPosyBlockEntity::new, PELLET_POSY.get()).build(null));

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        BLOCK_ENTITY_TYPES.register(bus);
    }
}