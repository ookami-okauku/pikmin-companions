package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// このMODの効果音
public class PikminSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, PikminCompanionsMod.MODID);

    // トツゲキ笛の音
    public static final RegistryObject<SoundEvent> CHARGING_HORN =
            register("charging_horn");

    // ピクミンホイッスルの音
    public static final RegistryObject<SoundEvent> PIKMIN_WHISTLE =
            register("pikmin_whistle");

    // 解散のときの音
    public static final RegistryObject<SoundEvent> PIKMIN_DISMISS =
            register("pikmin_dismiss");

    // ヒマジン笛の音
    public static final RegistryObject<SoundEvent> IDLERS_ALERT =
            register("idlers_alert");

    // 大地のエキスを使う音
    public static final RegistryObject<SoundEvent> NECTAR_USE =
            register("nectar_use");

    // ホームシック笛の音
    public static final RegistryObject<SoundEvent> HOMESICK_SIGNAL =
            register("homesick_signal");

    // 岩ピクミンの頭突きが当たった(軽い小キック。2種類)。FFmpeg で合成、sounds/rock_pikmin/
    public static final RegistryObject<SoundEvent> ROCK_HEADBUTT =
            register("rock_pikmin_headbutt");

    // 紫の衝撃波の音
    public static final RegistryObject<SoundEvent> PURPLE_SHOCK_HIT =
            register("purple_shock_hit");
    public static final RegistryObject<SoundEvent> PURPLE_SHOCK_GROUND =
            register("purple_shock_ground");

    // 色ごとの、投げたときの音(red_pikmin_throw など)
    public static final java.util.Map<PikminColor, RegistryObject<SoundEvent>> THROW =
            new java.util.EnumMap<>(PikminColor.class);

    // 色ごとの、突進のときの声(red_pikmin_charge など)
    public static final java.util.Map<PikminColor, RegistryObject<SoundEvent>> CHARGE =
            new java.util.EnumMap<>(PikminColor.class);

    // 色ごとの、ダメージを受けたときの声(red_pikmin_damage など)
    public static final java.util.Map<PikminColor, RegistryObject<SoundEvent>> DAMAGE =
            new java.util.EnumMap<>(PikminColor.class);

    // 色ごとの、呼ばれて連れ歩き状態になったときの音(red_pikmin_call など)
    public static final java.util.Map<PikminColor, RegistryObject<SoundEvent>> CALL =
            new java.util.EnumMap<>(PikminColor.class);

    // 色ごとの、死んだときの声(red_pikmin_death など)
    public static final java.util.Map<PikminColor, RegistryObject<SoundEvent>> DEATH =
            new java.util.EnumMap<>(PikminColor.class);

    // 色ごとの、パニックの声(red_pikmin_panic など。くり返し流す)。
    // ヒカリピクミンは、毒・ウィザー・火がすべて効かず、パニックにならないので、ない
    public static final java.util.Map<PikminColor, RegistryObject<SoundEvent>> PANIC =
            new java.util.EnumMap<>(PikminColor.class);

    static {
        for (PikminColor color : PikminColor.values()) {
            THROW.put(color, register(color.getId() + "_pikmin_throw"));
            CHARGE.put(color, register(color.getId() + "_pikmin_charge"));
            DAMAGE.put(color, register(color.getId() + "_pikmin_damage"));
            CALL.put(color, register(color.getId() + "_pikmin_call"));
            DEATH.put(color, register(color.getId() + "_pikmin_death"));
            if (color != PikminColor.GLOW) {
                PANIC.put(color, register(color.getId() + "_pikmin_panic"));
            }
        }
    }
    // ペレット草が咲いたときの音
    public static final RegistryObject<SoundEvent> PELLET_POSY_BLOOM =
            register("pellet_posy_bloom");

    // 野生のオニヨンを、初めて見つけたときの音
    public static final RegistryObject<SoundEvent> ONION_DISCOVERY =
            register("onion_discovery");

    // 大地のエキスを使った音(ピクミンがアップグレードする)
    public static final RegistryObject<SoundEvent> UPGRADE_PIKMIN =
            register("upgrade_pikmin");

    // ゲキカラスプレーを使った音
    public static final RegistryObject<SoundEvent> SPICY_SPRAY_USE =
            register("ultra_spicy_nectar_use");

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUNDS.register(name,
                () -> SoundEvent.createVariableRangeEvent(
                        new ResourceLocation(PikminCompanionsMod.MODID, name)));
    }
}