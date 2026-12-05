package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// オッチンの音(ファイルは sounds/oatchi/ に置いてある)
public class OatchiSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, PikminCompanionsMod.MODID);

    public static final RegistryObject<SoundEvent> BARK = register("oatchi_bark");       // 仲間になる・指示(ワンッ)
    public static final RegistryObject<SoundEvent> BITE = register("oatchi_bite");       // かみつき(ガブッ)
    public static final RegistryObject<SoundEvent> RUSH = register("oatchi_rush");       // 突進を始める(ダッ)
    public static final RegistryObject<SoundEvent> REBOUND = register("oatchi_rebound"); // はね返る(ボヨン)
    public static final RegistryObject<SoundEvent> HURT = register("oatchi_hurt");       // ダメージ(キャンッ)
    public static final RegistryObject<SoundEvent> DEATH = register("oatchi_death");     // 倒される(クゥーン)
    public static final RegistryObject<SoundEvent> PANT = register("oatchi_pant");       // ときどき(ハッハッ)
    public static final RegistryObject<SoundEvent> IMPACT = register("oatchi_impact");   // 突進で敵を倒したとき(ドゴッ)
    public static final RegistryObject<SoundEvent> STEP = register("oatchi_step");       // 足音

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUNDS.register(name, () ->
                SoundEvent.createVariableRangeEvent(new ResourceLocation(PikminCompanionsMod.MODID, name)));
    }

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }
}
