package com.pikmin.companions.client;

import com.pikmin.companions.GroovyLongLegsEntity;
import com.pikmin.companions.GroovySounds;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

// ダマグモインフェルノの戦闘BGM(画面側)。ユーザーの指定: ディスコのような音を出しながら戦う・足踏みのリズムに合わせる。
// 眠っている間 = 壊れたテレビのモールス信号、目が水色 = 盛り上がる前、黄 = 盛り上がった、赤 = 黄のテンポアップ。
// 休む・スプレーの間は音量をおさえる。ダマグモインフェルノについて動く(聞こえる範囲は sounds.json の attenuation_distance)。
// 拍をずらさないため、マイクラのくり返しは使わず、曲の始まりの時刻(GroovyLongLegsEntity.getMusicEpoch、世界の時刻)から
// 曲の長さ(LOOP_TICKS)ちょうどごとに流し直す。途中から見えたときは、すぐ流し始め、次の区切りで拍に合わせ直す
public class GroovyMusicSound extends AbstractTickableSoundInstance {

    // ---- ★音量 ----
    private static final float[] TRACK_VOLUME = {0.45F, 0.8F, 0.9F, 0.9F};   // 曲ごと(眠る・水色・黄・赤)。眠っている間は低く
    private static final float QUIET_FACTOR = 0.35F;   // 休む・スプレーの間は、この倍に
    private static final float FADE = 0.08F;           // 音量を変えるなめらかさ(1tick に目標へ近づく割合)
    private static final float START_VOLUME = 0.05F;   // 新しい曲の流し始めの音量(そこから上げる)
    // 曲の長さ(tick)。GroovyMusicSynth で作った長さ(眠る8秒・水色20.8秒・黄14.4秒・赤19.2秒)= 拍のぴったり整数倍
    private static final int[] LOOP_TICKS = {160, 416, 288, 384};

    public static final int TRACK_NONE = -1;

    private final GroovyLongLegsEntity entity;
    private final int track;
    private final long epoch;
    private boolean fadingOut = false;

    private GroovyMusicSound(GroovyLongLegsEntity entity, int track, long epoch, SoundEvent event, float startVolume) {
        super(event, SoundSource.HOSTILE, SoundInstance.createUnseededRandom());
        this.entity = entity;
        this.track = track;
        this.epoch = epoch;
        this.looping = false;   // くり返しは update で(拍をずらさないため)
        this.delay = 0;
        this.volume = startVolume;
        this.x = entity.getX();
        this.y = entity.getY() + 4.0D;
        this.z = entity.getZ();
    }

    @Override
    public void tick() {
        if (this.entity.isRemoved()) {
            this.stop();
            return;
        }
        this.x = this.entity.getX();
        this.y = this.entity.getY() + 4.0D;
        this.z = this.entity.getZ();
        float target = this.fadingOut ? 0.0F : TRACK_VOLUME[this.track] * (this.entity.isMusicQuiet() ? QUIET_FACTOR : 1.0F);
        this.volume += (target - this.volume) * FADE;
        if (this.fadingOut && this.volume < 0.01F) {
            this.stop();
        }
    }

    // ダマグモインフェルノから毎tick呼ぶ
    public static void update(GroovyLongLegsEntity entity) {
        int want = entity.getMusicTrack();
        long epoch = entity.getMusicEpoch();
        long now = entity.level().getGameTime();
        Object handle = entity.musicHandle;
        GroovyMusicSound current = handle instanceof GroovyMusicSound c && !c.isStopped() && !c.fadingOut ? c : null;
        if (want == TRACK_NONE) {
            if (current != null) {
                current.fadingOut = true;   // 倒された: ふわっと消す
            }
            return;
        }
        boolean sameTrack = current != null && current.track == want && current.epoch == epoch;
        if (sameTrack) {
            // 曲の長さの区切り(曲の始まりから LOOP_TICKS ごと)で、最初から流し直す
            long elapsed = now - epoch;
            if (elapsed > 0 && elapsed % LOOP_TICKS[want] == 0) {
                float vol = current.volume;
                current.stop();
                start(entity, want, epoch, vol);
            }
            return;
        }
        // 曲が変わった(または、まだ流れていない): 前の曲はふわっと消して、新しい曲を流し始める
        if (current != null) {
            current.fadingOut = true;
        }
        start(entity, want, epoch, START_VOLUME);
    }

    private static void start(GroovyLongLegsEntity entity, int track, long epoch, float volume) {
        SoundEvent event = switch (track) {
            case 1 -> GroovySounds.MUSIC_BLUE.get();
            case 2 -> GroovySounds.MUSIC_YELLOW.get();
            case 3 -> GroovySounds.MUSIC_RED.get();
            default -> GroovySounds.MUSIC_SLEEP.get();
        };
        GroovyMusicSound sound = new GroovyMusicSound(entity, track, epoch, event, volume);
        entity.musicHandle = sound;
        Minecraft.getInstance().getSoundManager().play(sound);
    }
}
