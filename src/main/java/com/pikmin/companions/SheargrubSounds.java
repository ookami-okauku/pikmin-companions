package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// ウジンコの音(ファイルは sounds/sheargrub/ に置いてある)
public class SheargrubSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, PikminCompanionsMod.MODID);

    public static final RegistryObject<SoundEvent> EMERGE = register("sheargrub_emerge"); // 地面から出る
    public static final RegistryObject<SoundEvent> BURROW = register("sheargrub_burrow"); // 地面に潜る
    public static final RegistryObject<SoundEvent> BITE = register("sheargrub_bite");     // 噛む(ハサミ)
    public static final RegistryObject<SoundEvent> EAT = register("sheargrub_eat");       // ピクミンを食べる
    public static final RegistryObject<SoundEvent> HURT = register("sheargrub_hurt");     // ダメージ
    public static final RegistryObject<SoundEvent> DEATH = register("sheargrub_death");   // 倒される
    public static final RegistryObject<SoundEvent> STEP = register("sheargrub_step");     // 歩く

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUNDS.register(name, () ->
                SoundEvent.createVariableRangeEvent(new ResourceLocation(PikminCompanionsMod.MODID, name)));
    }

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }
}
