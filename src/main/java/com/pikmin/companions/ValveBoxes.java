package com.pikmin.companions;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.BlockStateConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// 仕切弁ボックス(どうくつの世界への入口)の登録
public class ValveBoxes {

    // ★こわれにくさ(-1 = 岩盤と同じで、サバイバルでは壊せない。クリエイティブでは壊せる)と、
    // 爆発への強さ(岩盤と同じ。爆発でも壊れない)
    private static final float HARDNESS = -1.0F;
    private static final float BLAST_RESISTANCE = 3600000.0F;

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, PikminCompanionsMod.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, PikminCompanionsMod.MODID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);
    public static final DeferredRegister<Feature<?>> FEATURES =
            DeferredRegister.create(ForgeRegistries.FEATURES, PikminCompanionsMod.MODID);

    public static final RegistryObject<Block> VALVE_BOX =
            BLOCKS.register("valve_box", () -> new ValveBoxBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(HARDNESS, BLAST_RESISTANCE)
                    .sound(SoundType.METAL)
                    .pushReaction(PushReaction.BLOCK)   // ピストンでも動かない・壊れない
                    .noOcclusion()));

    public static final RegistryObject<BlockEntityType<ValveBoxBlockEntity>> VALVE_BOX_BE =
            BLOCK_ENTITY_TYPES.register("valve_box",
                    () -> BlockEntityType.Builder.of(ValveBoxBlockEntity::new, VALVE_BOX.get()).build(null));

    public static final RegistryObject<Item> VALVE_BOX_ITEM =
            ITEMS.register("valve_box", () -> new BlockItem(VALVE_BOX.get(), new Item.Properties()));

    // 地下への穴(どうくつの中の、下の階への入口。仕切弁ボックスと同じしくみで、入ると下の階へ行く)
    public static final RegistryObject<Block> CAVE_HOLE =
            BLOCKS.register("cave_hole", () -> new ValveBoxBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(HARDNESS, BLAST_RESISTANCE)
                    .sound(SoundType.METAL)
                    .pushReaction(PushReaction.BLOCK)
                    .noOcclusion(), true));

    public static final RegistryObject<BlockEntityType<ValveBoxBlockEntity>> CAVE_HOLE_BE =
            BLOCK_ENTITY_TYPES.register("cave_hole",
                    () -> BlockEntityType.Builder.of(ValveBoxBlockEntity::new, CAVE_HOLE.get()).build(null));

    public static final RegistryObject<Item> CAVE_HOLE_ITEM =
            ITEMS.register("cave_hole", () -> new BlockItem(CAVE_HOLE.get(), new Item.Properties()));

    // 世界に自然にできる仕切弁ボックス
    public static final RegistryObject<Feature<NoneFeatureConfiguration>> VALVE_BOX_FEATURE =
            FEATURES.register("valve_box", () -> new ValveBoxFeature(NoneFeatureConfiguration.CODEC));

    // 自然の洞窟の、ボスと戦う広場(床のブロックは、洞窟ごとの configured_feature/cave_arena/ の state)
    public static final RegistryObject<Feature<BlockStateConfiguration>> CAVE_ARENA_FEATURE =
            FEATURES.register("cave_arena", () -> new CaveArenaFeature(BlockStateConfiguration.CODEC));

    // どうくつの端を石で埋める(行き止まりにする)
    public static final RegistryObject<Feature<NoneFeatureConfiguration>> CAVE_BOUNDARY_FEATURE =
            FEATURES.register("cave_boundary", () -> new CaveBoundaryFeature(NoneFeatureConfiguration.CODEC));

    // 人工の洞窟の、部屋と廊下(洞窟の種類ごと)
    public static final RegistryObject<Feature<NoneFeatureConfiguration>> CONCRETE_CAVE_ROOMS =
            FEATURES.register("concrete_cave_rooms",
                    () -> new ArtificialCaveFeature(NoneFeatureConfiguration.CODEC, ArtificialTheme.CONCRETE));
    public static final RegistryObject<Feature<NoneFeatureConfiguration>> TILE_CAVE_ROOMS =
            FEATURES.register("tile_cave_rooms",
                    () -> new ArtificialCaveFeature(NoneFeatureConfiguration.CODEC, ArtificialTheme.TILE));
    public static final RegistryObject<Feature<NoneFeatureConfiguration>> INDUSTRIAL_CAVE_ROOMS =
            FEATURES.register("industrial_cave_rooms",
                    () -> new ArtificialCaveFeature(NoneFeatureConfiguration.CODEC, ArtificialTheme.INDUSTRIAL));
    public static final RegistryObject<Feature<NoneFeatureConfiguration>> TOY_CAVE_ROOMS =
            FEATURES.register("toy_cave_rooms",
                    () -> new ArtificialCaveFeature(NoneFeatureConfiguration.CODEC, ArtificialTheme.TOY));

    // 飾りの置き方の条件: ボスと戦う広場の中には置かない(NotInCaveArenaFilter)
    public static final DeferredRegister<PlacementModifierType<?>> PLACEMENT_MODIFIERS =
            DeferredRegister.create(Registries.PLACEMENT_MODIFIER_TYPE, PikminCompanionsMod.MODID);
    public static final RegistryObject<PlacementModifierType<NotInCaveArenaFilter>> NOT_IN_CAVE_ARENA =
            PLACEMENT_MODIFIERS.register("not_in_cave_arena", () -> () -> NotInCaveArenaFilter.CODEC);
    // 地上の野生のオニヨン: 近くに2つできないように、ます目に1つ(OnionGridPlacement)。色はバイオームで決める
    public static final RegistryObject<PlacementModifierType<OnionGridPlacement>> ONION_GRID =
            PLACEMENT_MODIFIERS.register("onion_grid", () -> () -> OnionGridPlacement.CODEC);
    public static final RegistryObject<Feature<NoneFeatureConfiguration>> SURFACE_WILD_ONION =
            FEATURES.register("surface_wild_onion", () -> new SurfaceWildOnionFeature(NoneFeatureConfiguration.CODEC));
    // 地下の野生のオニヨン(紫・白): チャンクに多くて1つ(UndergroundWildOnionFeature)
    public static final RegistryObject<Feature<UndergroundWildOnionFeature.Config>> UNDERGROUND_WILD_ONION =
            FEATURES.register("underground_wild_onion",
                    () -> new UndergroundWildOnionFeature(UndergroundWildOnionFeature.Config.CODEC));

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        BLOCK_ENTITY_TYPES.register(bus);
        ITEMS.register(bus);
        FEATURES.register(bus);
        PLACEMENT_MODIFIERS.register(bus);
    }
}
