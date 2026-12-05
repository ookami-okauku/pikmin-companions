package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// ダマグモインフェルノの音(sounds/groovy_long_legs/。重い生き物の感じ。ユーザーの指定。
// Java で合成して FFmpeg で OGG にした: scratchpad の synth/GroovySynth.java)
public class GroovySounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, PikminCompanionsMod.MODID);

    public static final RegistryObject<SoundEvent> STEP = register("groovy_long_legs_step");           // 一歩(こもった低いドスン。2種類)
    public static final RegistryObject<SoundEvent> STOMP = register("groovy_long_legs_stomp");         // 踏みつけ(地面が割れるドゴン)
    public static final RegistryObject<SoundEvent> STOMP_BIG = register("groovy_long_legs_stomp_big"); // 大踏みつけ(もっと低いドゴン)
    public static final RegistryObject<SoundEvent> SPRAY = register("groovy_long_legs_spray");         // 興奮スプレー(プシューー)
    public static final RegistryObject<SoundEvent> WAKE = register("groovy_long_legs_wake");           // 起きる(落ちる → ドーン → 回る → 立ち上がる。wake_up のアニメに合わせた)
    public static final RegistryObject<SoundEvent> HURT = register("groovy_long_legs_hurt");           // ダメージ(低いうなり。2種類)
    public static final RegistryObject<SoundEvent> EXPLODE = register("groovy_long_legs_explode");     // 頭の爆発
    public static final RegistryObject<SoundEvent> VANISH = register("groovy_long_legs_vanish");       // 脚の蒸発(ジュー)
    public static final RegistryObject<SoundEvent> AIRHORN = register("groovy_long_legs_airhorn");     // 倒れるときのエアホーン「ぷぷぷぷーん」(ユーザーの指定)
    // ディスコの曲(ユーザーの指定。くり返し、client/GroovyMusicSound が流す。scratchpad の synth/GroovyMusicSynth.java)
    public static final RegistryObject<SoundEvent> MUSIC_SLEEP = register("groovy_long_legs_music_sleep");   // 眠っている間: 壊れたテレビのモールス信号
    public static final RegistryObject<SoundEvent> MUSIC_BLUE = register("groovy_long_legs_music_blue");     // 目が水色: 盛り上がる前のディスコ(120 BPM)
    public static final RegistryObject<SoundEvent> MUSIC_YELLOW = register("groovy_long_legs_music_yellow"); // 目が黄: 盛り上がったディスコ(128 BPM)
    public static final RegistryObject<SoundEvent> MUSIC_RED = register("groovy_long_legs_music_red");       // 目が赤: 黄のテンポアップ(150 BPM)

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUNDS.register(name, () ->
                SoundEvent.createVariableRangeEvent(new ResourceLocation(PikminCompanionsMod.MODID, name)));
    }

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }
}
