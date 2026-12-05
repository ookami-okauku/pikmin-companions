package com.pikmin.companions;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// クイーンチャッピー(ボス)の登録。自然には出ない(スポーンエッグで出す。ボスの広場に出すのは今後)
public class EmpressBulblaxes {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, PikminCompanionsMod.MODID);

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);

    // 大きさ: 横4.125 × 高さ4.0。前後の長さ(約11.6)は、EmpressBulblaxEntity.makeBoundingBox で、向きに合わせて伸ばす
    public static final RegistryObject<EntityType<EmpressBulblaxEntity>> EMPRESS_BULBLAX =
            ENTITY_TYPES.register("empress_bulblax",
                    () -> EntityType.Builder.of(EmpressBulblaxEntity::new, MobCategory.MONSTER)
                            .sized(4.125F * EmpressBulblaxEntity.SCALE, 4.0F * EmpressBulblaxEntity.SCALE)
                            .clientTrackingRange(10)
                            .build(PikminCompanionsMod.MODID + ":empress_bulblax"));

    // 落石(クイーンチャッピーが転がって壁に当たったとき落ちてくる)。大きさ 2×2×2
    public static final RegistryObject<EntityType<FallingRockEntity>> FALLING_ROCK =
            ENTITY_TYPES.register("falling_rock",
                    () -> EntityType.Builder.<FallingRockEntity>of(FallingRockEntity::new, MobCategory.MISC)
                            .sized(2.0F, 2.0F)
                            .clientTrackingRange(8)
                            .updateInterval(2)
                            .build(PikminCompanionsMod.MODID + ":falling_rock"));

    // チャッピーの幼生(クイーンチャッピーが産む)。大きさ: 横0.9 × 高さ0.7
    public static final RegistryObject<EntityType<BulborbLarvaEntity>> BULBORB_LARVA =
            ENTITY_TYPES.register("bulborb_larva",
                    () -> EntityType.Builder.of(BulborbLarvaEntity::new, MobCategory.MONSTER)
                            .sized(0.9F, 0.7F)
                            .clientTrackingRange(8)
                            .build(PikminCompanionsMod.MODID + ":bulborb_larva"));

    // 幼生のスポーンエッグ(色: 体の白っぽいピンクと、うすい赤)
    public static final RegistryObject<Item> BULBORB_LARVA_SPAWN_EGG =
            ITEMS.register("bulborb_larva_spawn_egg",
                    () -> new ForgeSpawnEggItem(BULBORB_LARVA, 0xF0D0C8, 0xE06060, new Item.Properties()));

    // スポーンエッグ(色: 体の白っぽいピンクと、赤)
    public static final RegistryObject<Item> EMPRESS_BULBLAX_SPAWN_EGG =
            ITEMS.register("empress_bulblax_spawn_egg",
                    () -> new ForgeSpawnEggItem(EMPRESS_BULBLAX, 0xF0C8C0, 0xC02828, new Item.Properties()));

    // ---- クイーンチャッピーが落とすもの(数は loot_tables/entities/empress_bulblax.json) ----

    // 女王の証: ビーグル号に渡すと、交換できるアイテムが増える
    public static final RegistryObject<Item> EMPRESS_EMBLEM =
            ITEMS.register("empress_emblem",
                    () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    // 女王のエキス: 飲むと、5分間 最大体力 +8 と、体力 8 回復(EmpressEssenceItem)
    public static final RegistryObject<Item> EMPRESS_ESSENCE =
            ITEMS.register("empress_essence",
                    () -> new EmpressEssenceItem(new Item.Properties().stacksTo(16).rarity(Rarity.RARE)));

    // クイーンチャッピーの死骸: ピクミンに使うと、オニヨンの中のピクミンが増える(数は PikminEntity.CORPSE_AMOUNT)。
    // 絵のファイル名は empress_corpse.png(ユーザー作)
    public static final RegistryObject<Item> EMPRESS_BULBLAX_CORPSE =
            ITEMS.register("empress_bulblax_corpse",
                    () -> new Item(new Item.Properties().stacksTo(64).rarity(Rarity.RARE)) {
                        @Override
                        public void appendHoverText(ItemStack stack, @Nullable Level level,
                                                    List<Component> tooltip, TooltipFlag flag) {
                            tooltip.add(PikminText.msg("empress_corpse_amount", PikminEntity.CORPSE_AMOUNT)
                                    .copy().withStyle(ChatFormatting.GRAY));
                        }
                    });

    // お宝センサー(登録名 treasure_gauge。ユーザーの指定で treasure_sensor から変えた): ビーグル号で交換(女王の証を渡したあと)
    public static final RegistryObject<Item> TREASURE_SENSOR =
            ITEMS.register("treasure_gauge",
                    () -> new TreasureSensorItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener(EmpressBulblaxes::onAttributes);
        bus.addListener(EmpressBulblaxes::onCreativeTab);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(EMPRESS_BULBLAX.get(), EmpressBulblaxEntity.createAttributes().build());
        event.put(BULBORB_LARVA.get(), BulborbLarvaEntity.createAttributes().build());
    }

    private static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(EMPRESS_BULBLAX_SPAWN_EGG);
            event.accept(BULBORB_LARVA_SPAWN_EGG);
        }
    }
}
