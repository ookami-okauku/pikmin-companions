package com.pikmin.companions;

import javax.annotation.Nullable;
import java.util.List;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

// ダマグモインフェルノ(Groovy Long Legs)。モデル・絵・アニメはユーザーの依頼で作った groovy_long_legs。
// 向きを変えずに、足の動きだけで動く(ダマグモキャノンと同じ)。
// 天井にくっついて眠る → プレイヤーが近づく・攻撃されると起きる(落ちて頭をぶつけ、回って立ち上がる)
// → プレイヤーへ歩いて近づく。歩き方: プレイヤーにいちばん近い足から、上から見て左回り(右前 → 左前 → 左後ろ → 右後ろ)に1本ずつ、
// 大きく足を上げて踏みつぶすように(ユーザーの指定)。
// 4〜5セット歩いたら止まって踏みつけ(足4本で1セット。ユーザーの指定)。踏みつけは、プレイヤーにいちばん近い足から時計回りに1セットずつ。
// 踏みつけを2セットしたら、休むか興奮スプレーを抽選(2回に1回は必ずスプレー)。
// 興奮スプレー(第2関節から吹き出す)のたびに、目の色が 青 → 黄 → 赤 に変わり、踏みつけが1段階速くなる(ユーザーの指定)。
// スプレーを引いたら、まずプレイヤーに近い足2本を大きく振り上げて踏みつけ、そのあと第3関節から頭の下の地面めがけてピンクのスプレー(ユーザーの指定)。
// 赤のときはスプレーをせず、大踏みつけのあと目が青に・速さが最初に戻る(ユーザーの指定)。
// 赤の段階の踏みつけと大踏みつけは、地面をゆらして、近くの mob とプレイヤーをジャンプさせて動かす(ユーザーの指定)。
// ダメージは頭がゆれるアニメを重ねる。倒されると、頭に異常が起きたように持ち上がってふるえ、目の色が 青→黄→赤 をくり返し、
// 頭が爆発して、時間差で脚が4本同時に蒸発する(ユーザーの指定)。起きている間は、ボスの体力バーを出す。音は GroovySounds。(落とすもの・出る場所は、このあと)
public class GroovyLongLegsEntity extends Monster implements GeoEntity, MultiBoxBody {

    // ---- ★ステータス ----
    public static final double MAX_HEALTH = 500.0D;            // 最大HP(ユーザーの指定)
    public static final double ARMOR = 4.0D;                   // 防御力

    // ---- ★大きさ(ブロック)。当たり判定は頭の幅で、地面から頭のてっぺんまで(足は細いので入れない) ----
    public static final float WIDTH = 4.3F;                    // 頭の幅(モデルの69px)
    public static final float HEIGHT = 7.2F;                   // 地面から頭のてっぺんまで(モデルの114px)
    // ★本体の箱(歩く・落ちる・段差を登るためだけ。頭の真下の地面にある。攻撃は当たらない。当たるのは頭と足の箱だけ = ユーザーの指定)
    public static final float CORE_WIDTH = 2.0F;               // 本体の箱の幅(1マスの穴に落ちない大きさ)
    public static final float CORE_HEIGHT = 2.0F;              // 本体の箱の高さ
    private static final double CULL_HALF_WIDTH = 7.5D;        // 描くかどうかを決める箱の横の半分(広げた足まで入るように)
    private static final double CULL_HEIGHT = 15.5D;           // 描くかどうかを決める箱の高さ(眠っているときの足先まで)

    // ---- ★起きる ----
    private static final double WAKE_RANGE = 10.0D;            // この距離にプレイヤーが来ると起きる(ブロック。ユーザーの指定: 近づいたら起きる)
    private static final int WAKE_UP_TICKS = 76;               // wake_up のアニメの長さ(3.8秒)
    // ★眠る姿の高さ合わせ(画面側): 眠るアニメは足の裏が床から SLEEP_REACH の高さに来る。真上の天井の高さに合わせて、体全体を上下にずらして描く
    public static final double SLEEP_REACH = 15.9D;            // 眠るアニメの、床から足の裏まで(ブロック。足先を2×1×2ブロックにしたので計算し直した)
    private static final int CEILING_SEARCH = 24;              // 天井を探す高さ(ブロック。これより高い・見つからないときは、ずらさない)
    private static final double SLEEP_SHIFT_MIN = -6.5D;       // 下へずらす限り(天井が低くても、頭が床にめりこまないように)
    private static final double SLEEP_SHIFT_MAX = 8.0D;        // 上へずらす限り
    private static final int CEILING_RECHECK = 20;             // 天井を調べ直す間かく(tick)
    private static final int WAKE_FALL_TICKS = 17;             // 起きるアニメで、天井からはなれて頭が地面に着くまで(0.85秒)。この間にずらしを0へ戻す
    // ★起きるアニメで体を2回転させるので、次のアニメへ切りかわるとき回転を0へ戻す時間をとても短くする(1tick かけると猛スピードで回って見える)
    private static final double BONE_RESET_TICKS = 0.001D;

    // ---- ★歩く(ユーザーの指定: ダマグモキャノンと同じ歩き方) ----
    private static final double CHASE_RANGE = 32.0D;           // この距離のプレイヤーへ近づく。遠いと、その場で待機
    private static final double STOP_DISTANCE = 6.0D;          // プレイヤーにここまで近づいたら止まる(横の距離、ブロック。足先は約5.6ブロック外)
    private static final int STEP_TICKS = 22;                  // 一歩のアニメの長さ(1.1秒)
    private static final int STEP_SLAM_TICK = 13;              // 一歩で足が地面に着く時刻(アニメの0.65秒)。ここまで体が進む
    private static final double STEP_LENGTH = 1.5D;            // 一歩で進む距離(ブロック)
    private static final float STEP_UP_HEIGHT = 1.0F;          // 登れる段差(ブロック)

    // ---- ★踏みつけ攻撃(ユーザーの指定) ----
    private static final int WALK_SETS_MIN = 4;                // 何セット歩いたら踏みつけるか(足4本で1セット)
    private static final int WALK_SETS_MAX = 5;
    private static final int STOMP_SETS = 2;                   // 1回の攻撃で、踏みつけを何セットするか(1セット = STOMPS_PER_SET 回)
    private static final int STOMPS_PER_SET = 4;
    private static final double STOMP_TICKS = 26.0D;           // 踏みつけのアニメの長さ(1.3秒、ふつうの速さのとき)
    private static final double STOMP_HIT_TICK = 15.0D;        // 足が地面に着く時刻(アニメの0.75秒)
    // ★曲の1拍の長さ(tick)。興奮の段階ごと(0 = 青・1 = 黄・2 = 赤。ユーザーの指定: スプレーのたびに1段階上がる、赤が最後)。
    //   踏みつけは曲のリズムに合わせる(ユーザーの指定): 1回の踏みつけ = STOMP_BEATS 拍、足が着く瞬間が拍の上に来る。
    //   13・9・6 tick = 92.3・133.3・200 BPM(曲は scratchpad の synth/GroovyMusicSynth.java。変えるときは曲も作り直す)
    public static final int[] BEAT_TICKS = {13, 9, 6};
    private static final int STOMP_BEATS = 2;
    private static final int ATTACK_COOLDOWN_TICKS = 40;       // 近くで止まって待機しているとき、踏みつけを始めるまで(tick)
    private static final double STOMP_REACH = 5.75D;           // 踏みつける足先の、体の真ん中からの距離(ブロック。モデルの足先の真ん中)
    private static final double STOMP_RADIUS = 2.0D;           // 足の下のダメージの範囲の半径(ブロック。足先 2×2ブロックに合わせた)
    private static final double STOMP_HIT_HEIGHT = 2.5D;       // 足の下のダメージの範囲の高さ(ブロック)
    private static final float STOMP_DAMAGE = 6.0F;            // プレイヤー・オッチン・見張り砲台へのダメージ(ユーザーの指定。6 = ハート3個)
    private static final float PIKMIN_CRUSH_DAMAGE = 1000.0F;  // ピクミンはつぶれる(岩ピクミンは平気)
    private static final float STOMP_VOLUME = 2.5F;
    private static final int STOMP_DUST = 40;                  // 足が着いたときの土けむりの数
    // ---- ★2本同時の大踏みつけ(赤のときにスプレーを引いたら) ----
    private static final int DOUBLE_TICKS = 36;                // stomp_double のアニメの長さ(1.8秒)
    private static final int DOUBLE_HIT_TICK = 22;             // 足が地面に着く時刻(アニメの1.1秒)
    private static final double DOUBLE_RADIUS = 2.4D;          // 足の下のダメージの範囲の半径(ブロック。ふつうの踏みつけより少し広い)
    private static final float DOUBLE_DAMAGE = 6.0F;           // プレイヤー・オッチン・見張り砲台へのダメージ
    private static final float DOUBLE_VOLUME = 3.5F;
    // ---- ★振り払い(ユーザーの指定: 起きたとき・大踏みつけで足が着いたとき。頭にくっついたピクミンが、足元に倒れる) ----
    private static final int SHAKE_STAND_UP_TICKS = 100;        // 振り払われたピクミンが起き上がるまで(tick。5秒、チャッピーと同じ)
    private static final double SHAKE_DROP_SPREAD = 0.12D;      // 落ちるときの横の速さ(小さいので、ほぼ真下 = 頭の下の足元に落ちる)
    // 頭の下のまわりのピクミンを吹き飛ばして倒す(ユーザーの指定。起きるときに頭を地面にぶつけた瞬間 WAKE_FALL_TICKS・大踏みつけの足が着いたとき)
    private static final double WAKE_FLING_RADIUS = 4.0D;       // 頭の真ん中から、この横の距離(ブロック)のピクミン
    private static final double WAKE_FLING_HEIGHT = 3.0D;       // 足もとから、この高さまで
    private static final double WAKE_FLING_SPEED = 0.8D;        // 吹き飛ばす強さ(横。クイーンチャッピーの振り払いと同じ)
    private static final double WAKE_FLING_UP = 0.5D;           // 吹き飛ばす強さ(上)
    // ---- ★ダメージがたまったときの形態変化(ユーザーの指定: クイーンチャッピーの振り払いくらいの頻度で、
    //      前倒しで大踏みつけ → 一呼吸 → スプレー → 目の色が1段階変わる) ----
    private static final float PHASE_DAMAGE_RATIO = 0.08F;      // ★始める、たまったダメージ(最大HPに対する割合。クイーンチャッピーと同じ 0.08 = 500 で40)
    private static final int SPRAY_PAUSE_TICKS = 20;            // ★大踏みつけのあと、スプレーまでの一呼吸(tick。20 = 1秒、待機のアニメ・頭の回転がゆっくり止まる)
    // プレイヤーのいる側(前・左・後ろ・右)と、その側の足2本(LEG_NAMES の番号)。アニメの名前の後ろの部分
    private static final String[] SIDE_NAMES = {"front", "left", "back", "right"};
    private static final int[][] SIDE_LEGS = {{0, 1}, {1, 2}, {2, 3}, {3, 0}};

