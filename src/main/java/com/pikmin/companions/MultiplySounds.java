package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// ピクミンが増えるときの効果音
public class MultiplySounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, PikminCompanionsMod.MODID);

    public static final RegistryObject<SoundEvent> PIKMIN_MULTIPLY = SOUNDS.register("pikmin_multiply",
            () -> SoundEvent.createVariableRangeEvent(
                    new ResourceLocation(PikminCompanionsMod.MODID, "pikmin_multiply")));

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }
}