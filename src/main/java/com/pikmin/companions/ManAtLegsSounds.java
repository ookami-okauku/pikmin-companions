package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// ダマグモキャノンの音(sounds/man_at_legs/。金属の機械の感じ。Java で合成して FFmpeg で OGG にした)
public class ManAtLegsSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, PikminCompanionsMod.MODID);

    public static final RegistryObject<SoundEvent> SHOT = register("man_at_legs_shot");         // 撃つ(重い「ドンッ」。2種類)
    public static final RegistryObject<SoundEvent> EXPLODE = register("man_at_legs_explode");   // 爆発 + 部品が落ちる
    public static final RegistryObject<SoundEvent> STEP = register("man_at_legs_step");         // 小さい一歩(ガシャン)
    public static final RegistryObject<SoundEvent> STEP_FAR = register("man_at_legs_step_far"); // 大きい一歩(低く重い)
    public static final RegistryObject<SoundEvent> WAKE = register("man_at_legs_wake");         // 起きる(ゴゴゴ → 飛び出す → ズシン)
    public static final RegistryObject<SoundEvent> OPEN = register("man_at_legs_open");         // おわんが開く → 大砲が下りる(ウィーン)
    public static final RegistryObject<SoundEvent> CLOSE = register("man_at_legs_close");       // 大砲が上がる → おわんが閉じる
    public static final RegistryObject<SoundEvent> HURT = register("man_at_legs_hurt");         // ダメージ(ガンッ。2種類)

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUNDS.register(name, () ->
                SoundEvent.createVariableRangeEvent(new ResourceLocation(PikminCompanionsMod.MODID, name)));
    }

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }
}
