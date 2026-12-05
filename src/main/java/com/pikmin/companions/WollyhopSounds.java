package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// イモガエルの音(ファイルは sounds/yellow_wollyhop/。scratchpad の wollyhop/synth/wollyhop_synth.py で合成 → FFmpeg)
public class WollyhopSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, PikminCompanionsMod.MODID);

    public static final RegistryObject<SoundEvent> CROAK = register("yellow_wollyhop_croak");       // 鳴き声「ゲコッ」(3種類)
    public static final RegistryObject<SoundEvent> HOP = register("yellow_wollyhop_hop");           // 跳ねる足音「ぽよん」(2種類)
    public static final RegistryObject<SoundEvent> PUFF = register("yellow_wollyhop_puff");         // 膨らむ「ぷくーっ」
    public static final RegistryObject<SoundEvent> DEFLATE = register("yellow_wollyhop_deflate");   // しぼむ「ぷしゅー」
    public static final RegistryObject<SoundEvent> LAND = register("yellow_wollyhop_land");         // 着地「ドスン!」
    public static final RegistryObject<SoundEvent> STRUGGLE = register("yellow_wollyhop_struggle"); // じたばた「ゲコゲコッ!」
    public static final RegistryObject<SoundEvent> SHAKE = register("yellow_wollyhop_shake");       // 振り払い「ブルルッ」
    public static final RegistryObject<SoundEvent> HURT = register("yellow_wollyhop_hurt");         // ダメージ「グェッ」(2種類)
    public static final RegistryObject<SoundEvent> DEATH = register("yellow_wollyhop_death");       // 倒される「ゲロロ…」

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUNDS.register(name, () ->
                SoundEvent.createVariableRangeEvent(new ResourceLocation(PikminCompanionsMod.MODID, name)));
    }

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }
}
