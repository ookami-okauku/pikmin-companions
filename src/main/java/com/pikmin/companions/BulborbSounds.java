package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// チャッピーの音
public class BulborbSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, PikminCompanionsMod.MODID);

    public static final RegistryObject<SoundEvent> SNORE = register("bulborb_snore");
    public static final RegistryObject<SoundEvent> SLEEPY = register("bulborb_sleepy");
    public static final RegistryObject<SoundEvent> WAKE = register("bulborb_wake");
    public static final RegistryObject<SoundEvent> ATTACK = register("bulborb_attack");
    public static final RegistryObject<SoundEvent> HIT = register("bulborb_hit");
    public static final RegistryObject<SoundEvent> MISS = register("bulborb_miss");
    public static final RegistryObject<SoundEvent> SHAKE = register("bulborb_shake");
    public static final RegistryObject<SoundEvent> STEP = register("bulborb_step");
    public static final RegistryObject<SoundEvent> DEATH = register("bulborb_death");

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUNDS.register(name, () ->
                SoundEvent.createVariableRangeEvent(new ResourceLocation(PikminCompanionsMod.MODID, name)));
    }

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }
}