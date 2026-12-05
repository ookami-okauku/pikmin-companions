package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// クイーンチャッピーとベビーチャッピーの音(sounds/empress/・sounds/bulborb_larva/。Java で合成して FFmpeg で OGG にした)
public class EmpressSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, PikminCompanionsMod.MODID);

    // クイーンチャッピー
    public static final RegistryObject<SoundEvent> SNORE = register("empress_snore");             // いびき(9.5秒、はなちょうちんの3回の呼吸に合わせてある)
    public static final RegistryObject<SoundEvent> WAKE = register("empress_wake");               // 起きる(うなり → ほえる)
    public static final RegistryObject<SoundEvent> SHAKE = register("empress_shake");             // 振り払い(体を3回振る)
    public static final RegistryObject<SoundEvent> ROLL_START = register("empress_roll_start");   // 転がり始め(フンッ + ゴロゴロ)
    public static final RegistryObject<SoundEvent> HURT = register("empress_hurt");               // ダメージ(グゥオッ。2種類)
    public static final RegistryObject<SoundEvent> DEATH = register("empress_death");             // 倒される(のびる声 → ドスン)
    public static final RegistryObject<SoundEvent> ROLL = register("empress_roll");               // 転がっている間(ドッ + ゴロゴロ。2種類)
    public static final RegistryObject<SoundEvent> WALL_HIT = register("empress_wall_hit");       // 壁に当たる(ドーン + 岩のかけら)
    public static final RegistryObject<SoundEvent> LAY_LARVA = register("empress_lay_larva");     // 幼生を産む(むにゅっ → ポコッ)

    // ベビーチャッピー
    public static final RegistryObject<SoundEvent> LARVA_CRAWL = register("bulborb_larva_crawl"); // 這う(ぺたぺた。3種類)
    public static final RegistryObject<SoundEvent> LARVA_BITE = register("bulborb_larva_bite");   // かみつく(カプッ)
    public static final RegistryObject<SoundEvent> LARVA_EAT = register("bulborb_larva_eat");     // 食べる(もぐもぐ)

    // お宝センサー(探知音。短い電子音「ピッ」、合成。差しかえるときは sounds/treasure_gauge/beep.ogg を置きかえる)
    public static final RegistryObject<SoundEvent> TREASURE_GAUGE_BEEP = register("treasure_gauge_beep");
    // 壊す壁: 壊せない相手の攻撃がはじかれた(カツン。FFmpeg で合成、sounds/breakable_wall/deny.ogg)
    public static final RegistryObject<SoundEvent> WALL_DENY = register("breakable_wall_deny");
    // 電気の壁: 触れてしびれた(バチッ。FFmpeg で合成、sounds/breakable_wall/zap.ogg)
    public static final RegistryObject<SoundEvent> WALL_ZAP = register("breakable_wall_zap");
    // 毒を吹き出す穴: 吹き出し始め(プシューッ。FFmpeg で合成、sounds/hazard_vent/poison_hiss.ogg)
    public static final RegistryObject<SoundEvent> POISON_VENT = register("poison_vent_hiss");

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUNDS.register(name, () ->
                SoundEvent.createVariableRangeEvent(new ResourceLocation(PikminCompanionsMod.MODID, name)));
    }

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }
}