    // ---- ★地面のゆれ(赤の段階の踏みつけ・大踏みつけ。ユーザーの指定: 近くの mob をジャンプさせて動かす) ----
    private static final double QUAKE_RADIUS = 8.0D;           // 足からこの距離の mob がゆれる(ブロック)
    private static final double QUAKE_JUMP = 0.55D;            // 上へとぶ速さ(ブロック/tick)
    private static final double QUAKE_PUSH = 0.45D;            // 足から外へ押される速さ(近いほど強い。ブロック/tick)
    private static final int QUAKE_PARTICLES = 30;             // 地面のゆれの土けむり

    // ---- ★休む・興奮スプレー ----
    private static final int REST_TICKS = 60;                  // 休む時間(tick。3秒。ここがスキ)
    private static final int SPRAY_TICKS = 32;                 // spray のアニメの長さ(1.6秒)
    private static final int SPRAY_AT_TICK = 10;               // 吹き出す時刻(アニメの0.5秒)。ここで目の色が変わり、速さが上がる
    private static final int SPRAY_PUFF_TICKS = 16;            // 霧を出し続ける時間(tick)
    private static final int SPRAY_STREAM_POINTS = 14;         // ひざから地面までの霧の筋の、つぶを置く数(1本・1tick あたり)
    private static final double SPRAY_GROUND_RADIUS = 3.0D;    // 頭の下の地面で、霧が広がる半径(ブロック)
    // スプレーを出す第3関節(すねの途中の関節。ユーザーの指定)の、体の真ん中からの距離と高さ(ブロック。モデルの値)
    private static final double SPRAY_JOINT_RADIUS = 107.6D / 16.0D;
    private static final double SPRAY_JOINT_HEIGHT = 106.0D / 16.0D;
    private static final org.joml.Vector3f SPRAY_COLOR = new org.joml.Vector3f(1.0F, 0.45F, 0.75F);   // スプレーの色(ピンクで固定。ユーザーの指定)
    private static final float SPRAY_VOLUME = 2.0F;
    // ★ピクミンの興奮状態(ユーザーの指定: スプレーを浴びたピクミンが、頭の下で円をえがいて踊る)
    private static final double SPRAY_EXCITE_RADIUS = 4.5D;    // スプレーがかかる範囲(頭の下の地面から、横の半径。ブロック)
    private static final double SPRAY_EXCITE_HEIGHT = 3.0D;    // スプレーがかかる高さ(地面から。ブロック)
    private static final double DANCE_RADIUS_YELLOW = 2.0D;    // 黄の段階: 頭の真下の円の半径(ブロック)
    // 赤の段階: 足が踏みつける位置の円(STOMP_REACH。つぶされることがある)
    private static final float[] DANCE_SPEED = {0.0F, 3.5F, 5.0F};   // 段階ごとの、円を回る速さ(1tick の角度)

    // ---- ★頭の回転(ユーザーの指定: スプレーのとき以外は、上下に動きながらくるくる回る。速さは目の色の段階で上がる) ----
    // 画面側だけ(GroovyLongLegsClient.Model が head の骨に足す)。段階ごとの、1tick に回る角度(度)
    private static final float[] HEAD_SPIN_DEGREES = {2.5F, 4.0F, 6.0F};   // ユーザーの指定でゆっくりに(赤 = 前の水色の速さ)
    private static final float HEAD_BOB_PIXELS = 2.5F;        // 上下のゆれの大きさ(モデルの px)
    private static final float HEAD_BOB_PER_SPIN = 2.0F;      // 1回転のあいだに、上下に何回ゆれるか
    private static final float HEAD_SPIN_EASE = 0.1F;         // 回り始め・止まるときの、なめらかさ(1tick に目標の速さへ近づく割合)

    // ---- ★ボスの体力バー(ダマグモキャノン・クイーンチャッピーと同じ。色は紺色の体に合わせて青) ----
    private static final double BOSS_BAR_RANGE = 48.0D;        // この距離のプレイヤーに、体力バーを見せる(起きている間)
    private static final int BOSS_BAR_UPDATE_INTERVAL = 10;    // 見せる人を見直す間かく(tick)

    // ---- ★ダメージ ----
    private static final int DAMAGE_ANIM_COOLDOWN = 20;        // ダメージのアニメ(0.5秒)を、次に流せるまで(tick。ピクミンが何匹で殴っても1秒に1回まで)
    private static final int HURT_SOUND_COOLDOWN = 6;          // ダメージの音の間かく(tick)
    private static final float HURT_VOLUME = 1.5F;             // ダメージの音(低いうなり)
    private static final float HURT_PITCH = 0.95F;

    // ---- ★倒される(death のアニメ 3.2秒。ユーザーの指定) ----
    private static final int DEATH_TOTAL_TICKS = 70;           // 倒されてから消えるまで(tick)
    public static final int DEATH_EYE_START = 8;               // 目の色を 青→黄→赤 と切りかえ始める時刻(頭が持ち上がったあと、アニメの0.4秒)
    public static final int DEATH_EYE_END = 40;                // 切りかえをやめる時刻(頭の爆発、アニメの2.0秒)
    public static final int DEATH_EYE_INTERVAL = 3;            // 目の色を切りかえる間かく(tick)
    private static final int DEATH_EXPLODE_TICK = 40;          // 頭が爆発する時刻(アニメの2.0秒)
    private static final int DEATH_AIRHORN_TICK = 5;           // エアホーン「ぷぷぷぷーん」を鳴らす時刻(ユーザーの指定。約1.75秒で、爆発の直前に終わる)
    private static final float AIRHORN_VOLUME = 3.0F;
    private static final double EXPLODE_HEIGHT = 5.4D;         // 爆発の真ん中の高さ(頭の真ん中、ブロック)
    private static final double EXPLODE_SPREAD = 2.0D;         // 火花・けむりの広がり(ブロック)
    private static final float EXPLODE_VOLUME = 3.0F;
    private static final int VANISH_START_TICK = 48;           // 脚が蒸発し始める時刻(アニメの2.4秒、4本同時)
    private static final int VANISH_END_TICK = 62;             // 湯気を出し終える時刻
    // 脚の湯気を出す点(足先・第3関節・ひざ・付け根の、体の真ん中からの距離と高さ。ブロック。モデルの値)
    private static final double[][] LEG_POINTS = {{92.0D / 16, 0.5D}, {107.6D / 16, 106.0D / 16}, {50.3D / 16, 146.0D / 16}, {12.0D / 16, 114.0D / 16}};

    // ---- ★音の大きさ(1.0 で16ブロック届く)。音は GroovySounds ----
    private static final float STEP_VOLUME = 2.0F;
    private static final float STEP_PITCH = 0.95F;
    private static final float WAKE_VOLUME = 3.0F;

    // 足の番号(左回りの順)。アニメの名前の後ろの部分
    private static final String[] LEG_NAMES = {"front_right", "front_left", "back_left", "back_right"};

    public enum State { SLEEP, WAKE_UP, IDLE, WALK, STOMP, REST, SPRAY, DOUBLE_STOMP, DEAD, SPRAY_WAIT }   // (SPRAY_WAIT = 大踏みつけのあと、スプレーまでの一呼吸。番号を変えないように後ろに足した)

