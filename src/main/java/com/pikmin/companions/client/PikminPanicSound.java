package com.pikmin.companions.client;

import com.pikmin.companions.PikminEntity;
import com.pikmin.companions.PikminSounds;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.registries.RegistryObject;

// パニック中のピクミンの声(画面側)。パニックが終わる(完治する)・死ぬ・見えなくなるまで、くり返し流す。
// ピクミンについて動く
public class PikminPanicSound extends AbstractTickableSoundInstance {

    // ★パニックの声の大きさ
    private static final float PANIC_VOLUME = 0.8F;

    private final PikminEntity pikmin;

    private PikminPanicSound(PikminEntity pikmin, SoundEvent event) {
        super(event, SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
        this.pikmin = pikmin;
        this.looping = true;   // 終わったら、すぐ最初から
        this.delay = 0;
        this.volume = PANIC_VOLUME;
        this.x = pikmin.getX();
        this.y = pikmin.getY();
        this.z = pikmin.getZ();
    }

    @Override
    public void tick() {
        if (!this.pikmin.isAlive() || this.pikmin.isRemoved() || !this.pikmin.isPanicking()) {
            this.stop();
            return;
        }
        this.x = this.pikmin.getX();
        this.y = this.pikmin.getY();
        this.z = this.pikmin.getZ();
    }

    // パニック中のピクミンから、毎tick呼ぶ。まだ流れていなければ、流し始める
    public static void ensurePlaying(PikminEntity pikmin) {
        if (pikmin.panicSoundHandle instanceof PikminPanicSound current && !current.isStopped()) {
            return;
        }
        RegistryObject<SoundEvent> event = PikminSounds.PANIC.get(pikmin.getPikminColor());
        if (event == null) {
            return;   // パニックの声がない色(ヒカリ)
        }
        PikminPanicSound sound = new PikminPanicSound(pikmin, event.get());
        pikmin.panicSoundHandle = sound;
        Minecraft.getInstance().getSoundManager().play(sound);
    }
}
