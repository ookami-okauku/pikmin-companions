package com.pikmin.companions;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;

import net.minecraft.world.level.material.PushReaction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.ForgeSpawnEggItem;

// オニヨンに関する登録(ブロック・アイテム・ブロックエンティティ)
public class PikminOnions {

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, PikminCompanionsMod.MODID);

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, PikminCompanionsMod.MODID);

    // オニヨンのブロック(全色共通)
    public static final RegistryObject<Block> ONION =
            BLOCKS.register("onion",
                    () -> new OnionBlock(
                            BlockBehaviour.Properties.of()
                                    .mapColor(MapColor.SNOW)
                                    .strength(0.5F, 3.0F)   // 壊しやすさ(小さいほど速く壊れる)・爆発への強さ
                                    .sound(SoundType.STONE)
                                    .noOcclusion()
                                    .pushReaction(PushReaction.BLOCK)));   // ★追加: ピストンで押せない

    // オニヨンのアイテム(使える色はNBTで決まる)
    public static final RegistryObject<Item> ONION_ITEM =
            ITEMS.register("onion",
                    () -> new OnionBlockItem(ONION.get(), new Item.Properties()));

    // 帰還の鐘(使うと、すべてのピクミンがオニヨンに戻る)
    public static final RegistryObject<Item> HOMESICK_SIGNAL =
            ITEMS.register("homesick_signal",
                    () -> new PikminReturnItem(new Item.Properties().stacksTo(1)));

    // トツゲキ笛(選んでいる色のピクミンが、照準の向きに突進する)
    public static final RegistryObject<Item> CHARGING_HORN =
            ITEMS.register("charging_horn",
                    () -> new PikminChargeItem(new Item.Properties().stacksTo(1)));

    // ヒカリヅカ(ヒカリピクミンを出し入れする、地面に置く小山)
    public static final RegistryObject<Block> LUMIKNOLL =
            BLOCKS.register("lumiknoll",
                    () -> new LumiknollBlock(
                            BlockBehaviour.Properties.of()
                                    .mapColor(MapColor.DIRT)
                                    .strength(0.5F, 3.0F)
                                    .sound(SoundType.ROOTED_DIRT)
                                    .noOcclusion()
                                    // 光っているときだけ、小さい照明になる
                                    .lightLevel(state -> state.getValue(LumiknollBlock.LIT)
                                            ? LumiknollBlock.LIGHT_LEVEL : 0)
                                    .pushReaction(PushReaction.DESTROY)));

    public static final RegistryObject<Item> LUMIKNOLL_ITEM =
            ITEMS.register("lumiknoll",
                    () -> new BlockItem(LUMIKNOLL.get(), new Item.Properties()));

    // 大地のエキス(近くのピクミン10匹を、花にする)
    public static final RegistryObject<Item> NECTAR =
            ITEMS.register("nectar",
                    () -> new NectarItem(new Item.Properties()));

    // ゲキカラスプレー(10秒間、ピクミンとオッチンが強くなる。花にもなる)
    public static final RegistryObject<Item> SPICY_SPRAY =
            ITEMS.register("ultra_spicy_spray_nectar",
                    () -> new SpicySprayItem(new Item.Properties()));

    // ガーリップ(オニヨンに使うと、連れ歩ける数の上限が5増える)
    public static final RegistryObject<Item> FLARLIC =
            ITEMS.register("flarlic",
                    () -> new FlarlicItem(new Item.Properties()));

    // ブロックエンティティの種類
    public static final RegistryObject<BlockEntityType<OnionBlockEntity>> ONION_BLOCK_ENTITY =
            BLOCK_ENTITY_TYPES.register("onion",
                    () -> BlockEntityType.Builder.of(OnionBlockEntity::new, ONION.get()).build(null));

    // ★追加: オニヨン合体のレシピ
    public static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(ForgeRegistries.RECIPE_SERIALIZERS, PikminCompanionsMod.MODID);

    public static final RegistryObject<RecipeSerializer<OnionMergeRecipe>> ONION_MERGE_SERIALIZER =
            RECIPE_SERIALIZERS.register("onion_merge",
                    () -> new SimpleCraftingRecipeSerializer<>(OnionMergeRecipe::new));

    // 色ごとのペレット(red_pellet / blue_pellet / yellow_pellet)
    public static final Map<PikminColor, RegistryObject<Item>> PELLETS = new EnumMap<>(PikminColor.class);
    // 5ペレット・10ペレット(ヒカリは、なし)
    public static final Map<PikminColor, RegistryObject<Item>> PELLETS_FIVE = new EnumMap<>(PikminColor.class);
    public static final Map<PikminColor, RegistryObject<Item>> PELLETS_TEN = new EnumMap<>(PikminColor.class);

    static {
        for (PikminColor color : PikminColor.values()) {
            // ヒカリペレットだけは、名前が glow_pellets(1個で3匹増える)
            String pelletName = (color == PikminColor.GLOW)
                    ? "glow_pellets"
                    : color.getId() + "_pellet_one";
            PELLETS.put(color, ITEMS.register(pelletName,
                    () -> new PikminPelletItem(new Item.Properties(), color)));
            // 5ペレット・10ペレット(red_pellet_five / red_pellet_ten など)。ヒカリは、なし
            if (color != PikminColor.GLOW) {
                PELLETS_FIVE.put(color, ITEMS.register(color.getId() + "_pellet_five",
                        () -> new PikminPelletItem(new Item.Properties(), color, PelletSize.FIVE)));
                PELLETS_TEN.put(color, ITEMS.register(color.getId() + "_pellet_ten",
                        () -> new PikminPelletItem(new Item.Properties(), color, PelletSize.TEN)));
            }
        }
    }

    // 色と大きさから、ペレットのアイテムを返す(ヒカリは、1だけ)
    public static Item pelletItem(PikminColor color, PelletSize size) {
        return switch (size) {
            case FIVE -> PELLETS_FIVE.get(color).get();
            case TEN -> PELLETS_TEN.get(color).get();
            default -> PELLETS.get(color).get();
        };
    }
}