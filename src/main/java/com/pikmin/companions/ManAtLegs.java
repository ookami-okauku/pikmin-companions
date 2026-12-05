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

// ダマグモキャノン(Man-at-Legs)の登録。むずかしい洞窟のいちばん深い階のボス(CaveTravel.placeBoss)。ほかはスポーンエッグ
public class ManAtLegs {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, PikminCompanionsMod.MODID);

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);

    // 大きさ: 横2.0 × 高さ1.0(ManAtLegsEntity.WIDTH・HEIGHT。歩く・落ちるための足もとの箱。攻撃が当たるのは頭の箱)
    public static final RegistryObject<EntityType<ManAtLegsEntity>> MAN_AT_LEGS =
            ENTITY_TYPES.register("man_at_legs",
                    () -> EntityType.Builder.of(ManAtLegsEntity::new, MobCategory.MONSTER)
                            .sized(ManAtLegsEntity.WIDTH, ManAtLegsEntity.HEIGHT)
                            .clientTrackingRange(10)
                            .build(PikminCompanionsMod.MODID + ":man_at_legs"));

    // 大砲の弾。大きさ 0.4×0.4
    public static final RegistryObject<EntityType<ManAtLegsBulletEntity>> BULLET =
            ENTITY_TYPES.register("man_at_legs_bullet",
                    () -> EntityType.Builder.<ManAtLegsBulletEntity>of(ManAtLegsBulletEntity::new, MobCategory.MISC)
                            .sized(0.4F, 0.4F)
                            .clientTrackingRange(4)
                            .updateInterval(10)
                            .build(PikminCompanionsMod.MODID + ":man_at_legs_bullet"));

    // スポーンエッグ(色: 頭の灰色と、赤)。色はあとで変えられる
    public static final RegistryObject<Item> MAN_AT_LEGS_SPAWN_EGG =
            ITEMS.register("man_at_legs_spawn_egg",
                    () -> new ForgeSpawnEggItem(MAN_AT_LEGS, 0x8A8F96, 0xC03030, new Item.Properties()));

    // 砲撃の証(倒すと落とす。数は loot_tables/entities/man_at_legs.json)。
    // ビーグル号に渡すと、見張り砲台の交換が増える(BeagleMerchant.Unlock.MAN_AT_LEGS)。絵は仮(models/item/man_at_legs_emblem.json)
    public static final RegistryObject<Item> MAN_AT_LEGS_EMBLEM =
            ITEMS.register("man_at_legs_emblem",
                    () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    // 見張り砲台(砲撃の証で解放する、ビーグル号の交換。BeagleMerchant.Unlock.MAN_AT_LEGS)。大きさ 0.8×1.0
    public static final RegistryObject<EntityType<SentryTurretEntity>> SENTRY_TURRET =
            ENTITY_TYPES.register("sentry_turret",
                    () -> EntityType.Builder.of(SentryTurretEntity::new, MobCategory.MISC)
                            .sized(SentryTurretEntity.WIDTH, SentryTurretEntity.HEIGHT)
                            .clientTrackingRange(8)
                            .build(PikminCompanionsMod.MODID + ":sentry_turret"));

    // 見張り砲台の弾。大きさ 0.25×0.25
    public static final RegistryObject<EntityType<SentryBulletEntity>> SENTRY_BULLET =
            ENTITY_TYPES.register("sentry_bullet",
                    () -> EntityType.Builder.<SentryBulletEntity>of(SentryBulletEntity::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F)
                            .clientTrackingRange(4)
                            .updateInterval(10)
                            .build(PikminCompanionsMod.MODID + ":sentry_bullet"));

    // 見張り砲台のアイテム(置くと砲台になる)
    public static final RegistryObject<Item> SENTRY_TURRET_ITEM =
            ITEMS.register("sentry_turret",
                    () -> new SentryTurretItem(new Item.Properties().stacksTo(16).rarity(Rarity.RARE)));

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener(ManAtLegs::onAttributes);
        bus.addListener(ManAtLegs::onCreativeTab);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(MAN_AT_LEGS.get(), ManAtLegsEntity.createAttributes().build());
        event.put(SENTRY_TURRET.get(), SentryTurretEntity.createAttributes().build());
    }

    private static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(MAN_AT_LEGS_SPAWN_EGG);
        }
    }
}