    private static final EntityDataAccessor<Integer> STATE =
            SynchedEntityData.defineId(GroovyLongLegsEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FACING =
            SynchedEntityData.defineId(GroovyLongLegsEntity.class, EntityDataSerializers.INT);
    // いまの一歩(画面側でアニメを選ぶため): 一歩ごとに増える番号 × 4 + 足の番号
    private static final EntityDataAccessor<Integer> STEP =
            SynchedEntityData.defineId(GroovyLongLegsEntity.class, EntityDataSerializers.INT);
    // いまの踏みつけ(踏みつけごとに増える番号 × 4 + 足の番号)
    private static final EntityDataAccessor<Integer> STOMP =
            SynchedEntityData.defineId(GroovyLongLegsEntity.class, EntityDataSerializers.INT);
    // 2本同時の大踏みつけの側(SIDE_NAMES の番号)
    private static final EntityDataAccessor<Integer> DOUBLE_SIDE =
            SynchedEntityData.defineId(GroovyLongLegsEntity.class, EntityDataSerializers.INT);
    // 興奮の段階(0 = 青・1 = 黄・2 = 赤)。目の色と踏みつけの速さ
    private static final EntityDataAccessor<Integer> EXCITE =
            SynchedEntityData.defineId(GroovyLongLegsEntity.class, EntityDataSerializers.INT);
    // 曲の始まりの時刻(世界の時刻)。踏みつけを曲の拍に合わせるため、画面側にも伝える
    private static final EntityDataAccessor<Long> MUSIC_EPOCH =
            SynchedEntityData.defineId(GroovyLongLegsEntity.class, EntityDataSerializers.LONG);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final net.minecraft.server.level.ServerBossEvent bossEvent = new net.minecraft.server.level.ServerBossEvent(this.getDisplayName(),
            net.minecraft.world.BossEvent.BossBarColor.BLUE, net.minecraft.world.BossEvent.BossBarOverlay.PROGRESS);

    private int stateTicks = 0;          // いまの状態になってからの経過tick(サーバー側)
    private int stepCount = 0;
    private int stepLeg = 0;             // いま動かしている足(LEG_NAMES の番号)
    private int stepTick = 0;            // いまの一歩の経過tick
    private Vec3 stepVelocity = Vec3.ZERO;
    private int stepsBeforeStomp = 0;    // 踏みつけに移るまでの、のこりの歩数
    private int stompCount = 0;
    private int stompsLeft = 0;          // この攻撃の、のこりの踏みつけ
    private int stompLeg = 0;
    private int stompTick = 0;           // いまの踏みつけの経過(tick)
    private int pendingAction = 0;       // 曲の拍に合わせて始めるのを待っているもの(0 = なし・1 = 踏みつけ・2 = 大踏みつけ)
    private int pendingDelay = 0;        // あと何tick 待つか
    private boolean stompHit = false;    // いまの踏みつけで、もう足が着いたか
    private boolean lastWasRest = false; // 前回の抽選が休みだったか(つぎは必ずスプレー)
    private float phaseDamage = 0.0F;    // 前の形態変化(スプレー)から受けたダメージ(保存する)
    private boolean phaseSprayPending = false; // ダメージがたまった: 前倒しの大踏みつけ → スプレーを待っている(保存する)
    private int attackCooldown = 0;
    private int deathTicks = 0;
    private int lastDamageAnimTick = -1000;
    private int lastHurtSoundTick = -1000;
    // 画面側: アニメの切りかえを見張る
    private State lastAnimState = State.SLEEP;
    private int lastAnimStep = -1;
    private int lastAnimStomp = -1;
    // 画面側で流しているディスコの曲(client/GroovyMusicSound が使う。サーバー側では使わない)
    public Object musicHandle = null;
    // 画面側: 頭の回転(度)と、いまの回る速さ
    private float headSpin = 0.0F;
    private float headSpinO = 0.0F;
    private float headSpinSpeed = 0.0F;
    // 画面側: 眠る姿のずらし
    private double ceilingShift = 0.0D;
    private int wakeStartTick = -1000;

    public GroovyLongLegsEntity(EntityType<? extends GroovyLongLegsEntity> type, Level level) {
        super(type, level);
        this.xpReward = 40;
        this.setMaxUpStep(STEP_UP_HEIGHT);
        this.setPersistenceRequired();
        // 頭と足の当たり判定(体の一部)。番号は本体の番号のすぐあと(クイーンチャッピー・エンダードラゴンと同じやり方)
        this.parts = new GroovyLongLegsPart[BOX_COUNT];
        for (int i = 0; i < BOX_COUNT; i++) {
            this.parts[i] = new GroovyLongLegsPart(this, i);
        }
        this.setId(ENTITY_COUNTER.getAndAdd(this.parts.length + 1) + 1);
        this.refreshBoxes();
    }

    @Override
    public void setId(int id) {
        super.setId(id);
        if (this.parts != null) {
            for (int i = 0; i < this.parts.length; i++) {
                this.parts[i].setId(id + i + 1);
            }
        }
    }

    @Override
    public boolean isMultipartEntity() {
        return true;
    }

    @Override
    public net.minecraftforge.entity.PartEntity<?>[] getParts() {
        return this.parts;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, MAX_HEALTH)
                .add(Attributes.ARMOR, ARMOR)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)            // ふつうの歩き方は使わない(一歩ずつ自分で動かす)
                .add(Attributes.FOLLOW_RANGE, CHASE_RANGE)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(STATE, State.SLEEP.ordinal());
        this.entityData.define(FACING, Direction.SOUTH.get2DDataValue());
        this.entityData.define(STEP, 0);
        this.entityData.define(STOMP, 0);
        this.entityData.define(EXCITE, 0);
        this.entityData.define(DOUBLE_SIDE, 0);
        this.entityData.define(MUSIC_EPOCH, 0L);
    }

    // 興奮の段階(0 = 青・1 = 黄・2 = 赤)
    public int getExcite() {
        return Mth.clamp(this.entityData.get(EXCITE), 0, BEAT_TICKS.length - 1);
    }

    // 興奮の段階を変える(曲が変わるので、曲の始まりの時刻も変える)
    private void setExcite(int level) {
        this.entityData.set(EXCITE, Mth.clamp(level, 0, BEAT_TICKS.length - 1));
        this.restartMusicClock();
    }

    // 曲の始まりの時刻(世界の時刻 getGameTime。画面側もこの時刻から曲の拍を数える)
    private void restartMusicClock() {
        this.entityData.set(MUSIC_EPOCH, this.level().getGameTime());
    }

    public long getMusicEpoch() {
        return this.entityData.get(MUSIC_EPOCH);
    }

    // 1回の踏みつけの長さ(tick)= 2拍
    private int stompPeriod() {
        return BEAT_TICKS[this.getExcite()] * STOMP_BEATS;
    }

    // 踏みつけのアニメの再生の速さ(アニメ 1.3秒を、1回の踏みつけの長さに合わせる)
    private double stompSpeed() {
        return STOMP_TICKS / this.stompPeriod();
    }

    // 足が地面に着くのは、踏みつけを始めてから何tick 後か
    private int stompHitTick() {
        return (int) Math.round(STOMP_HIT_TICK / this.stompSpeed());
    }

    // 「start から hitAfter tick 後」が曲の拍の上に来るまで、あと何tick 待てばよいか
    private int ticksUntilOnBeat(int hitAfter) {
        int beat = BEAT_TICKS[this.getExcite()];
        long phase = this.level().getGameTime() + hitAfter - this.getMusicEpoch();
        return (int) Math.floorMod(-phase, (long) beat);
    }

    @Override
    protected void registerGoals() {
    }

    // ---- 状態 ----

    public State getState() {
        int i = this.entityData.get(STATE);
        State[] all = State.values();
        return i >= 0 && i < all.length ? all[i] : State.IDLE;
    }

    private void setState(State state) {
        this.entityData.set(STATE, state.ordinal());
        this.stateTicks = 0;
        this.refreshDimensions();
    }

    private void keepDimensions() {
        if (Math.abs(this.getBbHeight() - CORE_HEIGHT) > 0.01F || Math.abs(this.getBbWidth() - CORE_WIDTH) > 0.01F) {
            this.refreshDimensions();
        }
    }

    public Direction getFacing() {
        return Direction.from2DDataValue(this.entityData.get(FACING));
    }

    private void setFacing(Direction dir) {
        this.entityData.set(FACING, dir.get2DDataValue());
        this.lockRotation();
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (STATE.equals(key)) {
            this.refreshDimensions();
            if (this.level().isClientSide && this.getState() == State.WAKE_UP) {
                this.wakeStartTick = this.tickCount;
            }
        }
    }

    // 画面側: 頭を回す。起きて動いている間だけ(眠る・起きる・スプレー・倒されたときは止める。スプレーのあとは、その向きから続ける)
    private void tickHeadSpin() {
        State s = this.getState();
        boolean spin = s == State.IDLE || s == State.WALK || s == State.STOMP || s == State.REST || s == State.DOUBLE_STOMP;
        float target = spin ? HEAD_SPIN_DEGREES[this.getExcite()] : 0.0F;
        if (s == State.SPRAY || s == State.DEAD || s == State.SLEEP || s == State.WAKE_UP) {
            this.headSpinSpeed = 0.0F;   // スプレーなどは、すぐ止める
        } else {
            this.headSpinSpeed += (target - this.headSpinSpeed) * HEAD_SPIN_EASE;
        }
        this.headSpinO = this.headSpin;
        this.headSpin += this.headSpinSpeed;
        if (this.headSpin >= 360.0F) {
            this.headSpin -= 360.0F;
            this.headSpinO -= 360.0F;
        }
    }

    // 画面側: いま流す曲(ユーザーの指定)。-1 = なし(起きる途中・倒された)、0 = 眠る、1〜3 = 目の色(水色・黄・赤)
    public int getMusicTrack() {
        State s = this.getState();
        if (s == State.DEAD || s == State.WAKE_UP || this.isDeadOrDying()) {
            return -1;
        }
        if (s == State.SLEEP) {
            return 0;
        }
        return 1 + this.getExcite();
    }

    // 画面側: 曲の音量をおさえるか(休む・スプレーの間。ユーザーの指定)
    public boolean isMusicQuiet() {
        State s = this.getState();
        return s == State.REST || s == State.SPRAY || s == State.SPRAY_WAIT;
    }

    // 画面側: 頭の回転(ラジアン)
    public float getHeadSpin(float partialTick) {
        return Mth.lerp(partialTick, this.headSpinO, this.headSpin) * Mth.DEG_TO_RAD;
    }

    // 画面側: 頭の上下のゆれ(モデルの px)。回っている速さに合わせて大きく(止まっていれば0)
    public float getHeadBob(float partialTick) {
        float maxSpeed = HEAD_SPIN_DEGREES[0];
        float amount = Mth.clamp(this.headSpinSpeed / maxSpeed, 0.0F, 1.0F);
        float angle = Mth.lerp(partialTick, this.headSpinO, this.headSpin) * Mth.DEG_TO_RAD * HEAD_BOB_PER_SPIN;
        return Mth.sin(angle) * HEAD_BOB_PIXELS * amount;
    }

    // 画面側: 眠る姿を上下にずらす量(ブロック)。眠っている間は天井に合わせ、起きて落ちる間に0へ戻す
    public double getSleepShift(float partialTick) {
        State s = this.getState();
        if (s == State.SLEEP) {
            return this.ceilingShift;
        }
        if (s == State.WAKE_UP) {
            double t = (this.tickCount - this.wakeStartTick + partialTick) / WAKE_FALL_TICKS;
            return this.ceilingShift * Mth.clamp(1.0D - t, 0.0D, 1.0D);
        }
        return 0.0D;
    }

    // 画面側: 真上の天井を探して、足の裏が天井につくように、ずらす量を決める
    private void updateCeilingShift() {
        net.minecraft.core.BlockPos base = this.blockPosition();
        for (int dy = 2; dy <= CEILING_SEARCH; dy++) {
            net.minecraft.core.BlockPos p = base.above(dy);
            if (!this.level().getBlockState(p).getCollisionShape(this.level(), p).isEmpty()) {
                double ceiling = p.getY() - this.getY();
                this.ceilingShift = Mth.clamp(ceiling - SLEEP_REACH, SLEEP_SHIFT_MIN, SLEEP_SHIFT_MAX);
                return;
            }
        }
        this.ceilingShift = 0.0D;
    }

    // 大きな体なので、壁・天井に埋まっても窒息しない(眠る姿は天井にくっつく)。押しつぶし(圧死)もなし
    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL)
                || source.is(net.minecraft.world.damagesource.DamageTypes.CRAMMING)
                || super.isInvulnerableTo(source);
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return EntityDimensions.scalable(CORE_WIDTH, CORE_HEIGHT);   // 本体の箱(攻撃の当たり判定は頭と足の箱)
    }

    // 目の高さ = 頭の真ん中(見張り砲台など、見えているかを調べるとき頭を見る)
    @Override
    protected float getStandingEyeHeight(Pose pose, EntityDimensions dimensions) {
        return (float) HEAD_CENTER;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return new AABB(this.getX() - CULL_HALF_WIDTH, this.getY(), this.getZ() - CULL_HALF_WIDTH,
                this.getX() + CULL_HALF_WIDTH, this.getY() + CULL_HEIGHT, this.getZ() + CULL_HALF_WIDTH);
    }

    // ---- 当たり判定(ユーザーの指定: 頭と足だけ) ----
    // 本体の箱(CORE_*)は、歩く・落ちる・段差を登るためだけ。攻撃は当たらない(isPickable が false。ピクミン・オッチンの当たりにも使わない)。
    // 当たるのは、頭の箱(0番)と、4本の足にそって並べた小さな箱(1番から、足ごとに LEG_BOXES_PER_LEG 個。最後が足先)だけ。
    // 箱は GroovyLongLegsPart(Forge の PartEntity)。ピクミン・オッチンの当たりは MultiBoxBody(EmpressBulblaxEntity.hitsIn・touches)。
    // 足の箱は、立っているときの足の形(LEG_POINTS)に合わせて置く(足を上げている間も、箱は動かない)。
    // 眠っている間・起きる途中は頭だけ(眠る姿に合わせて上へずらす)。倒されたあとは、どれも当たらない。
    // 足に当たったときは、ダメージを LEG_DAMAGE_RATIO 倍にする(ユーザーの指定。hurt)

    public static final float LEG_DAMAGE_RATIO = 0.5F;         // ★足に当たったときのダメージの倍率(ユーザーの指定: 頭より少なく)
    private static final double HEAD_HALF = WIDTH * 0.5D;      // 頭の箱の横の半分(ブロック)
    private static final double HEAD_BOTTOM = 46.0D / 16.0D;   // 頭の下(モデルの y46)
    private static final double HEAD_TOP = HEIGHT;             // 頭のてっぺん(モデルの y114)
    private static final double HEAD_CENTER = (HEAD_BOTTOM + HEAD_TOP) * 0.5D;
    private static final double LEG_HALF_THICK = 0.5D;         // ★足の箱の太さの半分(ももは14px・すねは12px。当てやすいように少し太め)
    private static final double LEG_PIECE_LENGTH = 1.5D;       // ★足の箱1つが受け持つ足の長さ(ブロック。小さいほど足の形に近い)
    private static final double FOOT_HALF = 1.0D;              // 足先の箱の横の半分(足先は2×1×2ブロック)
    private static final double FOOT_HEIGHT = 1.0D;            // 足先の箱の高さ
    private static final double SLEEP_HEAD_RAISE = 66.0D / 16.0D;   // 眠るアニメで体を上げる高さ(SLEEP_RAISE 66px)
    // 足の箱の形: {外への距離0, 高さ0, 外への距離1, 高さ1}(足の向きにそった面で)。LEG_POINTS の線を LEG_PIECE_LENGTH ごとに分ける
    private static final double[][] LEG_PIECES = buildLegPieces();
    public static final int LEG_BOXES_PER_LEG = LEG_PIECES.length + 1;   // 最後の1つは足先
    private static final int BOX_COUNT = 1 + 4 * LEG_BOXES_PER_LEG;

    private final GroovyLongLegsPart[] parts;
    private final AABB[] boxes = new AABB[BOX_COUNT];
    private final boolean[] boxActive = new boolean[BOX_COUNT];
    private int partHit = -1;   // 体の一部から伝わったダメージの、箱の番号(hurt の間だけ)

    private static double[][] buildLegPieces() {
        java.util.List<double[]> out = new java.util.ArrayList<>();
        for (int i = 0; i < LEG_POINTS.length - 1; i++) {
            double r0 = LEG_POINTS[i][0];
            double h0 = LEG_POINTS[i][1];
            double r1 = LEG_POINTS[i + 1][0];
            double h1 = LEG_POINTS[i + 1][1];
            int n = Math.max(1, (int) Math.ceil(Math.hypot(r1 - r0, h1 - h0) / LEG_PIECE_LENGTH));
            for (int k = 0; k < n; k++) {
                double a = k / (double) n;
                double b = (k + 1) / (double) n;
                out.add(new double[]{Mth.lerp(a, r0, r1), Mth.lerp(a, h0, h1), Mth.lerp(b, r0, r1), Mth.lerp(b, h0, h1)});
            }
        }
        return out.toArray(new double[0][]);
    }

    // 頭の高さのずらし(眠っている間は天井のほうへ。起きて落ちる間に0へ戻す)
    private double headLift() {
        State s = this.getState();
        double full = SLEEP_HEAD_RAISE + this.ceilingShift;
        if (s == State.SLEEP) {
            return full;
        }
        if (s == State.WAKE_UP) {
            int t = this.level().isClientSide ? this.tickCount - this.wakeStartTick : this.stateTicks;
            return full * Mth.clamp(1.0D - t / (double) WAKE_FALL_TICKS, 0.0D, 1.0D);
        }
        return 0.0D;
    }

    // 頭と足の箱を、いまの位置・状態に合わせて置き直す(両側、毎tick)
    private void refreshBoxes() {
        Vec3 pos = this.position();
        State s = this.getState();
        boolean dead = this.isDeadOrDying() || s == State.DEAD;
        boolean legs = !dead && s != State.SLEEP && s != State.WAKE_UP;
        double lift = this.headLift();
        this.boxes[0] = new AABB(pos.x - HEAD_HALF, pos.y + HEAD_BOTTOM + lift, pos.z - HEAD_HALF,
                pos.x + HEAD_HALF, pos.y + HEAD_TOP + lift, pos.z + HEAD_HALF);
        this.boxActive[0] = !dead;
        for (int leg = 0; leg < LEG_NAMES.length; leg++) {
            Vec3 d = this.legDirection(leg);
            int base = 1 + leg * LEG_BOXES_PER_LEG;
            for (int k = 0; k < LEG_PIECES.length; k++) {
                double[] p = LEG_PIECES[k];
                double x0 = pos.x + d.x * p[0];
                double z0 = pos.z + d.z * p[0];
                double x1 = pos.x + d.x * p[2];
                double z1 = pos.z + d.z * p[2];
                this.boxes[base + k] = new AABB(Math.min(x0, x1) - LEG_HALF_THICK, pos.y + Math.min(p[1], p[3]) - LEG_HALF_THICK,
                        Math.min(z0, z1) - LEG_HALF_THICK, Math.max(x0, x1) + LEG_HALF_THICK,
                        pos.y + Math.max(p[1], p[3]) + LEG_HALF_THICK, Math.max(z0, z1) + LEG_HALF_THICK);
                this.boxActive[base + k] = legs;
            }
            Vec3 foot = pos.add(d.scale(LEG_POINTS[0][0]));
            this.boxes[base + LEG_PIECES.length] = new AABB(foot.x - FOOT_HALF, pos.y, foot.z - FOOT_HALF,
                    foot.x + FOOT_HALF, pos.y + FOOT_HEIGHT, foot.z + FOOT_HALF);
            this.boxActive[base + LEG_PIECES.length] = legs;
        }
        if (this.parts != null) {
            for (GroovyLongLegsPart part : this.parts) {
                part.refreshBox();
            }
        }
    }

    // その番号の箱(体の一部が使う。まだ作っていなければ null)
    @Nullable
    public AABB boxAt(int index) {
        return index >= 0 && index < BOX_COUNT ? this.boxes[index] : null;
    }

    public boolean isBoxActive(int index) {
        return index >= 0 && index < BOX_COUNT && this.boxActive[index] && this.boxes[index] != null;
    }

    // その範囲に、頭か足の箱が触れているか(ピクミン・オッチンの当たり)
    @Override
    public boolean bodyIntersects(AABB area) {
        for (int i = 0; i < BOX_COUNT; i++) {
            if (this.isBoxActive(i) && this.boxes[i].intersects(area)) {
                return true;
            }
        }
        return false;
    }

    // その場所にいちばん近い箱の番号(0 = 頭、1から = 足)
    public int closestBoxIndex(Vec3 pos) {
        int best = 0;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < BOX_COUNT; i++) {
            if (!this.isBoxActive(i)) {
                continue;
            }
            double d = this.boxes[i].distanceToSqr(pos);
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }

    // その場所から、いちばん近い頭か足の箱までの距離の2乗(バクダン岩の爆発)
    public double distanceToBodySqr(Vec3 pos) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i < BOX_COUNT; i++) {
            if (this.isBoxActive(i)) {
                best = Math.min(best, this.boxes[i].distanceToSqr(pos));
            }
        }
        return best;
    }

    // 頭の箱
    public AABB headBox() {
        return this.boxes[0];
    }

    // 頭の真ん中(見張り砲台がねらう所)
    public Vec3 headCenter() {
        return this.boxes[0].getCenter();
    }

    // 投げたピクミンが、頭に当たったか(足に当たったピクミンは、くっつかずに落ちる)
    public boolean hitsHead(AABB area) {
        return this.isBoxActive(0) && this.boxes[0].intersects(area);
    }

    // その場所からいちばん近い足先の、地面の位置(地面を歩いて攻撃するピクミン・オッチンが向かう所)
    public Vec3 nearestFoot(Vec3 from) {
        Vec3 best = this.position();
        double bestDist = Double.MAX_VALUE;
        for (int leg = 0; leg < LEG_NAMES.length; leg++) {
            Vec3 foot = this.position().add(this.legDirection(leg).scale(LEG_POINTS[0][0]));
            double d = foot.distanceToSqr(from);
            if (d < bestDist) {
                bestDist = d;
                best = foot;
            }
        }
        return best;
    }

    // 体の一部(GroovyLongLegsPart)に当たったダメージ: どの箱に当たったかを覚えてから、ふつうのダメージへ
    public boolean hurtFromPart(int index, DamageSource source, float amount) {
        this.partHit = index;
        try {
            return this.hurt(source, amount);
        } finally {
            this.partHit = -1;
        }
    }

    // 足に当たったか: 体の一部から来たならその箱、ほかは当てたもの(ピクミン・弾・バクダン岩など)にいちばん近い箱で決める
    private boolean isLegHit(DamageSource source) {
        int index = this.partHit;
        if (index < 0) {
            Entity direct = source.getDirectEntity();
            if (direct == null || direct == this) {
                return false;
            }
            index = this.closestBoxIndex(direct.getBoundingBox().getCenter());
        }
        return index > 0;
    }

    // 本体の箱には、攻撃が当たらない(当たるのは頭と足の箱 = 体の一部)
    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public double getBoneResetTime() {
        return BONE_RESET_TICKS;
    }

    // ---- 向きを変えない ----

    private void lockRotation() {
        float yaw = this.getFacing().toYRot();
        this.setYRot(yaw);
        this.yRotO = yaw;
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
        this.yHeadRot = yaw;
        this.yHeadRotO = yaw;
        this.setXRot(0.0F);
    }

    @Override
    protected float tickHeadTurn(float yaw, float amount) {
        this.lockRotation();
        return amount;
    }

    // 出したとき: いちばん近いプレイヤーのほうを向く(東西南北のどれか)。眠った状態で出る
    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason,
                                        @Nullable SpawnGroupData data, @Nullable CompoundTag tag) {
        SpawnGroupData result = super.finalizeSpawn(level, difficulty, reason, data, tag);
        Player near = level.getNearestPlayer(this, 64.0D);
        float yaw = this.getYRot();
        if (near != null) {
            yaw = (float) (Mth.atan2(near.getZ() - this.getZ(), near.getX() - this.getX()) * (180.0D / Math.PI)) - 90.0F;
        }
        this.setFacing(Direction.fromYRot(yaw));
        this.setState(State.SLEEP);
        return result;
    }

    // どうくつのボスとして出すとき: 決めた向きで、眠った状態にする
    public void setupAsCaveBoss(Direction facing) {
        this.setFacing(facing);
        this.setState(State.SLEEP);
        this.setPersistenceRequired();
    }

    // ---- 押されない・ノックバックしない・落ちてもダメージなし ----

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(Entity entity) {
    }

    @Override
    public void push(double x, double y, double z) {
    }

    @Override
    public void knockback(double strength, double x, double z) {
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    // 移動: 一歩の、足を上げてから地面に着くまで(STEP_SLAM_TICK)だけ横に動く
    @Override
    public void travel(Vec3 input) {
        Vec3 v = this.getDeltaMovement();
        Vec3 step = (!this.level().isClientSide && this.getState() == State.WALK && this.stepTick < this.walkSlamTick())
                ? this.stepVelocity : Vec3.ZERO;
        this.setDeltaMovement(step.x, v.y, step.z);
        super.travel(Vec3.ZERO);
    }

    // ---- 毎tick ----

    @Override
    public void tick() {
        super.tick();
        this.lockRotation();
        this.keepDimensions();
        // 眠る姿の高さ合わせ(頭の当たり判定も合わせるので、サーバーでも調べる)
        if (this.getState() == State.SLEEP && (this.tickCount % CEILING_RECHECK == 1 || this.tickCount < 3)) {
            this.updateCeilingShift();
        }
        this.refreshBoxes();
        if (this.level().isClientSide) {
            this.tickHeadSpin();
            net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT, () -> () ->
                    com.pikmin.companions.client.GroovyMusicSound.update(this));
            return;
        }
        if (this.isDeadOrDying()) {
            return;
        }
        this.stateTicks++;
        if (this.tickCount % BOSS_BAR_UPDATE_INTERVAL == 0) {
            this.updateBossBarPlayers();
        }
        this.bossEvent.setProgress(this.getHealth() / this.getMaxHealth());
        this.checkPhaseThreshold();
        switch (this.getState()) {
            case SLEEP -> {
                if (this.findTarget(WAKE_RANGE) != null) {
                    this.wakeUp();
                }
            }
            case WAKE_UP -> {
                if (this.stateTicks == WAKE_FALL_TICKS) {
                    this.flingAroundHead();   // 頭を地面にぶつけた: 頭の下のピクミンを吹き飛ばす(ユーザーの指定)
                }
                if (this.stateTicks >= WAKE_UP_TICKS) {
                    this.setState(State.IDLE);
                    this.restartMusicClock();   // 立ち上がり終わったら、盛り上がる前のディスコが始まる(起きる途中は流さない。ユーザーの指定)
                }
            }
            case IDLE -> this.tickIdle();
            case WALK -> this.tickWalk();
            case STOMP -> this.tickStomp();
            case REST -> {
                if (this.startPhaseDoubleStomp()) {
                    break;   // 体力が減った: 休みをやめて、前倒しの大踏みつけ
                }
                if (this.stateTicks >= REST_TICKS) {
                    this.finishAttack();
                }
            }
            case SPRAY -> this.tickSpray();
            case DOUBLE_STOMP -> this.tickDoubleStomp();
            case SPRAY_WAIT -> {
                if (this.stateTicks >= SPRAY_PAUSE_TICKS) {
                    this.setState(State.SPRAY);
                }
            }
            default -> {
            }
        }
    }

    private void wakeUp() {
        this.setState(State.WAKE_UP);
        // 眠っている頭にくっついていたピクミンは、振り払われて足元に倒れる(ユーザーの指定)
        this.shakeOffLatched();
        this.playHostileSound(GroovySounds.WAKE.get(), WAKE_VOLUME, 1.0F);
    }

    // 振り払い: 頭にくっついているピクミンを落として、倒す(SHAKE_STAND_UP_TICKS で起き上がって、また戦う)。
    // 吹き飛ばさず、ほぼ真下(頭の下 = 足元)へ落とす(ユーザーの指定)。落ちるダメージはピクミンにはない
    private void shakeOffLatched() {
        List<PikminEntity> list = this.level().getEntitiesOfClass(PikminEntity.class, this.getBoundingBoxForCulling().inflate(2.0D),
                p -> p.isAlive() && p.getLatchTarget() == this);
        for (PikminEntity p : list) {
            double angle = this.random.nextDouble() * Math.PI * 2.0D;
            p.knockDown(SHAKE_STAND_UP_TICKS, this);   // くっつきも、ここではなれる
            p.setDeltaMovement(Math.cos(angle) * SHAKE_DROP_SPREAD, 0.0D, Math.sin(angle) * SHAKE_DROP_SPREAD);
            p.hurtMarked = true;
            p.hasImpulse = true;
        }
        if (!list.isEmpty()) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.HOSTILE, 2.0F, 0.5F);
        }
    }

    // ダメージがたまったか見る。たまったら、前倒しの大踏みつけ → 一呼吸 → スプレーを予約する(クイーンチャッピーの振り払いと同じ頻度)
    private void checkPhaseThreshold() {
        State s = this.getState();
        if (s == State.SLEEP || s == State.WAKE_UP || s == State.DEAD || this.phaseSprayPending) {
            return;
        }
        if (this.phaseDamage >= this.getMaxHealth() * PHASE_DAMAGE_RATIO) {
            this.phaseDamage = 0.0F;
            this.phaseSprayPending = true;
        }
    }

    // 頭の下のまわりのピクミンを、外へ吹き飛ばして倒す(5秒で起き上がって、また戦う)。
    // 起きるときに頭を地面にぶつけた瞬間と、大踏みつけの足が着いたとき(ユーザーの指定)。倒れている子(足元に落ちた子)は飛ばさない
    private void flingAroundHead() {
        AABB area = new AABB(this.getX() - WAKE_FLING_RADIUS, this.getY() - 1.0D, this.getZ() - WAKE_FLING_RADIUS,
                this.getX() + WAKE_FLING_RADIUS, this.getY() + WAKE_FLING_HEIGHT, this.getZ() + WAKE_FLING_RADIUS);
        List<PikminEntity> list = this.level().getEntitiesOfClass(PikminEntity.class, area,
                p -> p.isAlive() && !p.isPassenger() && !p.isDowned());
        boolean any = false;
        for (PikminEntity p : list) {
            double dx = p.getX() - this.getX();
            double dz = p.getZ() - this.getZ();
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist > WAKE_FLING_RADIUS) {
                continue;
            }
            double angle = dist < 0.01D ? this.random.nextDouble() * Math.PI * 2.0D : Math.atan2(dz, dx);
            p.knockDown(SHAKE_STAND_UP_TICKS, this);
            p.setDeltaMovement(Math.cos(angle) * WAKE_FLING_SPEED, WAKE_FLING_UP, Math.sin(angle) * WAKE_FLING_SPEED);
            p.hurtMarked = true;
            p.hasImpulse = true;
            any = true;
        }
        if (any) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.HOSTILE, 2.0F, 0.5F);
        }
    }

    // 予約された前倒しの大踏みつけを始める(始めたら true)。歩く一歩・踏みつけ1回の区切り、待機・休みのときに呼ぶ。
    // もう大踏みつけを待っているときは、そのまま(終わったら必ずスプレーになる)
    private boolean startPhaseDoubleStomp() {
        if (!this.phaseSprayPending || this.pendingAction == 2) {
            return false;
        }
        this.stepVelocity = Vec3.ZERO;
        this.stepsBeforeStomp = 0;
        this.startDoubleStomp();
        return true;
    }

    private void playHostileSound(SoundEvent sound, float volume, float pitch) {
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(), sound, SoundSource.HOSTILE, volume, pitch);
    }

    @Nullable
    private Player findTarget(double range) {
        return this.level().getNearestPlayer(this.getX(), this.getY(), this.getZ(), range,
                EntitySelector.NO_CREATIVE_OR_SPECTATOR);
    }

    private double horizontalDistanceTo(Entity e) {
        double dx = e.getX() - this.getX();
        double dz = e.getZ() - this.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ---- 歩く ----

    private void tickIdle() {
        if (this.startPhaseDoubleStomp()) {
            return;   // 体力が減った: ふつうの踏みつけを待っていても、前倒しの大踏みつけにする
        }
        if (this.pendingAction != 0) {
            // 曲の拍に合わせて始めるのを待っている
            if (this.pendingDelay-- > 0) {
                return;
            }
            int action = this.pendingAction;
            this.pendingAction = 0;
            if (action == 1) {
                this.beginStomps();
            } else {
                this.beginDoubleStomp();
            }
            return;
        }
        if (this.attackCooldown > 0) {
            this.attackCooldown--;
        }
        Player target = this.findTarget(CHASE_RANGE);
        if (target == null) {
            return;
        }
        if (this.horizontalDistanceTo(target) > STOP_DISTANCE) {
            // 歩き始め: プレイヤーにいちばん近い足から。何セット歩いたら踏みつけるかも、ここで決める
            if (this.stepsBeforeStomp <= 0) {
                int sets = WALK_SETS_MIN + this.random.nextInt(WALK_SETS_MAX - WALK_SETS_MIN + 1);
                this.stepsBeforeStomp = sets * LEG_NAMES.length;
            }
            this.stepLeg = this.nearestLeg(target);
            this.setState(State.WALK);
            this.startStep(target);
        } else if (this.attackCooldown <= 0) {
            this.startStomps();   // 近くで止まっている: 少し待ってから踏みつけ
        }
    }

    // 赤の段階は、歩く一歩もすべて強めの踏みつけ(ユーザーの指定: ふつうの一歩が混ざっていた)。
    // アニメ・長さ・足が着く時刻は踏みつけ(stomp_<足>、2拍)と同じ、足が着いたら stompImpact(強めの踏みつけ + 地面のゆれ)
    private boolean isStompWalk() {
        return this.getExcite() >= BEAT_TICKS.length - 1;
    }

    // 一歩で足が地面に着く時刻(ここまで体が進む)
    private int walkSlamTick() {
        return this.isStompWalk() ? this.stompHitTick() : STEP_SLAM_TICK;
    }

    // 一歩の長さ
    private int walkStepTicks() {
        return this.isStompWalk() ? this.stompPeriod() : STEP_TICKS;
    }

    private void tickWalk() {
        this.stepTick++;
        if (this.stepTick == this.walkSlamTick()) {
            this.stepVelocity = Vec3.ZERO;
            if (this.isStompWalk()) {
                this.stompImpact(this.stepLeg);   // 赤の段階: 強めの踏みつけ
            } else {
                // 足が地面に着いた: ドスン
                this.playHostileSound(GroovySounds.STEP.get(), STEP_VOLUME, STEP_PITCH + this.random.nextFloat() * 0.1F);
            }
        }
        if (this.stepTick < this.walkStepTicks()) {
            return;
        }
        if (this.startPhaseDoubleStomp()) {
            return;   // 体力が減った: 一歩の区切りで、前倒しの大踏みつけ
        }
        Player target = this.findTarget(CHASE_RANGE);
        if (target == null) {
            this.setState(State.IDLE);
            return;
        }
        if (--this.stepsBeforeStomp <= 0) {
            this.startStomps();   // 決めたセット数を歩いた: 止まって踏みつけ
            return;
        }
        if (this.horizontalDistanceTo(target) <= STOP_DISTANCE) {
            this.setState(State.IDLE);
            return;
        }
        this.stepLeg = (this.stepLeg + 1) % LEG_NAMES.length;   // 次の足(左回り)
        this.startStep(target);
    }

    private void startStep(Player target) {
        double dist = this.horizontalDistanceTo(target);
        double length = Math.max(0.0D, Math.min(STEP_LENGTH, dist - STOP_DISTANCE));
        Vec3 dir = new Vec3(target.getX() - this.getX(), 0.0D, target.getZ() - this.getZ()).normalize();
        this.stepVelocity = dir.scale(length / this.walkSlamTick());
        this.stepTick = 0;
        this.stepCount++;
        this.entityData.set(STEP, (this.stepCount & 0xFFFFFF) * 4 + this.stepLeg);
    }

    // ---- 踏みつけ攻撃 ----

    // 踏みつけを始める: 1回目の足が着く瞬間が曲の拍の上に来るまで、少し(1拍より短く)待ってから
    private void startStomps() {
        this.stepVelocity = Vec3.ZERO;
        this.setState(State.IDLE);
        this.pendingAction = 1;
        this.pendingDelay = this.ticksUntilOnBeat(this.stompHitTick());
    }

    private void beginStomps() {
        this.stompsLeft = STOMP_SETS * STOMPS_PER_SET;
        Player target = this.findTarget(CHASE_RANGE);
        if (target == null) {
            this.setState(State.IDLE);
            return;
        }
        this.setState(State.STOMP);
        this.startStomp(target);
    }

    // 1回の踏みつけを始める: セットの最初は相手にいちばん近い足、そのあとは時計回りに次の足(ユーザーの指定)。
    // LEG_NAMES は左回りの順なので、時計回り = 番号を1つ戻す
    private void startStomp(Entity target) {
        boolean setStart = this.stompsLeft % STOMPS_PER_SET == 0;
        this.stompLeg = setStart ? this.nearestLeg(target) : (this.stompLeg + LEG_NAMES.length - 1) % LEG_NAMES.length;
        this.stompTick = 0;
        this.stompHit = false;
        this.stompCount++;
        this.entityData.set(STOMP, (this.stompCount & 0xFFFFFF) * 4 + this.stompLeg);
    }

    // 1回の踏みつけは、ちょうど2拍(stompPeriod)。足が着くのは stompHitTick(拍の上)
    private void tickStomp() {
        this.stompTick++;
        if (!this.stompHit && this.stompTick >= this.stompHitTick()) {
            this.stompHit = true;
            this.stompImpact(this.stompLeg);
        }
        if (this.stompTick < this.stompPeriod()) {
            return;
        }
        if (this.startPhaseDoubleStomp()) {
            return;   // 体力が減った: 踏みつけ1回の区切りで、前倒しの大踏みつけ
        }
        Player target = this.findTarget(CHASE_RANGE);
        if (--this.stompsLeft <= 0 || target == null) {
            this.chooseRestOrSpray();
            return;
        }
        this.startStomp(target);
    }

    // 足が地面に着いた: 足の下の相手にダメージ、ドスンの音と土けむり
    private void stompImpact(int leg) {
        if (this.getExcite() >= BEAT_TICKS.length - 1) {
            // 赤の段階: すべて強めの踏みつけ(ユーザーの指定。範囲・音・土けむりは大踏みつけと同じ、ダメージはふつうのまま)と、地面のゆれ
            this.footImpact(leg, DOUBLE_RADIUS, STOMP_DAMAGE, DOUBLE_VOLUME, 2);
            this.groundQuake(leg);
            return;
        }
        this.footImpact(leg, STOMP_RADIUS, STOMP_DAMAGE, STOMP_VOLUME, 1);
    }

    // 地面のゆれ: 足のまわりの mob とプレイヤー(地面にいるもの。ユーザーの指定)を、上へジャンプさせて、足から外へ動かす
    private void groundQuake(int leg) {
        Vec3 foot = this.legDirection(leg).scale(STOMP_REACH).add(this.position());
        AABB box = new AABB(foot.x - QUAKE_RADIUS, foot.y - 1.0D, foot.z - QUAKE_RADIUS,
                foot.x + QUAKE_RADIUS, foot.y + 2.0D, foot.z + QUAKE_RADIUS);
        for (LivingEntity mob : this.level().getEntitiesOfClass(LivingEntity.class, box, this::canQuake)) {
            Vec3 away = new Vec3(mob.getX() - foot.x, 0.0D, mob.getZ() - foot.z);
            double dist = away.length();
            if (dist > QUAKE_RADIUS) {
                continue;
            }
            Vec3 dir = dist < 0.01D ? new Vec3(this.random.nextDouble() - 0.5D, 0.0D, this.random.nextDouble() - 0.5D).normalize() : away.scale(1.0D / dist);
            double power = QUAKE_PUSH * (1.0D - dist / QUAKE_RADIUS) + 0.1D;
            mob.setDeltaMovement(dir.x * power, QUAKE_JUMP, dir.z * power);
            mob.hurtMarked = true;   // プレイヤーにも、動きを知らせる
        }
        if (this.level() instanceof net.minecraft.server.level.ServerLevel level) {
            net.minecraft.world.level.block.state.BlockState ground = level.getBlockState(net.minecraft.core.BlockPos.containing(foot.x, foot.y - 0.5D, foot.z));
            if (!ground.isAir()) {
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK, ground),
                        foot.x, foot.y + 0.1D, foot.z, QUAKE_PARTICLES, QUAKE_RADIUS * 0.4D, 0.05D, QUAKE_RADIUS * 0.4D, 0.2D);
            }
        }
    }

    private void footImpact(int leg, double radius, float playerDamage, float volume, int dustScale) {
        Vec3 foot = this.legDirection(leg).scale(STOMP_REACH).add(this.position());
        this.playHostileSound(dustScale > 1 ? GroovySounds.STOMP_BIG.get() : GroovySounds.STOMP.get(), volume,
                0.95F + this.random.nextFloat() * 0.1F);
        if (this.level() instanceof net.minecraft.server.level.ServerLevel level) {
            net.minecraft.world.level.block.state.BlockState ground = level.getBlockState(net.minecraft.core.BlockPos.containing(foot.x, foot.y - 0.5D, foot.z));
            if (!ground.isAir()) {
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK, ground),
                        foot.x, foot.y + 0.2D, foot.z, STOMP_DUST * dustScale, radius * 0.6D, 0.2D, radius * 0.6D, 0.15D);
            }
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, foot.x, foot.y + 0.3D, foot.z, 8, 0.8D, 0.1D, 0.8D, 0.05D);
        }
        AABB box = new AABB(foot.x - radius, foot.y - 0.5D, foot.z - radius,
                foot.x + radius, foot.y + STOMP_HIT_HEIGHT, foot.z + radius);
        for (LivingEntity e : this.level().getEntitiesOfClass(LivingEntity.class, box, this::canStomp)) {
            if (e instanceof RockPikminEntity rock) {
                rock.bury(this);   // 岩ピクミンはつぶれずに地面に埋まる(芽の見た目。ユーザーの指定)
                continue;
            }
            float damage = e instanceof PikminEntity ? PIKMIN_CRUSH_DAMAGE : playerDamage;
            e.hurt(this.damageSources().mobAttack(this), damage);
        }
    }

    // 踏みつけが当たる相手: プレイヤー(クリエイティブ・スペクテイター以外)・オッチン・ピクミン・見張り砲台
    private boolean canStomp(LivingEntity e) {
        if (e == this || !e.isAlive()) {
            return false;
        }
        if (e instanceof Player player) {
            return !player.isCreative() && !player.isSpectator();
        }
        return e instanceof PikminEntity || e instanceof OatchiEntity || e instanceof SentryTurretEntity;
    }

    // 地面のゆれで動く相手: 地面にいる mob とプレイヤー(クリエイティブ・スペクテイターはのぞく)。見張り砲台・壁や穴・ボスは動かない
    private boolean canQuake(LivingEntity e) {
        if (e == this || !e.isAlive() || !e.onGround()) {
            return false;
        }
        if (e instanceof Player player) {
            return !player.isCreative() && !player.isSpectator();
        }
        if (e instanceof PikminEntity pikmin && (pikmin.isDancing() || pikmin.isBuried())) {
            return false;   // 埋まっているピクミンも動かない   // 踊っているピクミンは、ゆれで飛ばされずに踊り続ける(足につぶされることがある)
        }
        return e instanceof net.minecraft.world.entity.Mob && !(e instanceof SentryTurretEntity) && !(e instanceof PikminObstacle)
                && !(e instanceof ManAtLegsEntity) && !(e instanceof EmpressBulblaxEntity) && !(e instanceof GroovyLongLegsEntity);
    }

    // 足の向き(ワールド、水平の単位ベクトル)。体の向きから、右前・左前・左後ろ・右後ろの斜め
    private Vec3 legDirection(int leg) {
        float yawRad = this.getFacing().toYRot() * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(yawRad), 0.0D, Mth.cos(yawRad));
        Vec3 right = new Vec3(-forward.z, 0.0D, forward.x);
        Vec3 f = (leg == 0 || leg == 1) ? forward : forward.scale(-1.0D);
        Vec3 side = (leg == 0 || leg == 3) ? right : right.scale(-1.0D);
        return f.add(side).normalize();
    }

    // 踏みつけが終わった: 休むか、興奮スプレーかを抽選(前回が休みなら、必ずスプレー。ユーザーの指定: 2回に1回は必ず)
    private void chooseRestOrSpray() {
        boolean spray = this.lastWasRest || this.random.nextBoolean();
        this.lastWasRest = !spray;
        if (spray) {
            this.startDoubleStomp();   // スプレーの前に、2本同時の大踏みつけ(赤のときはスプレーなしで、元に戻る)
            return;
        }
        this.setState(State.REST);
    }

    // ---- 2本同時の大踏みつけ ----

    // 大踏みつけを始める: 足が着く瞬間(DOUBLE_HIT_TICK)が曲の拍の上に来るまで、少し待ってから
    private void startDoubleStomp() {
        this.setState(State.IDLE);
        this.pendingAction = 2;
        this.pendingDelay = this.ticksUntilOnBeat(DOUBLE_HIT_TICK);
    }

    private void beginDoubleStomp() {
        Player target = this.findTarget(CHASE_RANGE);
        int side = target == null ? 0 : this.nearestSide(target);
        this.entityData.set(DOUBLE_SIDE, side);
        this.setState(State.DOUBLE_STOMP);
    }

    private void tickDoubleStomp() {
        if (this.stateTicks == DOUBLE_HIT_TICK) {
            int side = this.entityData.get(DOUBLE_SIDE);
            for (int leg : SIDE_LEGS[side]) {
                this.footImpact(leg, DOUBLE_RADIUS, DOUBLE_DAMAGE, DOUBLE_VOLUME, 2);
                this.groundQuake(leg);
            }
            this.shakeOffLatched();   // 振り払い: 頭にくっついたピクミンが、足元に倒れる(ユーザーの指定)
            this.flingAroundHead();   // 頭の下のまわりにいるピクミンは、外へ吹き飛ぶ(ユーザーの指定)
        }
        if (this.stateTicks >= DOUBLE_TICKS) {
            // ダメージがたまったときの前倒しの大踏みつけは、赤でも必ずスプレー
            if (this.getExcite() >= BEAT_TICKS.length - 1 && !this.phaseSprayPending) {
                this.setExcite(0);   // 赤のとき: 目が青に戻り、踏みつけの速さも最初に戻る(ユーザーの指定)
                this.finishAttack();
            } else {
                this.setState(State.SPRAY_WAIT);  // 青・黄のとき: 一呼吸おいてからスプレー(ユーザーの指定)
            }
        }
    }

    // プレイヤーのいる側(体の向きから見て 前・左・後ろ・右)
    private int nearestSide(Entity target) {
        float yawRad = this.getFacing().toYRot() * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(yawRad), 0.0D, Mth.cos(yawRad));
        Vec3 right = new Vec3(-forward.z, 0.0D, forward.x);
        Vec3 d = new Vec3(target.getX() - this.getX(), 0.0D, target.getZ() - this.getZ());
        double f = d.dot(forward);
        double r = d.dot(right);
        if (Math.abs(f) >= Math.abs(r)) {
            return f >= 0.0D ? 0 : 2;
        }
        return r >= 0.0D ? 3 : 1;
    }

    private void tickSpray() {
        if (this.stateTicks == SPRAY_AT_TICK) {
            // 吹き出す: 目の色が変わり、踏みつけが1段階速くなる(赤が最後)。
            // (前倒しのスプレーもふくめて、1段階だけ。赤のときは赤のまま)
            this.setExcite(this.getExcite() + 1);
            this.phaseSprayPending = false;
            this.phaseDamage = 0.0F;
            this.playHostileSound(GroovySounds.SPRAY.get(), SPRAY_VOLUME, 1.0F);
        }
        if (this.stateTicks >= SPRAY_AT_TICK && this.stateTicks < SPRAY_AT_TICK + SPRAY_PUFF_TICKS) {
            this.sprayPuff();
            this.excitePikmin();
        }
        if (this.stateTicks >= SPRAY_TICKS) {
            this.finishAttack();
        }
    }

    // スプレーを浴びたピクミン(頭の下の地面のまわり)を、興奮状態にする(ユーザーの指定)
    private void excitePikmin() {
        AABB box = new AABB(this.getX() - SPRAY_EXCITE_RADIUS, this.getY() - 1.0D, this.getZ() - SPRAY_EXCITE_RADIUS,
                this.getX() + SPRAY_EXCITE_RADIUS, this.getY() + SPRAY_EXCITE_HEIGHT, this.getZ() + SPRAY_EXCITE_RADIUS);
        for (PikminEntity p : this.level().getEntitiesOfClass(PikminEntity.class, box)) {
            double dx = p.getX() - this.getX();
            double dz = p.getZ() - this.getZ();
            if (dx * dx + dz * dz <= SPRAY_EXCITE_RADIUS * SPRAY_EXCITE_RADIUS) {
                p.startDance(this);
            }
        }
    }

    // 踊っているピクミンが回る円の半径(0 = 踊りを終わらせる: 青の段階・倒されたとき)
    public double getDanceRadius() {
        if (!this.isAlive()) {
            return 0.0D;
        }
        int ex = this.getExcite();
        return ex <= 0 ? 0.0D : (ex == 1 ? DANCE_RADIUS_YELLOW : STOMP_REACH);
    }

    // 踊っているピクミンが円を回る速さ(1tick の角度)
    public float getDanceSpeed() {
        return DANCE_SPEED[this.getExcite()];
    }

    // 4本の第3関節から、頭の下の地面めがけて、ピンクの霧を吹き出す(ユーザーの指定)
    private void sprayPuff() {
        if (!(this.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        net.minecraft.core.particles.DustParticleOptions dust = new net.minecraft.core.particles.DustParticleOptions(SPRAY_COLOR, 3.0F);
        Vec3 ground = new Vec3(this.getX(), this.getY() + 0.3D, this.getZ());   // 頭の下の地面(ユーザーの指定: ここをめがけて吹く)
        for (int leg = 0; leg < LEG_NAMES.length; leg++) {
            Vec3 knee = this.legDirection(leg).scale(SPRAY_JOINT_RADIUS).add(this.getX(), this.getY() + SPRAY_JOINT_HEIGHT, this.getZ());
            // 第3関節から地面まで、霧の筋(つぶを線の上に並べる。少しずつずらして毎tick 流れて見える)
            for (int i = 0; i < SPRAY_STREAM_POINTS; i++) {
                double t = (i + this.random.nextDouble()) / SPRAY_STREAM_POINTS;
                Vec3 q = knee.lerp(ground, t);
                double spread = 0.15D + 0.5D * t;   // 地面に近いほど広がる
                level.sendParticles(dust, q.x, q.y, q.z, 2, spread, spread * 0.5D, spread, 0.0D);
            }
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, knee.x, knee.y, knee.z, 3, 0.2D, 0.2D, 0.2D, 0.03D);
        }
        // 地面に当たった霧が、まわりに広がる
        level.sendParticles(dust, ground.x, ground.y + 0.3D, ground.z, 20, SPRAY_GROUND_RADIUS * 0.5D, 0.3D, SPRAY_GROUND_RADIUS * 0.5D, 0.0D);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, ground.x, ground.y, ground.z, 6, SPRAY_GROUND_RADIUS * 0.4D, 0.1D, SPRAY_GROUND_RADIUS * 0.4D, 0.04D);
    }

    // 休み・スプレーが終わった: また歩いて近づくところから
    private void finishAttack() {
        this.attackCooldown = ATTACK_COOLDOWN_TICKS;
        this.stepsBeforeStomp = 0;
        this.setState(State.IDLE);
    }

    // プレイヤーにいちばん近い足(体の向きから見て、前か後ろか・右か左か)
    private int nearestLeg(Entity target) {
        float yawRad = this.getFacing().toYRot() * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(yawRad), 0.0D, Mth.cos(yawRad));
        Vec3 right = new Vec3(-forward.z, 0.0D, forward.x);
        Vec3 d = new Vec3(target.getX() - this.getX(), 0.0D, target.getZ() - this.getZ());
        boolean front = d.dot(forward) >= 0.0D;
        boolean onRight = d.dot(right) >= 0.0D;
        if (front) {
            return onRight ? 0 : 1;
        }
        return onRight ? 3 : 2;
    }

    // ---- ダメージ・倒される ----

    // 眠っている間に生き物に攻撃されると起きる。起きているときは、ダメージのアニメ(頭がゆれる)と音
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!this.level().isClientSide && this.isLegHit(source)) {
            amount *= LEG_DAMAGE_RATIO;   // 足に当たった: ダメージを減らす(ユーザーの指定)
        }
        boolean hurt = super.hurt(source, amount);
        if (!hurt || this.level().isClientSide || !this.isAlive()) {
            return hurt;
        }
        State s = this.getState();
        if (s == State.SLEEP) {
            if (source.getEntity() instanceof LivingEntity) {
                this.wakeUp();
            }
            return hurt;
        }
        // 形態変化のためにダメージをためる(起きる途中・大踏みつけ〜スプレーの間・もう予約しているときは数えない)
        if (s != State.WAKE_UP && s != State.DOUBLE_STOMP && s != State.SPRAY_WAIT && s != State.SPRAY
                && !this.phaseSprayPending) {
            this.phaseDamage += amount;
        }
        if (this.tickCount - this.lastHurtSoundTick >= HURT_SOUND_COOLDOWN) {
            this.lastHurtSoundTick = this.tickCount;
            this.playHostileSound(GroovySounds.HURT.get(), HURT_VOLUME, HURT_PITCH + this.random.nextFloat() * 0.1F);
        }
        if (s != State.WAKE_UP && this.tickCount - this.lastDamageAnimTick >= DAMAGE_ANIM_COOLDOWN) {
            this.lastDamageAnimTick = this.tickCount;
            this.triggerAnim("damage_controller", "damage");
        }
        return hurt;
    }

    // マイクラのふつうのダメージ音・死ぬ音は使わない
    @Override
    @Nullable
    protected SoundEvent getHurtSound(DamageSource source) {
        return null;
    }

    @Override
    @Nullable
    protected SoundEvent getDeathSound() {
        return null;
    }

    // 画面側: 倒されてからの経過tick(目の色の切りかえに使う)
    public int getDeathTicks() {
        return this.deathTicks;
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!this.level().isClientSide) {
            this.stepVelocity = Vec3.ZERO;
            this.setState(State.DEAD);
            this.bossEvent.removeAllPlayers();
        }
    }

    // ---- ボスの体力バー ----

    // 起きている間、BOSS_BAR_RANGE 以内のプレイヤーに見せる(眠っている間は見せない)
    private void updateBossBarPlayers() {
        if (!(this.level() instanceof net.minecraft.server.level.ServerLevel serverLevel)) {
            return;
        }
        boolean show = this.getState() != State.SLEEP && this.isAlive();
        for (net.minecraft.server.level.ServerPlayer player : serverLevel.players()) {
            boolean near = show && player.distanceToSqr(this) <= BOSS_BAR_RANGE * BOSS_BAR_RANGE;
            boolean has = this.bossEvent.getPlayers().contains(player);
            if (near && !has) {
                this.bossEvent.addPlayer(player);
            } else if (!near && has) {
                this.bossEvent.removePlayer(player);
            }
        }
    }

    @Override
    public void stopSeenByPlayer(net.minecraft.server.level.ServerPlayer player) {
        super.stopSeenByPlayer(player);
        this.bossEvent.removePlayer(player);
    }

    @Override
    public void remove(RemovalReason reason) {
        super.remove(reason);
        this.bossEvent.removeAllPlayers();
    }

    // 名札で名前を付けたら、体力バーの名前も変える
    @Override
    public void setCustomName(@Nullable net.minecraft.network.chat.Component name) {
        super.setCustomName(name);
        this.bossEvent.setName(this.getDisplayName());
    }

    // マイクラのふつうの倒れ方はしない(death のアニメを流して、DEATH_TOTAL_TICKS で消える)
    @Override
    protected void tickDeath() {
        this.deathTicks++;
        if (this.level().isClientSide) {
            return;
        }
        if (this.deathTicks == DEATH_AIRHORN_TICK) {
            this.playHostileSound(GroovySounds.AIRHORN.get(), AIRHORN_VOLUME, 1.0F);
        }
        if (this.deathTicks == DEATH_EXPLODE_TICK) {
            this.explodeHead();
        }
        if (this.deathTicks >= VANISH_START_TICK && this.deathTicks < VANISH_END_TICK) {
            this.legSteam(this.deathTicks == VANISH_START_TICK);
        }
        if (this.deathTicks >= DEATH_TOTAL_TICKS && !this.isRemoved()) {
            this.remove(RemovalReason.KILLED);
        }
    }

    // 頭の爆発(見た目と音だけ。ブロックは壊さない・まわりにダメージなし)
    private void explodeHead() {
        if (!(this.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        double x = this.getX(), y = this.getY() + EXPLODE_HEIGHT, z = this.getZ();
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION, x, y, z, 10, EXPLODE_SPREAD, EXPLODE_SPREAD, EXPLODE_SPREAD, 0.0D);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE, x, y, z, 40, EXPLODE_SPREAD, EXPLODE_SPREAD, EXPLODE_SPREAD, 0.08D);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME, x, y, z, 30, EXPLODE_SPREAD * 0.6D, EXPLODE_SPREAD * 0.6D, EXPLODE_SPREAD * 0.6D, 0.15D);
        level.playSound(null, x, y, z, GroovySounds.EXPLODE.get(), SoundSource.HOSTILE, EXPLODE_VOLUME, 1.0F);
    }

    // 脚の蒸発: 4本の脚にそって、白い湯気(最初の1回だけ、ジュッという音)
    private void legSteam(boolean first) {
        if (!(this.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        for (int leg = 0; leg < LEG_NAMES.length; leg++) {
            Vec3 dir = this.legDirection(leg);
            for (int i = 0; i < LEG_POINTS.length - 1; i++) {
                for (int k = 0; k < 3; k++) {
                    double t = this.random.nextDouble();
                    double r = Mth.lerp(t, LEG_POINTS[i][0], LEG_POINTS[i + 1][0]);
                    double h = Mth.lerp(t, LEG_POINTS[i][1], LEG_POINTS[i + 1][1]);
                    double px = this.getX() + dir.x * r, py = this.getY() + h, pz = this.getZ() + dir.z * r;
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, px, py, pz, 1, 0.2D, 0.2D, 0.2D, 0.03D);
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.WHITE_ASH, px, py, pz, 2, 0.3D, 0.3D, 0.3D, 0.02D);
                }
            }
        }
        if (first) {
            this.playHostileSound(GroovySounds.VANISH.get(), 2.5F, 1.0F);
        }
    }

    // ---- 保存(途中の状態は、待機にして保存する) ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("GroovyAsleep", this.getState() == State.SLEEP);
        tag.putInt("GroovyFacing", this.getFacing().get2DDataValue());
        tag.putInt("GroovyExcite", this.getExcite());
        tag.putFloat("GroovyPhaseDamage", this.phaseDamage);
        tag.putBoolean("GroovyPhaseSpray", this.phaseSprayPending);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("GroovyFacing")) {
            this.setFacing(Direction.from2DDataValue(tag.getInt("GroovyFacing")));
        }
        if (tag.contains("GroovyExcite")) {
            this.entityData.set(EXCITE, Mth.clamp(tag.getInt("GroovyExcite"), 0, BEAT_TICKS.length - 1));
        }
        this.phaseDamage = tag.getFloat("GroovyPhaseDamage");
        this.phaseSprayPending = tag.getBoolean("GroovyPhaseSpray");
        this.restartMusicClock();   // 読みこんだときは、ここから曲を数え直す
        if (tag.contains("GroovyAsleep")) {
            this.setState(tag.getBoolean("GroovyAsleep") ? State.SLEEP : State.IDLE);
        }
        if (this.hasCustomName()) {
            this.bossEvent.setName(this.getDisplayName());
        }
    }

    // ---- アニメ ----

    private static final String ANIM = "animation.groovy_long_legs.";
    private static final RawAnimation SLEEP_ANIM = RawAnimation.begin().thenLoop(ANIM + "sleep");
    private static final RawAnimation WAKE_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "wake_up");
    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop(ANIM + "idle");
    private static final RawAnimation DEATH_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "death");
    private static final RawAnimation SPRAY_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "spray");
    private static final RawAnimation REST_ANIM = RawAnimation.begin().thenLoop(ANIM + "rest");
    private static final RawAnimation DAMAGE_ANIM = RawAnimation.begin().thenPlay(ANIM + "damage");
    private static final RawAnimation[] DOUBLE_ANIMS = new RawAnimation[SIDE_NAMES.length];
    static {
        for (int i = 0; i < SIDE_NAMES.length; i++) {
            DOUBLE_ANIMS[i] = RawAnimation.begin().thenPlayAndHold(ANIM + "stomp_double_" + SIDE_NAMES[i]);
        }
    }
    private static final RawAnimation[] STEP_ANIMS = new RawAnimation[LEG_NAMES.length];
    private static final RawAnimation[] STOMP_ANIMS = new RawAnimation[LEG_NAMES.length];
    static {
        for (int i = 0; i < LEG_NAMES.length; i++) {
            STEP_ANIMS[i] = RawAnimation.begin().thenPlay(ANIM + "step_" + LEG_NAMES[i]);
            STOMP_ANIMS[i] = RawAnimation.begin().thenPlayAndHold(ANIM + "stomp_" + LEG_NAMES[i]);
        }
    }
    // ★アニメの切りかえの補間(tick)。一歩から次の一歩へ・起きるアニメのあとは 0
    private static final int ANIM_TRANSITION = 4;

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main_controller", ANIM_TRANSITION, state -> {
            State s = this.getState();
            AnimationController<GroovyLongLegsEntity> controller = state.getController();
            State before = this.lastAnimState;
            if (s != before) {
                // 起きる(体を2回転させて立ち姿で終わる)のあと・歩きから歩きは補間なし
                boolean smooth = before != State.WAKE_UP && !(s == State.WALK && before == State.WALK)
                        && !(s == State.STOMP && before == State.STOMP);
                controller.transitionLength(smooth ? ANIM_TRANSITION : 0);
                this.lastAnimState = s;
            }
            if (s == State.WALK) {
                int step = this.entityData.get(STEP);
                if (step != this.lastAnimStep) {
                    controller.transitionLength(before == State.WALK ? 0 : ANIM_TRANSITION);
                    controller.forceAnimationReset();
                    this.lastAnimStep = step;
                }
                // 赤の段階は、歩く一歩も踏みつけのアニメ(ユーザーの指定)
                return state.setAndContinue(this.isStompWalk() ? STOMP_ANIMS[step & 3] : STEP_ANIMS[step & 3]);
            }
            if (s == State.STOMP) {
                int stomp = this.entityData.get(STOMP);
                if (stomp != this.lastAnimStomp) {
                    controller.transitionLength(before == State.STOMP ? 0 : ANIM_TRANSITION);
                    controller.forceAnimationReset();
                    this.lastAnimStomp = stomp;
                }
                return state.setAndContinue(STOMP_ANIMS[stomp & 3]);
            }
            return switch (s) {
                case SLEEP -> state.setAndContinue(SLEEP_ANIM);
                case SPRAY -> state.setAndContinue(SPRAY_ANIM);
                case REST -> state.setAndContinue(REST_ANIM);   // 大きく息をする(ユーザーの指定)
                case DOUBLE_STOMP -> state.setAndContinue(DOUBLE_ANIMS[Mth.clamp(this.entityData.get(DOUBLE_SIDE), 0, SIDE_NAMES.length - 1)]);
                case WAKE_UP -> state.setAndContinue(WAKE_ANIM);
                case DEAD -> state.setAndContinue(DEATH_ANIM);
                default -> state.setAndContinue(IDLE_ANIM);   // 待機
            };
        }).setAnimationSpeedHandler(entity ->
                // 踏みつけの間(と、赤の段階の歩く一歩 = 踏みつけ)だけ、興奮の段階の速さで流す
                entity.getState() == State.STOMP || (entity.getState() == State.WALK && entity.isStompWalk())
                        ? entity.stompSpeed() : 1.0D));
        // ダメージ(頭と糸だけゆれる)。ふだんのアニメに重ねて流す(サーバーから triggerAnim で合図したときだけ)
        controllers.add(new AnimationController<>(this, "damage_controller", 0, state -> software.bernie.geckolib.core.object.PlayState.STOP)
                .triggerableAnim("damage", DAMAGE_ANIM));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
