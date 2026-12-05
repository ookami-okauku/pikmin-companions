
package com.pikmin.companions;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class PikminEntities {

    // エンティティ登録
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(
                    ForgeRegistries.ENTITY_TYPES,
                    PikminCompanionsMod.MODID
            );

    // 赤ピクミン
    public static final RegistryObject<EntityType<RedPikminEntity>> RED_PIKMIN =
            ENTITY_TYPES.register("red_pikmin",
                    () -> EntityType.Builder.of(
                                    RedPikminEntity::new,
                                    MobCategory.CREATURE
                            )
                            .sized(0.35F, 0.6F)
                            .clientTrackingRange(8)
                            .updateInterval(3)
                            .build(PikminCompanionsMod.MODID + ":red_pikmin")
            );

    // ★追加: 青ピクミン
    public static final RegistryObject<EntityType<BluePikminEntity>> BLUE_PIKMIN =
            ENTITY_TYPES.register("blue_pikmin",
                    () -> EntityType.Builder.of(
                                    BluePikminEntity::new,
                                    MobCategory.CREATURE
                            )
                            .sized(0.35F, 0.6F)
                            .clientTrackingRange(8)
                            .updateInterval(3)
                            .build(PikminCompanionsMod.MODID + ":blue_pikmin")
            );

    // ★追加: 黄ピクミン
    public static final RegistryObject<EntityType<YellowPikminEntity>> YELLOW_PIKMIN =
            ENTITY_TYPES.register("yellow_pikmin",
                    () -> EntityType.Builder.of(
                                    YellowPikminEntity::new,
                                    MobCategory.CREATURE
                            )
                            .sized(0.35F, 0.6F)
                            .clientTrackingRange(8)
                            .updateInterval(3)
                            .build(PikminCompanionsMod.MODID + ":yellow_pikmin")
            );

    // ★追加: 岩ピクミン
    public static final RegistryObject<EntityType<RockPikminEntity>> ROCK_PIKMIN =
            ENTITY_TYPES.register("rock_pikmin",
                    () -> EntityType.Builder.of(
                                    RockPikminEntity::new,
                                    MobCategory.CREATURE
                            )
                            .sized(0.35F, 0.6F)
                            .clientTrackingRange(8)
                            .updateInterval(3)
                            .build(PikminCompanionsMod.MODID + ":rock_pikmin")
            );

    // ★追加: 氷ピクミン
    public static final RegistryObject<EntityType<IcePikminEntity>> ICE_PIKMIN =
            ENTITY_TYPES.register("ice_pikmin",
                    () -> EntityType.Builder.of(
                                    IcePikminEntity::new,
                                    MobCategory.CREATURE
                            )
                            .sized(0.35F, 0.6F)
                            .clientTrackingRange(8)
                            .updateInterval(3)
                            .build(PikminCompanionsMod.MODID + ":ice_pikmin")
            );

    // 白ピクミン(少し背が低い)
    public static final RegistryObject<EntityType<WhitePikminEntity>> WHITE_PIKMIN =
            ENTITY_TYPES.register("white_pikmin",
                    () -> EntityType.Builder.of(
                                    WhitePikminEntity::new,
                                    MobCategory.CREATURE
                            )
                            .sized(0.3F, 0.5F)
                            .clientTrackingRange(8)
                            .updateInterval(3)
                            .build(PikminCompanionsMod.MODID + ":white_pikmin")
            );

    // 紫ピクミン(背が高い)
    public static final RegistryObject<EntityType<PurplePikminEntity>> PURPLE_PIKMIN =
            ENTITY_TYPES.register("purple_pikmin",
                    () -> EntityType.Builder.of(
                                    PurplePikminEntity::new,
                                    MobCategory.CREATURE
                            )
                            .sized(0.4F, 0.65F)
                            .clientTrackingRange(8)
                            .updateInterval(3)
                            .build(PikminCompanionsMod.MODID + ":purple_pikmin")
            );

    // 羽ピクミン(浮いて飛ぶ)
    public static final RegistryObject<EntityType<WingPikminEntity>> WING_PIKMIN =
            ENTITY_TYPES.register("wing_pikmin",
                    () -> EntityType.Builder.of(
                                    WingPikminEntity::new,
                                    MobCategory.CREATURE
                            )
                            .sized(0.3F, 0.5F)
                            .clientTrackingRange(8)
                            .updateInterval(3)
                            .build(PikminCompanionsMod.MODID + ":wing_pikmin")
            );

    // ヒカリピクミン(少し浮いている)
    public static final RegistryObject<EntityType<GlowPikminEntity>> GLOW_PIKMIN =
            ENTITY_TYPES.register("glow_pikmin",
                    () -> EntityType.Builder.of(
                                    GlowPikminEntity::new,
                                    MobCategory.CREATURE
                            )
                            .sized(0.35F, 0.6F)
                            .clientTrackingRange(8)
                            .updateInterval(3)
                            .build(PikminCompanionsMod.MODID + ":glow_pikmin")
            );

    // オッチン(宇宙犬)
    public static final RegistryObject<EntityType<OatchiEntity>> OATCHI =
            ENTITY_TYPES.register("oatchi",
                    () -> EntityType.Builder.of(
                                    OatchiEntity::new,
                                    MobCategory.CREATURE
                            )
                            .sized(1.4F, 1.25F)
                            .clientTrackingRange(10)
                            .updateInterval(1)
                            .build(PikminCompanionsMod.MODID + ":oatchi")
            );

    // ピクミンの魂(死んだときに出る演出)
    public static final RegistryObject<EntityType<PikminSoulEntity>> PIKMIN_SOUL =
            ENTITY_TYPES.register("pikmin_soul",
                    () -> EntityType.Builder.<PikminSoulEntity>of(
                                    PikminSoulEntity::new,
                                    MobCategory.MISC
                            )
                            .sized(0.4F, 0.6F)
                            .clientTrackingRange(8)
                            .updateInterval(2)
                            .noSave()
                            .fireImmune()
                            .build(PikminCompanionsMod.MODID + ":pikmin_soul")
            );

    // ステータス登録
    public static void onAttributeCreate(EntityAttributeCreationEvent event) {
        event.put(
                RED_PIKMIN.get(),
                RedPikminEntity.createAttributes().build()
        );
        event.put(
                BLUE_PIKMIN.get(),
                BluePikminEntity.createAttributes().build()
        );
        // ★追加: 黄ピクミン
        event.put(
                YELLOW_PIKMIN.get(),
                YellowPikminEntity.createAttributes().build()
        );
        // ★追加: 岩ピクミン
        event.put(
                ROCK_PIKMIN.get(),
                RockPikminEntity.createAttributes().build()
        );
        // ★追加: 氷ピクミン
        event.put(
                ICE_PIKMIN.get(),
                IcePikminEntity.createAttributes().build()
        );
        // ★追加: 白ピクミン
        event.put(
                WHITE_PIKMIN.get(),
                WhitePikminEntity.createAttributes().build()
        );
        // ★追加: 紫ピクミン
        event.put(
                PURPLE_PIKMIN.get(),
                PurplePikminEntity.createAttributes().build()
        );
        // ★追加: 羽ピクミン
        event.put(
                WING_PIKMIN.get(),
                WingPikminEntity.createAttributes().build()
        );
        // ★追加: ヒカリピクミン
        event.put(
                GLOW_PIKMIN.get(),
                GlowPikminEntity.createAttributes().build()
        );
        // ★追加: オッチン
        event.put(
                OATCHI.get(),
                OatchiEntity.createAttributes().build()
        );
    }
}
