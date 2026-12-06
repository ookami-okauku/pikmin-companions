
package com.pikmin.companions;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;

import net.minecraftforge.event.entity.EntityAttributeCreationEvent;

@Mod(PikminCompanionsMod.MODID)
public class PikminCompanionsMod {

    public static final String MODID = "pikmin_companions_mod";
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, MODID);

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MODID);

    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    // ★追加: ピクミンの笛
    public static final RegistryObject<Item> PIKMIN_WHISTLE =
            ITEMS.register("pikmin_whistle",
                    () -> new PikminWhistleItem(new Item.Properties().stacksTo(1)));

    // ワイド笛(持ち物に入れておくと、ピクミン笛の範囲が広がる)
    public static final RegistryObject<Item> POWER_WHISTLE =
            ITEMS.register("power_whistle",
                    () -> new PowerWhistleItem(new Item.Properties().stacksTo(1)));

    // カイヒ笛(まわりのプレイヤー・ピクミン・オッチンが、向いている方向の反対へジャンプする)
    public static final RegistryObject<Item> DODGE_WHISTLE =
            ITEMS.register("dodge_whistle",
                    () -> new DodgeWhistleItem(new Item.Properties().stacksTo(1)));

    // ヒッコヌキ笛(持ち物に入れておくと、ピクミン笛で呼ぶとき、範囲の中の自分の芽と埋まった岩ピクミンも引っこ抜く。ユーザーの指定)
    public static final RegistryObject<Item> PLUCKING_WHISTLE =
            ITEMS.register("plucking_whistle",
                    () -> new PluckingWhistleItem(new Item.Properties().stacksTo(1)));

    // ロックオンレンズ(持ち物に入れておくと、ピクミンハンドで投げたピクミンが、レティクルの近くの敵をねらう)
    public static final RegistryObject<Item> LOCK_ON_LENS =
            ITEMS.register("lock_on_lens",
                    () -> new LockOnLensItem(new Item.Properties().stacksTo(1)));

    // 整地の杭(2本打った四角の範囲を、解散させたピクミンが整地する。LevelingArea・LevelingDigGoal)
    public static final RegistryObject<Item> LEVELING_STAKE =
            ITEMS.register("leveling_stake",
                    () -> new LevelingStakeItem(new Item.Properties().stacksTo(1)));

    // 畑の杭(2本打った四角を畑にする。解散させたピクミンが収穫・植え直し。FarmArea・FarmGoal)
    public static final RegistryObject<Item> FARM_STAKE =
            ITEMS.register("farm_stake",
                    () -> new FarmStakeItem(new Item.Properties().stacksTo(1)));

    // 牧場の杭(2本打った四角を牧場にする。解散させたピクミンが動物にエサをあげて増やす。PastureArea・PastureGoal)
    public static final RegistryObject<Item> PASTURE_STAKE =
            ITEMS.register("pasture_stake",
                    () -> new PastureStakeItem(new Item.Properties().stacksTo(1)));

    // 木こりの杭(2本打った四角を木こりの範囲にする。解散させたピクミンが木をよじ登って上から切る。LumberData・LumberGoal)
    public static final RegistryObject<Item> LUMBER_STAKE =
            ITEMS.register("lumber_stake",
                    () -> new LumberStakeItem(new Item.Properties().stacksTo(1)));

    // 拠点の杭(2本打った四角をピクミンの拠点にする。ピクミンを右クリックで住人に。HomeBase)
    public static final RegistryObject<Item> HOME_STAKE =
            ITEMS.register("home_stake",
                    () -> new HomeStakeItem(new Item.Properties().stacksTo(1)));

    // 保管庫の杭(2本打った四角を倉庫にする。倉庫の中のチェストをまとめて1つの保管庫として使う。StorageData)
    public static final RegistryObject<Item> STORAGE_STAKE =
            ITEMS.register("storage_stake",
                    () -> new StorageStakeItem(new Item.Properties().stacksTo(1)));

    // ★追加: ピクミンの手(投げるアイテム)
    public static final RegistryObject<Item> PIKMIN_HAND =
            ITEMS.register("pikmin_hand",
                    () -> new PikminHandItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<CreativeModeTab> EXAMPLE_TAB =
            CREATIVE_MODE_TABS.register("pikmin_tab",
                    () -> CreativeModeTab.builder()
                            .title(Component.translatable("itemGroup.pikmin_companions_mod"))
                            .withTabsBefore(CreativeModeTabs.COMBAT)
                            .icon(() -> OnionBlockItem.withColors(PikminOnions.ONION_ITEM.get(), PikminColor.RED))
                            .displayItems((parameters, output) -> {
                                // ---- 並び(ユーザーの指定: 種類順) ----
                                // 1. 笛・道具
                                output.accept(PIKMIN_WHISTLE.get());   // ピクミンの笛
                                output.accept(POWER_WHISTLE.get());   // ワイド笛
                                output.accept(DODGE_WHISTLE.get());   // カイヒ笛
                                output.accept(PLUCKING_WHISTLE.get());   // ヒッコヌキ笛
                                output.accept(PikminOnions.HOMESICK_SIGNAL.get());   // ホームシック笛
                                output.accept(PikminOnions.CHARGING_HORN.get());   // トツゲキ笛
                                output.accept(IdlersAlerts.IDLERS_ALERT.get());   // ヒマジン笛
                                output.accept(PIKMIN_HAND.get());   // ピクミンハンド
                                output.accept(LOCK_ON_LENS.get());   // ロックオンレンズ
                                output.accept(EmpressBulblaxes.TREASURE_SENSOR.get());   // お宝センサー
                                output.accept(GroovyLongLegs.HEADLAMP.get());   // ヘッドランプ
                                output.accept(ManAtLegs.SENTRY_TURRET_ITEM.get());   // 見張り砲台
                                // 2. 杭
                                output.accept(HOME_STAKE.get());       // 拠点の杭
                                output.accept(FARM_STAKE.get());       // 畑の杭
                                output.accept(PASTURE_STAKE.get());    // 牧場の杭
                                output.accept(LUMBER_STAKE.get());     // 木こりの杭
                                output.accept(STORAGE_STAKE.get());    // 保管庫の杭
                                output.accept(LEVELING_STAKE.get());   // 整地の杭
                                // 3. オニヨン・置くブロック
                                for (PikminColor color : PikminColor.values()) {
                                    if (!color.usesOnion()) {
                                        continue;   // ヒカリは、オニヨンではなく、ヒカリヅカを使う
                                    }
                                    output.accept(OnionBlockItem.withColors(PikminOnions.ONION_ITEM.get(), color));
                                }
                                output.accept(PikminOnions.LUMIKNOLL_ITEM.get());   // ヒカリヅカ
                                output.accept(Beagles.SS_BEAGLE_ITEM.get());   // ビーグル号
                                output.accept(ValveBoxes.VALVE_BOX_ITEM.get());   // 仕切弁ボックス
                                output.accept(ValveBoxes.CAVE_HOLE_ITEM.get());   // 地下への穴
                                output.accept(FireGuards.FIRE_GUARD.get());   // 焚き火ガード
                                // 4. ペレット(1・5・10)
                                for (PikminColor color : PikminColor.values()) {
                                    output.accept(PikminOnions.PELLETS.get(color).get());
                                }
                                for (PikminColor color : PikminColor.values()) {
                                    if (color != PikminColor.GLOW) {
                                        output.accept(PikminOnions.PELLETS_FIVE.get(color).get());   // 5ペレット
                                    }
                                }
                                for (PikminColor color : PikminColor.values()) {
                                    if (color != PikminColor.GLOW) {
                                        output.accept(PikminOnions.PELLETS_TEN.get(color).get());   // 10ペレット
                                    }
                                }
                                // 5. ピクミンに使う・投げる
                                output.accept(PikminOnions.NECTAR.get());   // 大地のエキス
                                output.accept(PikminOnions.SPICY_SPRAY.get());   // ゲキカラスプレー
                                output.accept(PikminOnions.FLARLIC.get());   // ガーリップ
                                output.accept(BombRocks.BOMB_ROCK.get());   // バクダン岩
                                // 6. 素材・ボスの証
                                output.accept(Beagles.RAW_MATERIAL.get());   // シザイ
                                output.accept(EmpressBulblaxes.EMPRESS_EMBLEM.get());   // 女王の証
                                output.accept(ManAtLegs.MAN_AT_LEGS_EMBLEM.get());   // 砲撃の証
                                output.accept(GroovyLongLegs.GROOVY_LONG_LEGS_EMBLEM.get());   // 演奏の証
                                output.accept(EmpressBulblaxes.EMPRESS_ESSENCE.get());   // 女王のエキス
                                // 7. 肉
                                output.accept(Bulborbs.BULBORB_MEAT.get());   // チャッピーの肉
                                output.accept(Bulborbs.ORANGE_BULBORB_MEAT.get());   // テンテンチャッピーの肉
                                output.accept(EmpressBulblaxes.EMPRESS_BULBLAX_CORPSE.get());   // クイーンチャッピーの死骸
                                output.accept(Bulborbs.COOKED_BULBORB_MEAT.get());   // 焼いたチャッピーの肉
                                output.accept(Sheargrubs.SHEARGRUB_MEAT.get());   // ウジンコ♂の肉
                                output.accept(Sheargrubs.SHEARGRUB_FEMALE_MEAT.get());   // ウジンコ♀の肉
                                output.accept(Sheargrubs.COOKED_SHEARGRUB_MEAT.get());   // 焼いたウジンコの肉
                                output.accept(Wollyhops.YELLOW_WOLLYHOP_MEAT.get());   // イモガエルの肉
                                output.accept(Wollyhops.COOKED_YELLOW_WOLLYHOP_MEAT.get());   // 焼いたイモガエルの肉
                                // 8. スポーンエッグ(原生生物 → ボス → 洞窟のギミック)
                                output.accept(Bulborbs.BULBORB_SPAWN_EGG.get());   // チャッピー
                                output.accept(Bulborbs.ORANGE_BULBORB_SPAWN_EGG.get());   // テンテンチャッピー
                                output.accept(EmpressBulblaxes.BULBORB_LARVA_SPAWN_EGG.get());   // ベビーチャッピー
                                output.accept(Sheargrubs.SHEARGRUB_MALE_SPAWN_EGG.get());   // ウジンコ♂
                                output.accept(Sheargrubs.SHEARGRUB_FEMALE_SPAWN_EGG.get());   // ウジンコ♀
                                output.accept(Wollyhops.YELLOW_WOLLYHOP_SPAWN_EGG.get());   // イモガエル
                                output.accept(EmpressBulblaxes.EMPRESS_BULBLAX_SPAWN_EGG.get());   // クイーンチャッピー
                                output.accept(ManAtLegs.MAN_AT_LEGS_SPAWN_EGG.get());   // ダマグモキャノン
                                output.accept(GroovyLongLegs.GROOVY_LONG_LEGS_SPAWN_EGG.get());   // ダマグモインフェルノ
                                for (BreakableWallEntity.Kind k : BreakableWallEntity.Kind.values()) {
                                    output.accept(BreakableWalls.SPAWN_EGGS.get(k).get());   // 壊す壁
                                }
                                for (HazardVentEntity.Kind k : HazardVentEntity.Kind.values()) {
                                    output.accept(HazardVents.SPAWN_EGGS.get(k).get());   // 火・毒の穴
                                }
                            })
                            .build());

    public PikminCompanionsMod() {

        IEventBus modEventBus =
                FMLJavaModLoadingContext.get().getModEventBus();

        // ピクミンのエンティティ登録
        PikminEntities.ENTITY_TYPES.register(modEventBus);
        PikminSounds.SOUNDS.register(modEventBus);

        // ピクミンのステータス登録イベント
        modEventBus.addListener(PikminEntities::onAttributeCreate);

        modEventBus.addListener(this::commonSetup);

        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        CREATIVE_MODE_TABS.register(modEventBus);
        // ★追加: オニヨン関連の登録
        PikminOnions.BLOCKS.register(modEventBus);
        PikminOnions.ITEMS.register(modEventBus);
        PikminOnions.BLOCK_ENTITY_TYPES.register(modEventBus);
        PikminOnions.RECIPE_SERIALIZERS.register(modEventBus);   // ★追加
        WildOnions.register(modEventBus);
        GlowPellets.register(modEventBus);
        Beagles.register(modEventBus);
        FlarlicBlocks.register(modEventBus);
        Bulborbs.register(modEventBus);
        EmpressBulblaxes.register(modEventBus);   // クイーンチャッピー(ボス)
        EmpressSounds.register(modEventBus);   // クイーンチャッピー・ベビーチャッピーの音
        ManAtLegs.register(modEventBus);       // ダマグモキャノン
        ManAtLegsSounds.register(modEventBus); // ダマグモキャノンの音
        GroovyLongLegs.register(modEventBus);  // ダマグモインフェルノ
        GroovySounds.register(modEventBus);    // ダマグモインフェルノの音
        BulborbSounds.register(modEventBus);
        Sheargrubs.register(modEventBus);
        Wollyhops.register(modEventBus);   // イモガエル
        SheargrubSounds.register(modEventBus);
        WollyhopSounds.register(modEventBus);   // イモガエルの音
        OatchiSounds.register(modEventBus);
        MultiplySounds.register(modEventBus);
        RawLumps.register(modEventBus);
        NectarEggs.register(modEventBus);
        PikminSprouts.register(modEventBus);   // ピクミンの芽
        BreakableWalls.register(modEventBus);   // 洞窟のギミック: 壊す壁(紙・石・結晶・電気)
        HazardVents.register(modEventBus);      // 洞窟のギミック: 火を吹く穴・毒を吹き出す穴
        PelletPosies.register(modEventBus);
        BombRocks.register(modEventBus);
        IdlersAlerts.register(modEventBus);
        ValveBoxes.register(modEventBus);   // 仕切弁ボックス(どうくつへの入口)
        FireGuards.register(modEventBus);   // 焚き火ガード
        LegacyItemReturn.register();  // なくした入れ物(アクセサリの枠・バックパック)の中身を返す
        CaveSpawner.register();
        CaveTravel.register();              // 仕切弁ボックスで移ったあと、オッチンに乗せ直す・消えた乗り物から降ろす             // どうくつの中だけの、追加の出現(チャッピー・ウジンコ)
        MinecraftForge.EVENT_BUS.register(this);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        LOGGER.info("Pikmin Companions Mod loaded!");
        event.enqueueWork(PikminNetwork::register);   // ★追加: 手紙の登録
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        LOGGER.info("Pikmin Companions Mod server starting!");
    }

    @Mod.EventBusSubscriber(
            modid = MODID,
            bus = Mod.EventBusSubscriber.Bus.MOD,
            value = Dist.CLIENT
    )
    public static class ClientModEvents {

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            LOGGER.info("Pikmin Companions Mod client setup!");
        }
    }
    // エンティティのステータス登録
    public static void onAttributeCreate(EntityAttributeCreationEvent event) {
        event.put(
                PikminEntities.RED_PIKMIN.get(),
                RedPikminEntity.createAttributes().build()
        );
    }
}
