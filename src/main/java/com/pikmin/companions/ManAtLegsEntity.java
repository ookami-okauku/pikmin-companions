package com.pikmin.companions;

import javax.annotation.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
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
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

// ダマグモキャノン(Man-at-Legs)。モデル・アニメ・絵はユーザー作の man_at_legs。
// 向きを変えずに、足の動きだけで動く。眠る(頭の上だけ地上に出ている)→ プレイヤーが近づく・攻撃されると起きる(地面から飛び出す)
// → プレイヤーへ歩いて近づく。歩き方: プレイヤーにいちばん近い足から、上から見て左回り(右前 → 左前 → 左後ろ → 右後ろ)に1本ずつ。
// プレイヤーが遠いと大きい一歩、近いと小さい一歩。
// 足4本で1セット、3〜4セット歩いたら止まって大砲で攻撃(ユーザーの指定): おわんが開いて大砲が出る → 銃口をプレイヤーへ向けて
// 0.1秒おきに20発 → 少し休む、を3回 → 大砲を下へ向け直して → 閉じる → また歩く。
// 倒されると、ふくらんで爆発して部品が飛び散る。起きている間は、ボスの体力バーを出す。音は ManAtLegsSounds
public class ManAtLegsEntity extends Monster implements GeoEntity, MultiBoxBody {

    // ---- ★ステータス ----
    public static final double MAX_HEALTH = 400.0D;            // 最大HP(ユーザーの指定)
    public static final double ARMOR = 4.0D;                   // 防御力

    // ---- ★大きさ(ブロック)。本体の箱は頭の幅で、地面から頭のてっぺんまで(歩く・落ちるためだけ。攻撃が当たるのは頭の箱 = 下の「当たり判定」) ----
    public static final float WIDTH = 2.0F;                    // 頭の幅(モデルの32px)
    public static final float HEIGHT = 1.0F;                   // ★本体の箱の高さ(歩く・落ちるためだけ。ユーザーの指定で、地面から頭まであった6.0から低くした。攻撃が当たるのは頭の箱)
    private static final float SLEEP_HEIGHT = 1.0F;
    // ★振り払い(ユーザーの指定: 大砲を出すとき、頭にくっついたピクミンが足元に倒れる)
    private static final int SHAKE_STAND_UP_TICKS = 100;       // 振り払われたピクミンが起き上がるまで(tick。5秒)
    private static final double SHAKE_DROP_SPREAD = 0.12D;     // 落ちるときの横の速さ(ほぼ真下)            // 眠っている間の高さ(地上に出ている頭の上だけ)
    private static final double CULL_HALF_WIDTH = 3.5D;        // 描くかどうかを決める箱の横の半分(広げた足まで入るように)
    private static final double CULL_HEIGHT = 7.0D;            // 描くかどうかを決める箱の高さ(起きるとき飛び上がる分も)

    // ---- ★起きる ----
    private static final double WAKE_RANGE = 8.0D;             // この距離にプレイヤーが来ると起きる(ブロック)
    private static final int WAKE_UP_TICKS = 32;               // wake_up のアニメの長さ(1.6秒)

    // ---- ★歩く(ユーザーの指定) ----
    private static final double CHASE_RANGE = 32.0D;           // この距離のプレイヤーへ近づく。遠いと、その場で待機
    private static final double STOP_DISTANCE = 5.0D;          // プレイヤーにここまで近づいたら止まる(横の距離、ブロック)
    private static final double FAR_STEP_DISTANCE = 12.0D;     // プレイヤーがこれより遠いと、大きい一歩
    // ★一歩のおそさ(ユーザーの指定: 一歩一歩をゆっくりに)。アニメ(小さい一歩0.4秒・大きい一歩0.6秒)を、この倍の時間をかけて流す。
    //   1.0 でアニメのファイルどおり。一歩で進む距離は変わらないので、大きくすると歩く速さもおそくなる
    private static final double STEP_SLOWNESS = 1.5D;
    private static final int NEAR_STEP_TICKS = (int) Math.round(8 * STEP_SLOWNESS);   // 小さい一歩にかける時間(tick)
    private static final int FAR_STEP_TICKS = (int) Math.round(12 * STEP_SLOWNESS);   // 大きい一歩にかける時間(tick)
    private static final double NEAR_STEP_LENGTH = 0.5D;       // 小さい一歩で進む距離(ブロック)
    private static final double FAR_STEP_LENGTH = 1.5D;        // 大きい一歩で進む距離(ブロック)
    private static final float STEP_UP_HEIGHT = 1.0F;          // 登れる段差(ブロック)

    // ---- ★攻撃に移るまで(ユーザーの指定: 足4本で1セット、決めたセット数を歩いたら、休憩か攻撃かを抽選。休憩は2回続けない) ----
    // プレイヤーの近く(STOP_DISTANCE)にいても、決めたセット数は、その場で足踏みする(ユーザーの指定)
    private static final int SETS_MIN = 2;   // ユーザーの指定で 2〜3 → 3〜4 → 2〜3 セット
    private static final int SETS_MAX = 3;
    private static final int BREAK_TICKS = 60;                 // 休憩の長さ(tick。60 = 3秒。ダマグモインフェルノの休みと同じ)

    // ---- ★大砲の攻撃(ユーザーの指定: 0.2秒おきに10発 → 少し休む、を3回) ----
    private static final int OPEN_TICKS = 16;                  // attack_open のアニメの長さ(0.8秒、開いて大砲が下へ出る)
    private static final int OPEN_PAUSE_TICKS = 20;            // ★大砲が出たあと、真下を向いたまま止まる一呼吸(tick。20 = 1秒。ユーザーの指定)
    private static final int FIRST_SHOT_DELAY_TICKS = 20;      // 一呼吸のあと、ねらうだけで撃たない時間(tick。20 = 1秒。ユーザーの指定: 少し間をあける)
    // ★ダメージがたまったら大砲を出す(ユーザーの指定: クイーンチャッピーの振り払いと同じ。歩く一歩の区切り・待機・休憩で始める)
    private static final float ATTACK_DAMAGE_RATIO = 0.08F;    // 始める、たまったダメージ(最大HPに対する割合。0.08 で 400 なら32)
    // ★大砲でねらう相手(ユーザーの指定: 近くの相手から): プレイヤー・オッチン・ピクミン・見張り砲台のうち、大砲にいちばん近い見えているもの
    private static final int AIM_RECHECK_TICKS = 5;            // ねらう相手を選び直す間かく(tick)
    private static final int BURSTS = 3;                     // 連射の回数
    private static final int SHOTS_PER_BURST = 20;             // 1回の連射の弾の数(ユーザーの指定で10 → 20)
    private static final int SHOT_INTERVAL = 2;                // 弾の間かく(tick。2 = 0.1秒。ユーザーの指定で0.2秒 → 0.1秒)
    private static final int REST_TICKS = 30;                  // 連射と連射の間の休み(tick。30 = 1.5秒)
    private static final int CLOSE_TICKS = 16;                 // attack_close のアニメの長さ(0.8秒)
    private static final int AIM_RESET_MAX_TICKS = 30;         // 撃ち終わって、大砲を真下へ戻すのを待つ最大(tick)
    private static final float AIM_TURN_SPEED = 8.0F * Mth.DEG_TO_RAD;   // 大砲の向きを変える速さ(1tick に8度。よけられるように)
    private static final float AIM_MAX_PITCH = 90.0F * Mth.DEG_TO_RAD;   // 大砲を真下から上げられる最大(90度 = 真横)
    private static final double BULLET_SPEED = 1.8D;           // 弾の速さ(ブロック/tick。ユーザーの指定で 1.0 → 1.8、1秒に36ブロック)
    // 大砲の軸(モデルの y79 から、attack_open で 12px 下がった所)と、軸から銃口の先まで(モデルの 15px)
    private static final double AXLE_HEIGHT = (79.0D - 12.0D) / 16.0D;
    private static final double MUZZLE_LENGTH = 15.0D / 16.0D;
    private static final float SHOT_VOLUME = 1.5F;             // 撃つ音の大きさ
    // ★先読み(ユーザーの指定: 歩いているとよけられず、走るとよけられる)。プレイヤーの動きをこの速さ(ブロック/tick)までしか読まない。
    //   歩く速さは約0.22、走る速さは約0.28。大きくすると走っても当たりやすく、小さくすると歩いてもよけやすい
    private static final double LEAD_MAX_SPEED = 0.18D;
    private static final double LEAD_SMOOTHING = 0.5D;         // 動きの読み取りのなめらかさ(0〜1。大きいほど、いまの動きにすぐ合わせる)

    // 足の番号(左回りの順)。アニメの名前の後ろの部分
    private static final String[] LEG_NAMES = {"front_right", "front_left", "back_left", "back_right"};

    // ---- 状態 ----
    public enum State { SLEEP, WAKE_UP, IDLE, WALK, ATTACK_OPEN, ATTACK_FIRE, ATTACK_REST, ATTACK_RESET, ATTACK_CLOSE, BREAK, DEAD }

    // ---- ★ダメージ ----
    private static final int DAMAGE_ANIM_COOLDOWN = 20;        // ダメージのアニメ(0.4秒)を、次に流せるまで(tick。ピクミンが何匹で殴っても、1秒に1回まで)

    // ---- ★倒される(death のアニメ 2.0秒: ふくらむ → 0.3秒で爆発して部品が飛び散る) ----
    private static final int BOOM_TICK = 6;                    // 爆発する時点(tick。アニメの 0.3秒)
    private static final int DEATH_TOTAL_TICKS = 60;           // 倒されてから消えるまで(tick。アニメ2秒 + 散らばったまま1秒)
    private static final double BOOM_HEIGHT = 5.0D;            // 爆発の火花・けむりを出す高さ(頭の真ん中、ブロック)
    private static final int BOOM_EXPLOSIONS = 6;              // 爆発の火花の数
    private static final int BOOM_SMOKE = 30;                  // 大きなけむりの数
    private static final int BOOM_FLAMES = 20;                 // 炎のつぶの数
    private static final double BOOM_SPREAD = 1.2D;            // 火花・けむりの広がり(ブロック)
    private static final float BOOM_VOLUME = 2.5F;             // 爆発の音の大きさ(1.0 で16ブロック届く)

    // ---- ★音の大きさ(1.0 で16ブロック届く)。音は ManAtLegsSounds ----
    private static final float STEP_VOLUME = 1.0F;             // 小さい一歩
    private static final float STEP_FAR_VOLUME = 1.5F;         // 大きい一歩
    private static final float WAKE_VOLUME = 2.0F;             // 起きる
    private static final float HATCH_VOLUME = 1.5F;            // おわんが開く・閉じる
    private static final float HURT_VOLUME = 1.2F;             // ダメージ
    private static final int HURT_SOUND_COOLDOWN = 6;          // ダメージの音の間かく(tick。ピクミンが何匹で殴っても鳴りっぱなしにならないように)

    // ---- ★ボスの体力バー(ユーザーの指定。クイーンチャッピーと同じ) ----
    private static final double BOSS_BAR_RANGE = 48.0D;        // この距離のプレイヤーに、体力バーを見せる(起きている間)
    private static final int BOSS_BAR_UPDATE_INTERVAL = 10;    // 見せる人を見直す間かく(tick)

    private static final EntityDataAccessor<Integer> STATE =
            SynchedEntityData.defineId(ManAtLegsEntity.class, EntityDataSerializers.INT);
    // 向き(東西南北。Direction の 2D の番号)
    private static final EntityDataAccessor<Integer> FACING =
            SynchedEntityData.defineId(ManAtLegsEntity.class, EntityDataSerializers.INT);
    // いまの一歩(画面側でアニメを選ぶため): 一歩ごとに増える番号 × 8 + 大きい一歩なら 4 + 足の番号
    private static final EntityDataAccessor<Integer> STEP =
            SynchedEntityData.defineId(ManAtLegsEntity.class, EntityDataSerializers.INT);
    // 撃った弾の番号(1発ごとに増える。画面側で、撃つアニメを最初から流すため)
    private static final EntityDataAccessor<Integer> SHOT =
            SynchedEntityData.defineId(ManAtLegsEntity.class, EntityDataSerializers.INT);
    // 大砲の向き(モデルの中での角度、ラジアン)。左右 = cannon の Y の回転、上下 = cannon_barrel の X の回転(0 = 真下)
    private static final EntityDataAccessor<Float> AIM_YAW =
            SynchedEntityData.defineId(ManAtLegsEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> AIM_PITCH =
            SynchedEntityData.defineId(ManAtLegsEntity.class, EntityDataSerializers.FLOAT);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final ServerBossEvent bossEvent = new ServerBossEvent(this.getDisplayName(),
            BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);

    private int stateTicks = 0;          // いまの状態になってからの経過tick(サーバー側)
    // 歩く(サーバー側だけ)
    private int stepCount = 0;           // これまでの歩数(画面側へ、一歩ごとに変わる番号として送る)
    private int stepLeg = 0;             // いま動かしている足(LEG_NAMES の番号)
    private boolean stepFar = false;     // いまの一歩が大きい一歩か
    private int stepTicksLeft = 0;       // いまの一歩の残り(tick)
    private Vec3 stepVelocity = Vec3.ZERO; // いまの一歩で、1tick に進む動き
    private int stepsBeforeAttack = 0;   // 攻撃に移るまでの、のこりの歩数
    // 攻撃(サーバー側だけ)
    private int burstsDone = 0;          // 終わった連射の回数
    private int shotsLeft = 0;           // いまの連射の、のこりの弾
    private int shotTimer = 0;           // 次の弾まで(tick)
    private int shotCount = 0;           // これまでに撃った弾の数
    private boolean lastWasBreak = false; // 前の抽選が休憩だったか(休憩を2回続けない)
    private float attackDamage = 0.0F;   // 前に大砲を出してから受けたダメージ(保存する)
    private boolean attackPending = false; // ダメージがたまった: 区切りで大砲を出す(保存する)
    @Nullable
    private LivingEntity aimTarget = null; // いまねらっている相手(保存しない)
    private int aimRecheck = 0;
    private int lastDamageAnimTick = -1000; // 最後にダメージのアニメを流した時刻(サーバー側)
    private int lastHurtSoundTick = -1000;  // 最後にダメージの音を鳴らした時刻(サーバー側)
    private int deathTicks = 0;          // 倒されてからの経過tick
    private int leadTargetId = -1;       // 先読みしているプレイヤー
    @Nullable
    private Vec3 leadLastPos = null;     // そのプレイヤーの、前の tick の位置
    private Vec3 leadVelocity = Vec3.ZERO; // そのプレイヤーの横の動き(1tick ぶん)

    // 画面側: 大砲の向き(前の tick と、いまの tick。フレームの間でなめらかにする)
    private float aimYawO = 0.0F;
    private float aimYawC = 0.0F;
    private float aimPitchO = 0.0F;
    private float aimPitchC = 0.0F;
    // 画面側: アニメの切りかえを見張る
    private State lastAnimState = State.SLEEP;
    private int lastAnimStep = -1;
    private int lastAnimShot = -1;

    public ManAtLegsEntity(EntityType<? extends ManAtLegsEntity> type, Level level) {
        super(type, level);
        this.xpReward = 30;
        this.setMaxUpStep(STEP_UP_HEIGHT);
        this.setPersistenceRequired();
        // 頭の当たり判定(体の一部)。番号は本体の番号のすぐあと(クイーンチャッピー・エンダードラゴンと同じやり方)
        this.parts = new ManAtLegsPart[]{new ManAtLegsPart(this, 0)};
        this.setId(ENTITY_COUNTER.getAndAdd(this.parts.length + 1) + 1);
        this.refreshHeadBox();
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
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);     // ノックバックで動かない
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(STATE, State.SLEEP.ordinal());
        this.entityData.define(FACING, Direction.SOUTH.get2DDataValue());
        this.entityData.define(STEP, 0);
        this.entityData.define(SHOT, 0);
        this.entityData.define(AIM_YAW, 0.0F);
        this.entityData.define(AIM_PITCH, 0.0F);
    }

    // 追いかける・歩き回る・見回すAIは使わない(tick で自分で動かす)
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

    private static boolean isAttackState(State s) {
        return s == State.ATTACK_OPEN || s == State.ATTACK_FIRE || s == State.ATTACK_REST
                || s == State.ATTACK_RESET || s == State.ATTACK_CLOSE;
    }

    // 当たり判定の高さが、いまの状態(眠っている・起きている)と合っていなければ作り直す(両側。
    // 眠りは最初の値なので、画面側には変化の知らせが来ないことがある)
    private void keepDimensions() {
        float h = this.getState() == State.SLEEP ? SLEEP_HEIGHT : HEIGHT;
        if (Math.abs(this.getBbHeight() - h) > 0.01F) {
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
            this.refreshDimensions();   // 眠る・起きるで高さが変わる
        }
    }

    // 眠っている間は、地上に出ている頭の上だけの大きさ
    @Override
    public EntityDimensions getDimensions(Pose pose) {
        EntityDimensions base = super.getDimensions(pose);
        return this.getState() == State.SLEEP ? EntityDimensions.scalable(base.width, SLEEP_HEIGHT) : base;
    }

    // 広げた足がはみ出していても、消えずに描かれるように
    @Override
    public AABB getBoundingBoxForCulling() {
        return new AABB(this.getX() - CULL_HALF_WIDTH, this.getY(), this.getZ() - CULL_HALF_WIDTH,
                this.getX() + CULL_HALF_WIDTH, this.getY() + CULL_HEIGHT, this.getZ() + CULL_HALF_WIDTH);
    }

    // ---- 当たり判定(ユーザーの指定: 頭だけ) ----
    // 本体の箱(WIDTH・HEIGHT = 足もとの低い箱)は、歩く・落ちるためだけ。攻撃は当たらない(isPickable が false。ピクミン・オッチンの当たりにも使わない)。
    // 当たるのは頭の箱だけ(ManAtLegsPart = Forge の PartEntity。ピクミン・オッチンの当たりは MultiBoxBody)。
    // 頭は モデルの head_bottom(y64〜76)+ head_top(y76〜101、横40px・前後32px)。眠っている間は、地上に出ている頭の上だけ。
    // 頭のゆれ・開いた おわん・起きるときのジャンプには合わせない(立っているときの頭の位置)。倒されたあとは当たらない
    private static final double HEAD_SIDE_HALF = 20.0D / 16.0D;    // 頭の横の半分(モデルの横 ±20px)
    private static final double HEAD_DEPTH_HALF = 16.0D / 16.0D;   // 頭の前後の半分(モデルの前後 ±16px)
    private static final double HEAD_BOTTOM = 64.0D / 16.0D;       // 頭の下(モデルの y64 = おわんの底)
    private static final double HEAD_TOP = 101.0D / 16.0D;         // 頭のてっぺん(モデルの y101)
    private static final double HEAD_CENTER = (HEAD_BOTTOM + HEAD_TOP) * 0.5D;
    private static final double SLEEP_HEAD_TOP = (101.0D - 80.0D) / 16.0D;   // 眠っている間の頭のてっぺん(眠るアニメで 80px 沈む)

    private final ManAtLegsPart[] parts;
    private AABB headBox;
    private boolean headActive = true;

    // 頭の箱を、いまの位置・状態に合わせて置き直す(両側、毎tick)
    private void refreshHeadBox() {
        Vec3 pos = this.position();
        Direction f = this.getFacing();
        boolean sideways = f == Direction.EAST || f == Direction.WEST;   // 向きで、横と前後が入れかわる
        double hx = sideways ? HEAD_DEPTH_HALF : HEAD_SIDE_HALF;
        double hz = sideways ? HEAD_SIDE_HALF : HEAD_DEPTH_HALF;
        boolean sleep = this.getState() == State.SLEEP;
        double bottom = sleep ? 0.0D : HEAD_BOTTOM;
        double top = sleep ? SLEEP_HEAD_TOP : HEAD_TOP;
        this.headBox = new AABB(pos.x - hx, pos.y + bottom, pos.z - hz, pos.x + hx, pos.y + top, pos.z + hz);
        this.headActive = !this.isDeadOrDying() && this.getState() != State.DEAD;
        if (this.parts != null) {
            for (ManAtLegsPart part : this.parts) {
                part.refreshBox();
            }
        }
    }

    // その番号の箱(0 = 頭だけ。まだ作っていなければ null)
    @Nullable
    public AABB boxAt(int index) {
        return index == 0 ? this.headBox : null;
    }

    public boolean isBoxActive(int index) {
        return index == 0 && this.headActive && this.headBox != null;
    }

    // その範囲に、頭が触れているか(ピクミン・オッチンの当たり)
    @Override
    public boolean bodyIntersects(AABB area) {
        return this.isBoxActive(0) && this.headBox.intersects(area);
    }

    // 頭の箱(投げたピクミンがくっつく)
    public AABB headBox() {
        return this.headBox;
    }

    // 頭の真ん中(見張り砲台がねらう所)
    public Vec3 headCenter() {
        return this.headBox.getCenter();
    }

    // 頭までの距離の2乗(バクダン岩の爆発)
    public double distanceToBodySqr(Vec3 pos) {
        return this.isBoxActive(0) ? this.headBox.distanceToSqr(pos) : Double.MAX_VALUE;
    }

    // 本体の箱には、攻撃が当たらない(当たるのは頭の箱 = 体の一部)
    @Override
    public boolean isPickable() {
        return false;
    }

    // 本体の箱が低いので、天井の低い所では頭がブロックに入ることがある: 窒息・圧死のダメージは受けない(ダマグモインフェルノと同じ)
    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL)
                || source.is(net.minecraft.world.damagesource.DamageTypes.CRAMMING)
                || super.isInvulnerableTo(source);
    }

    // 目の高さ = 頭の真ん中(眠っている間は、地上に出ている頭の上)
    @Override
    protected float getStandingEyeHeight(Pose pose, EntityDimensions dimensions) {
        return this.getState() == State.SLEEP ? (float) (SLEEP_HEAD_TOP * 0.5D) : (float) HEAD_CENTER;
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

    // どうくつのボスとして出すとき(CaveTravel.placeBoss): 決めた向きで、眠った状態にする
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

    // 移動: 歩いている一歩の間だけ横に動く(落ちる動きはふつうどおり)
    @Override
    public void travel(Vec3 input) {
        Vec3 v = this.getDeltaMovement();
        Vec3 step = (!this.level().isClientSide && this.getState() == State.WALK && this.stepTicksLeft > 0)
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
        this.refreshHeadBox();
        if (this.level().isClientSide) {
            this.aimYawO = this.aimYawC;
            this.aimPitchO = this.aimPitchC;
            this.aimYawC = this.entityData.get(AIM_YAW);
            this.aimPitchC = this.entityData.get(AIM_PITCH);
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
        switch (this.getState()) {
            case SLEEP -> {
                if (this.findTarget(WAKE_RANGE) != null) {
                    this.wakeUp();
                }
            }
            case WAKE_UP -> {
                if (this.stateTicks >= WAKE_UP_TICKS) {
                    this.setState(State.IDLE);
                }
            }
            case IDLE -> this.tickIdle();
            case WALK -> this.tickWalk();
            case ATTACK_OPEN -> {
                // 大砲が出たら、OPEN_PAUSE_TICKS 真下を向いたまま一呼吸(ユーザーの指定)→ FIRST_SHOT_DELAY_TICKS ねらうだけ → 撃つ
                if (this.stateTicks >= OPEN_TICKS) {
                    LivingEntity target = this.findAimTarget();
                    if (target == null) {
                        this.setState(State.ATTACK_RESET);
                    } else if (this.stateTicks >= OPEN_TICKS + OPEN_PAUSE_TICKS) {
                        this.aimAt(target);
                        if (this.stateTicks >= OPEN_TICKS + OPEN_PAUSE_TICKS + FIRST_SHOT_DELAY_TICKS) {
                            this.startBurst();
                        }
                    }
                }
            }
            case ATTACK_FIRE -> this.tickFire();
            case ATTACK_REST -> {
                LivingEntity target = this.findAimTarget();
                if (target == null) {
                    this.setState(State.ATTACK_RESET);
                } else {
                    this.aimAt(target);
                    if (this.stateTicks >= REST_TICKS) {
                        this.startBurst();
                    }
                }
            }
            case ATTACK_RESET -> {
                // 大砲を真下へ戻してから閉じる(横を向いたまま頭の中へしまうと、めりこむので)
                boolean done = this.turnAim(0.0F, 0.0F);
                if (done || this.stateTicks >= AIM_RESET_MAX_TICKS) {
                    this.setAim(0.0F, 0.0F);
                    this.setState(State.ATTACK_CLOSE);
                    this.playSound(ManAtLegsSounds.CLOSE, HATCH_VOLUME, 1.0F);
                }
            }
            case ATTACK_CLOSE -> {
                if (this.stateTicks >= CLOSE_TICKS) {
                    this.setState(State.IDLE);
                }
            }
            case BREAK -> {
                // 休憩: その場で大きく息をするアニメ(rest)。終わったら、また歩く
                if (this.attackPending) {
                    this.lastWasBreak = false;
                    this.startAttack();   // ダメージがたまった: 休憩をやめて大砲を出す
                    break;
                }
                if (this.stateTicks >= BREAK_TICKS) {
                    this.setState(State.IDLE);
                }
            }
        }
    }

    // 振り払い: 頭にくっついているピクミンを落として、倒す(SHAKE_STAND_UP_TICKS で起き上がって、また戦う)。
    // ほぼ真下(足元)へ落とす(ダマグモインフェルノと同じ)。落ちるダメージはピクミンにはない
    private void shakeOffLatched() {
        java.util.List<PikminEntity> list = this.level().getEntitiesOfClass(PikminEntity.class, this.getBoundingBoxForCulling().inflate(2.0D),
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

    // ★大砲を1発撃つごとの吹き飛ばし(ユーザーの指定): 頭にくっついているピクミンを、頭の真ん中から外へ吹き飛ばして倒す
    private static final double SHOT_FLING_SPEED = 0.5D;       // 横へ飛ぶ速さ
    private static final double SHOT_FLING_UP = 0.35D;         // 上へ飛ぶ速さ

    // 大砲を撃つたびに: 頭にくっついているピクミンを吹き飛ばす(SHAKE_STAND_UP_TICKS で起き上がって、また戦う)
    private void flingLatchedOnShot() {
        java.util.List<PikminEntity> list = this.level().getEntitiesOfClass(PikminEntity.class, this.getBoundingBoxForCulling().inflate(2.0D),
                p -> p.isAlive() && p.getLatchTarget() == this);
        for (PikminEntity p : list) {
            double dx = p.getX() - this.getX();
            double dz = p.getZ() - this.getZ();
            double dist = Math.sqrt(dx * dx + dz * dz);
            double angle = dist < 0.01D ? this.random.nextDouble() * Math.PI * 2.0D : Math.atan2(dz, dx);
            p.knockDown(SHAKE_STAND_UP_TICKS, this);   // くっつきも、ここではなれる
            p.setDeltaMovement(Math.cos(angle) * SHOT_FLING_SPEED, SHOT_FLING_UP, Math.sin(angle) * SHOT_FLING_SPEED);
            p.hurtMarked = true;
            p.hasImpulse = true;
        }
        if (!list.isEmpty()) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.HOSTILE, 2.0F, 0.5F);
        }
    }

    private void wakeUp() {
        this.setState(State.WAKE_UP);
        // 眠っている頭(地面の上)にくっついていたピクミンは、飛び上がるときに、はなれる
        for (PikminEntity p : this.level().getEntitiesOfClass(PikminEntity.class, this.getBoundingBoxForCulling(),
                p -> p.getLatchTarget() == this)) {
            p.unlatch();
        }
        this.playSound(ManAtLegsSounds.WAKE, WAKE_VOLUME, 1.0F);
    }

    // 音を鳴らす(体の位置から、まわりのみんなに聞こえる)
    private void playSound(net.minecraftforge.registries.RegistryObject<net.minecraft.sounds.SoundEvent> sound,
                           float volume, float pitch) {
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(), sound.get(), SoundSource.HOSTILE, volume, pitch);
    }

    // 近づく相手: いちばん近いプレイヤー(クリエイティブ・スペクテイターはのぞく)
    @Nullable
    private Player findTarget(double range) {
        return this.level().getNearestPlayer(this.getX(), this.getY(), this.getZ(), range,
                EntitySelector.NO_CREATIVE_OR_SPECTATOR);
    }

    // 撃つ相手: 近くに見えている見張り砲台があれば、砲台を優先する(ユーザーの指定)。なければ、近づく相手のプレイヤー
    @Nullable
    private LivingEntity findAimTarget() {
        Player player = this.findTarget(CHASE_RANGE);
        if (player == null) {
            this.aimTarget = null;
            return null;   // プレイヤーがいなくなったら、しまう(ふだんどおり)
        }
        // 近くの相手から(ユーザーの指定)。毎tick 探すと重いので、AIM_RECHECK_TICKS ごとに選び直す(いまの相手がだめになったらすぐ)
        if (--this.aimRecheck <= 0 || this.aimTarget == null || !this.canAimAt(this.aimTarget)) {
            this.aimRecheck = AIM_RECHECK_TICKS;
            this.aimTarget = this.findNearestAimTarget();
        }
        return this.aimTarget != null ? this.aimTarget : player;
    }

    // 大砲にいちばん近い、ねらえる相手(プレイヤー・オッチン・ピクミン・見張り砲台)
    @Nullable
    private LivingEntity findNearestAimTarget() {
        Vec3 axle = this.axlePos();
        LivingEntity best = null;
        double bestDist = CHASE_RANGE * CHASE_RANGE;
        for (LivingEntity e : this.level().getEntitiesOfClass(LivingEntity.class, this.getBoundingBox().inflate(CHASE_RANGE),
                this::canAimAt)) {
            double d = e.position().add(0.0D, e.getBbHeight() * 0.5D, 0.0D).distanceToSqr(axle);
            if (d < bestDist && this.hasLineOfSight(e)) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    // 大砲でねらってよい相手か(弾が当たる相手。頭にくっついている・乗っている・倒れているピクミンはのぞく)
    private boolean canAimAt(LivingEntity e) {
        if (!e.isAlive() || e == this || e.isPassenger()) {
            return false;
        }
        if (e.distanceToSqr(this) > CHASE_RANGE * CHASE_RANGE) {
            return false;
        }
        if (e instanceof Player p) {
            return !p.isCreative() && !p.isSpectator();
        }
        if (e instanceof PikminEntity pikmin) {
            return pikmin.getLatchTarget() != this && !pikmin.isDowned();
        }
        if (e instanceof SentryTurretEntity turret) {
            return turret.canLure();
        }
        return e instanceof OatchiEntity;
    }

    private double horizontalDistanceTo(Entity e) {
        double dx = e.getX() - this.getX();
        double dz = e.getZ() - this.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ---- 歩く ----

    // 待機: プレイヤーがいれば歩き出す(近くにいても、決めたセット数はその場で足踏みする。ユーザーの指定)
    private void tickIdle() {
        Player target = this.findTarget(CHASE_RANGE);
        if (target == null) {
            return;
        }
        if (this.attackPending) {
            this.lastWasBreak = false;
            this.startAttack();   // ダメージがたまった: すぐ大砲を出す
            return;
        }
        // 歩き始め: プレイヤーにいちばん近い足から。何セット歩くかも、ここで決める
        this.stepLeg = this.nearestLeg(target);
        int sets = SETS_MIN + this.random.nextInt(SETS_MAX - SETS_MIN + 1);
        this.stepsBeforeAttack = sets * LEG_NAMES.length;
        this.setState(State.WALK);
        this.startStep(target);
    }

    // 決めたセット数を歩いた: 休憩か攻撃かを抽選(前回が休憩なら、必ず攻撃。ユーザーの指定: 休憩を2回続けない)
    private void chooseBreakOrAttack() {
        boolean rest = !this.lastWasBreak && this.random.nextBoolean();
        this.lastWasBreak = rest;
        this.stepVelocity = Vec3.ZERO;
        if (rest) {
            this.setState(State.BREAK);
        } else {
            this.startAttack();
        }
    }

    // 歩いている間: 一歩が終わったら、決めたセット数を歩いたか見て、休憩か攻撃かの抽選か、次の足(左回り)へ。
    // プレイヤーが近いときは、進まずにその場で足踏み(startStep が止まる距離より先へ進まない)。プレイヤーがいなければ止まる
    private void tickWalk() {
        if (--this.stepTicksLeft > 0) {
            return;
        }
        // 足が地面に着いた(一歩のアニメの終わり)
        float stepPitch = 0.9F + this.random.nextFloat() * 0.2F;
        if (this.stepFar) {
            this.playSound(ManAtLegsSounds.STEP_FAR, STEP_FAR_VOLUME, stepPitch);
        } else {
            this.playSound(ManAtLegsSounds.STEP, STEP_VOLUME, stepPitch);
        }
        this.stepVelocity = Vec3.ZERO;
        Player target = this.findTarget(CHASE_RANGE);
        if (target == null) {
            this.setState(State.IDLE);
            return;
        }
        if (this.attackPending) {
            this.lastWasBreak = false;
            this.startAttack();   // ダメージがたまった: 一歩の区切りで大砲を出す(ユーザーの指定)
            return;
        }
        if (--this.stepsBeforeAttack <= 0) {
            this.chooseBreakOrAttack();
            return;
        }
        this.stepLeg = (this.stepLeg + 1) % LEG_NAMES.length;
        this.startStep(target);
    }

    // 一歩を始める: プレイヤーとの距離で大きさを決めて、プレイヤーのほうへ進む動きを決める
    private void startStep(Player target) {
        double dist = this.horizontalDistanceTo(target);
        this.stepFar = dist > FAR_STEP_DISTANCE;
        int ticks = this.stepFar ? FAR_STEP_TICKS : NEAR_STEP_TICKS;
        // 止まる距離より先へは進まない
        double length = Math.min(this.stepFar ? FAR_STEP_LENGTH : NEAR_STEP_LENGTH, dist - STOP_DISTANCE);
        length = Math.max(length, 0.0D);
        Vec3 dir = new Vec3(target.getX() - this.getX(), 0.0D, target.getZ() - this.getZ()).normalize();
        this.stepVelocity = dir.scale(length / ticks);
        this.stepTicksLeft = ticks;
        this.stepCount++;
        this.entityData.set(STEP, (this.stepCount & 0xFFFFFF) * 8 + (this.stepFar ? 4 : 0) + this.stepLeg);
    }

    // プレイヤーにいちばん近い足(体の向きから見て、前か後ろか・右か左か)
    private int nearestLeg(Entity target) {
        float yawRad = this.getFacing().toYRot() * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(yawRad), 0.0D, Mth.cos(yawRad));
        Vec3 right = new Vec3(-forward.z, 0.0D, forward.x);   // 体の右(前を向いて右手のほう)
        Vec3 d = new Vec3(target.getX() - this.getX(), 0.0D, target.getZ() - this.getZ());
        boolean front = d.dot(forward) >= 0.0D;
        boolean onRight = d.dot(right) >= 0.0D;
        if (front) {
            return onRight ? 0 : 1;   // 右前・左前
        }
        return onRight ? 3 : 2;       // 右後ろ・左後ろ
    }

    // ---- 大砲の攻撃 ----

    private void startAttack() {
        this.shakeOffLatched();   // 大砲を出すとき、頭にくっついたピクミンを振り払う(ユーザーの指定)
        this.attackPending = false;
        this.attackDamage = 0.0F;
        this.aimTarget = null;
        this.stepVelocity = Vec3.ZERO;
        this.stepTicksLeft = 0;
        this.burstsDone = 0;
        this.leadLastPos = null;   // 先読みを最初から
        this.setAim(0.0F, 0.0F);
        this.setState(State.ATTACK_OPEN);
        this.playSound(ManAtLegsSounds.OPEN, HATCH_VOLUME, 1.0F);
    }

    private void startBurst() {
        this.shotsLeft = SHOTS_PER_BURST;
        this.shotTimer = 0;   // 1発目はすぐ
        this.setState(State.ATTACK_FIRE);
    }

    // 連射: プレイヤーへ向けながら、SHOT_INTERVAL ごとに1発。撃ち終わったら休む(3回目のあとは、しまう)
    private void tickFire() {
        LivingEntity target = this.findAimTarget();
        if (target == null) {
            this.setState(State.ATTACK_RESET);
            return;
        }
        this.aimAt(target);
        if (this.shotTimer > 0) {
            this.shotTimer--;
            return;
        }
        if (this.shotsLeft > 0) {
            this.fireBullet();
            this.shotsLeft--;
            this.shotTimer = SHOT_INTERVAL - 1;
            return;
        }
        this.burstsDone++;
        this.setState(this.burstsDone >= BURSTS ? State.ATTACK_RESET : State.ATTACK_REST);
    }

    // ねらっているプレイヤーの横の動き(1tick に進む量)。位置の変わり方から出す(サーバーでは、プレイヤーの速さの値があてにならないので)。
    // LEAD_MAX_SPEED より速い分は読まない = 歩いていると当たり、走ると外れる
    private Vec3 trackTargetVelocity(Entity target) {
        Vec3 now = target.position();
        if (target.getId() != this.leadTargetId || this.leadLastPos == null) {
            this.leadTargetId = target.getId();
            this.leadVelocity = Vec3.ZERO;
        } else {
            Vec3 delta = now.subtract(this.leadLastPos);
            delta = new Vec3(delta.x, 0.0D, delta.z);
            if (delta.lengthSqr() > 1.0D) {
                delta = Vec3.ZERO;   // テレポートなど
            }
            this.leadVelocity = this.leadVelocity.scale(1.0D - LEAD_SMOOTHING).add(delta.scale(LEAD_SMOOTHING));
        }
        this.leadLastPos = now;
        double speed = this.leadVelocity.length();
        return speed > LEAD_MAX_SPEED ? this.leadVelocity.scale(LEAD_MAX_SPEED / speed) : this.leadVelocity;
    }

    // 大砲の軸の位置(ワールド)
    private Vec3 axlePos() {
        return this.position().add(0.0D, AXLE_HEIGHT, 0.0D);
    }

    // ねらう向き(大砲の軸からプレイヤーの体の真ん中へ。動いていれば少し先)に、AIM_TURN_SPEED ずつ近づける
    private void aimAt(Entity target) {
        Vec3 body = target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D);
        Vec3 axle = this.axlePos();
        // 先読み: 弾が届くまでの時間に、プレイヤーが動く先をねらう(動きは LEAD_MAX_SPEED までしか読まない)
        double flightTicks = body.distanceTo(axle) / BULLET_SPEED;
        Vec3 world = body.add(this.trackTargetVelocity(target).scale(flightTicks)).subtract(axle);
        if (world.lengthSqr() < 1.0E-6D) {
            return;
        }
        Vec3 m = this.worldToModel(world.normalize());
        // 砲身の向き(モデルの中) = (-sin(上下) sin(左右), -cos(上下), -sin(上下) cos(左右))
        float pitch = (float) Math.acos(Mth.clamp(-m.y, -1.0D, 1.0D));
        float yaw = (float) Mth.atan2(-m.x, -m.z);
        this.turnAim(yaw, Math.min(pitch, AIM_MAX_PITCH));
    }

    // 大砲の向きを、目標へ1tick ぶん近づける。着いたら true
    private boolean turnAim(float targetYaw, float targetPitch) {
        float yaw = this.entityData.get(AIM_YAW);
        float pitch = this.entityData.get(AIM_PITCH);
        float dYaw = Mth.wrapDegrees((targetYaw - yaw) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        float dPitch = targetPitch - pitch;
        float newYaw = yaw + Mth.clamp(dYaw, -AIM_TURN_SPEED, AIM_TURN_SPEED);
        float newPitch = pitch + Mth.clamp(dPitch, -AIM_TURN_SPEED, AIM_TURN_SPEED);
        newYaw = Mth.wrapDegrees(newYaw * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        this.setAim(newYaw, newPitch);
        return Math.abs(dPitch) <= AIM_TURN_SPEED && (Math.abs(dYaw) <= AIM_TURN_SPEED || newPitch < 0.05F);
    }

    private void setAim(float yaw, float pitch) {
        this.entityData.set(AIM_YAW, yaw);
        this.entityData.set(AIM_PITCH, pitch);
    }

    // いまの砲身の向き(ワールド)
    private Vec3 barrelDirection() {
        float yaw = this.entityData.get(AIM_YAW);
        float pitch = this.entityData.get(AIM_PITCH);
        Vec3 m = new Vec3(-Mth.sin(pitch) * Mth.sin(yaw), -Mth.cos(pitch), -Mth.sin(pitch) * Mth.cos(yaw));
        return this.modelToWorld(m);
    }

    // 画面側の描き方(GeckoLib)と同じ: モデルは Y の軸で (180 - 体の向き) 度だけ回して置かれる
    private Vec3 modelToWorld(Vec3 m) {
        return rotateY(m, (180.0F - this.getYRot()) * Mth.DEG_TO_RAD);
    }

    private Vec3 worldToModel(Vec3 w) {
        return rotateY(w, -(180.0F - this.getYRot()) * Mth.DEG_TO_RAD);
    }

    private static Vec3 rotateY(Vec3 v, float a) {
        double c = Mth.cos(a);
        double s = Mth.sin(a);
        return new Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
    }

    // 銃口から、砲身の向きへ1発
    private void fireBullet() {
        Vec3 dir = this.barrelDirection();
        Vec3 muzzle = this.axlePos().add(dir.scale(MUZZLE_LENGTH));
        ManAtLegsBulletEntity bullet = new ManAtLegsBulletEntity(this.level(), this, muzzle, dir.scale(BULLET_SPEED));
        this.level().addFreshEntity(bullet);
        this.flingLatchedOnShot();   // 撃つたびに、頭にくっついたピクミンを吹き飛ばす(ユーザーの指定)
        this.shotCount++;
        this.entityData.set(SHOT, this.shotCount);
        this.level().playSound(null, muzzle.x, muzzle.y, muzzle.z, ManAtLegsSounds.SHOT.get(),
                SoundSource.HOSTILE, SHOT_VOLUME, 0.95F + this.random.nextFloat() * 0.1F);
        if (this.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SMOKE, muzzle.x, muzzle.y, muzzle.z, 3, 0.05D, 0.05D, 0.05D, 0.02D);
        }
    }

    // 画面側: 大砲の向き(フレームの間をなめらかに。ラジアン)
    public float getAimYaw(float partialTick) {
        return Mth.rotLerp(partialTick, this.aimYawO * Mth.RAD_TO_DEG, this.aimYawC * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
    }

    public float getAimPitch(float partialTick) {
        return Mth.lerp(partialTick, this.aimPitchO, this.aimPitchC);
    }

    // 画面側: 大砲をプログラムで向けるか(攻撃している間)
    public boolean isAiming() {
        return isAttackState(this.getState());
    }

    // ---- ダメージ ----

    // 眠っている間に生き物に攻撃されると起きる。起きているときは、ダメージのアニメ(頭がぐらっとゆれる)
    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (!hurt || this.level().isClientSide || !this.isAlive()) {
            return hurt;
        }
        State s = this.getState();
        if (s == State.SLEEP) {
            if (source.getEntity() instanceof LivingEntity) {
                this.wakeUp();   // 起こしたときは、起きる音だけ
            }
            return hurt;
        }
        // 大砲を出すためにダメージをためる(起きる途中・大砲を出している間・もう決まっているときは数えない)
        if (s != State.WAKE_UP && !isAttackState(s) && !this.attackPending) {
            this.attackDamage += amount;
            if (this.attackDamage >= this.getMaxHealth() * ATTACK_DAMAGE_RATIO) {
                this.attackPending = true;
            }
        }
        if (this.tickCount - this.lastHurtSoundTick >= HURT_SOUND_COOLDOWN) {
            this.lastHurtSoundTick = this.tickCount;
            this.playSound(ManAtLegsSounds.HURT, HURT_VOLUME, 0.9F + this.random.nextFloat() * 0.2F);
        }
        if (s != State.WAKE_UP && this.tickCount - this.lastDamageAnimTick >= DAMAGE_ANIM_COOLDOWN) {
            this.lastDamageAnimTick = this.tickCount;
            this.triggerAnim("damage_controller", "damage");
        }
        return hurt;
    }

    // ---- 倒される ----

    // マイクラのふつうのダメージ音は使わない(hurt で、間をあけて「ガンッ」を鳴らす)
    @Override
    @Nullable
    protected net.minecraft.sounds.SoundEvent getHurtSound(DamageSource source) {
        return null;
    }

    // マイクラのふつうの死ぬ音は使わない(爆発の音を鳴らす)
    @Override
    @Nullable
    protected net.minecraft.sounds.SoundEvent getDeathSound() {
        return null;
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!this.level().isClientSide) {
            this.stepVelocity = Vec3.ZERO;
            this.stepTicksLeft = 0;
            this.setState(State.DEAD);
            this.bossEvent.removeAllPlayers();
        }
    }

    // 倒されたあと: ふくらんで → 爆発(BOOM_TICK)→ 部品が散らばったまま → DEATH_TOTAL_TICKS で消える。
    // マイクラのふつうの倒れ方(横に倒れる・1秒で消える)はしない
    @Override
    protected void tickDeath() {
        this.deathTicks++;
        if (this.level().isClientSide) {
            return;
        }
        if (this.deathTicks == BOOM_TICK) {
            this.explode();
        }
        if (this.deathTicks >= DEATH_TOTAL_TICKS && !this.isRemoved()) {
            this.level().broadcastEntityEvent(this, (byte) 60);   // 消えるときの白いけむり
            this.remove(RemovalReason.KILLED);
        }
    }

    // 爆発の見た目と音(ブロックは壊さない・まわりにダメージもない)
    private void explode() {
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        double x = this.getX();
        double y = this.getY() + BOOM_HEIGHT;
        double z = this.getZ();
        level.sendParticles(ParticleTypes.EXPLOSION, x, y, z, BOOM_EXPLOSIONS, BOOM_SPREAD, BOOM_SPREAD, BOOM_SPREAD, 0.0D);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y, z, BOOM_SMOKE, BOOM_SPREAD, BOOM_SPREAD, BOOM_SPREAD, 0.08D);
        level.sendParticles(ParticleTypes.FLAME, x, y, z, BOOM_FLAMES, BOOM_SPREAD * 0.6D, BOOM_SPREAD * 0.6D, BOOM_SPREAD * 0.6D, 0.15D);
        level.playSound(null, x, y, z, ManAtLegsSounds.EXPLODE.get(), SoundSource.HOSTILE, BOOM_VOLUME, 1.0F);
    }

    // ---- ボスの体力バー ----

    // 起きている間、BOSS_BAR_RANGE 以内のプレイヤーに見せる(眠っている間は見せない)
    private void updateBossBarPlayers() {
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        boolean show = this.getState() != State.SLEEP && this.isAlive();
        for (ServerPlayer player : serverLevel.players()) {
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
    public void stopSeenByPlayer(ServerPlayer player) {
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

    // ---- 保存 ----
    // 途中の状態(起きる・歩く・攻撃)は、待機にして保存する

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("ManAtLegsAsleep", this.getState() == State.SLEEP);
        tag.putInt("ManAtLegsFacing", this.getFacing().get2DDataValue());
        tag.putBoolean("ManAtLegsLastBreak", this.lastWasBreak);
        tag.putFloat("ManAtLegsAttackDamage", this.attackDamage);
        tag.putBoolean("ManAtLegsAttackPending", this.attackPending);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.lastWasBreak = tag.getBoolean("ManAtLegsLastBreak");
        this.attackDamage = tag.getFloat("ManAtLegsAttackDamage");
        this.attackPending = tag.getBoolean("ManAtLegsAttackPending");
        if (tag.contains("ManAtLegsFacing")) {
            this.setFacing(Direction.from2DDataValue(tag.getInt("ManAtLegsFacing")));
        }
        if (tag.contains("ManAtLegsAsleep")) {
            this.setState(tag.getBoolean("ManAtLegsAsleep") ? State.SLEEP : State.IDLE);
        }
        if (this.hasCustomName()) {
            this.bossEvent.setName(this.getDisplayName());
        }
    }

    // ---- アニメ ----

    private static final String ANIM = "animation.man_at_legs.";
    private static final RawAnimation SLEEP_ANIM = RawAnimation.begin().thenLoop(ANIM + "sleep");
    private static final RawAnimation WAKE_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "wake_up");
    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop(ANIM + "idle");
    // 休憩: 大きく息を吸うように頭を下げてから、上下して落ち着く(3秒 = BREAK_TICKS)
    private static final RawAnimation REST_ANIM = RawAnimation.begin().thenLoop(ANIM + "rest");
    private static final RawAnimation OPEN_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "attack_open");
    private static final RawAnimation AIM_ANIM = RawAnimation.begin().thenLoop(ANIM + "attack_idle");
    private static final RawAnimation DEATH_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "death");
    private static final RawAnimation DAMAGE_ANIM = RawAnimation.begin().thenPlay(ANIM + "damage");
    private static final RawAnimation FIRE_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "attack_fire");
    private static final RawAnimation CLOSE_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "attack_close");
    private static final RawAnimation[] STEP_ANIMS = new RawAnimation[LEG_NAMES.length];
    private static final RawAnimation[] FAR_STEP_ANIMS = new RawAnimation[LEG_NAMES.length];
    static {
        for (int i = 0; i < LEG_NAMES.length; i++) {
            STEP_ANIMS[i] = RawAnimation.begin().thenPlay(ANIM + "step_" + LEG_NAMES[i]);
            FAR_STEP_ANIMS[i] = RawAnimation.begin().thenPlay(ANIM + "step_far_" + LEG_NAMES[i]);
        }
    }
    // ★アニメの切りかえの補間(tick)。一歩から次の一歩へ・攻撃の途中は 0(アニメがおくれてずれないように)
    private static final int ANIM_TRANSITION = 4;

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main_controller", ANIM_TRANSITION, state -> {
            State s = this.getState();
            AnimationController<ManAtLegsEntity> controller = state.getController();
            State before = this.lastAnimState;
            if (s != before) {
                boolean smooth = !(s == State.WALK && before == State.WALK)
                        && !(isAttackState(s) && isAttackState(before));
                controller.transitionLength(smooth ? ANIM_TRANSITION : 0);
                this.lastAnimState = s;
            }
            if (s == State.WALK) {
                int step = this.entityData.get(STEP);
                if (step != this.lastAnimStep) {
                    // 新しい一歩: 前の状態が歩きなら補間なしで、アニメを最初から
                    controller.transitionLength(before == State.WALK ? 0 : ANIM_TRANSITION);
                    controller.forceAnimationReset();
                    this.lastAnimStep = step;
                }
                int leg = step & 3;
                boolean far = (step & 4) != 0;
                return state.setAndContinue(far ? FAR_STEP_ANIMS[leg] : STEP_ANIMS[leg]);
            }
            if (s == State.ATTACK_FIRE) {
                int shot = this.entityData.get(SHOT);
                if (shot != this.lastAnimShot) {
                    // 1発ごとに、撃つアニメ(反動)を最初から
                    controller.transitionLength(0);
                    controller.forceAnimationReset();
                    this.lastAnimShot = shot;
                }
                return state.setAndContinue(FIRE_ANIM);
            }
            return switch (s) {
                case SLEEP -> state.setAndContinue(SLEEP_ANIM);
                case WAKE_UP -> state.setAndContinue(WAKE_ANIM);
                case ATTACK_OPEN -> state.setAndContinue(OPEN_ANIM);
                case ATTACK_REST, ATTACK_RESET -> state.setAndContinue(AIM_ANIM);
                case ATTACK_CLOSE -> state.setAndContinue(CLOSE_ANIM);
                case BREAK -> state.setAndContinue(REST_ANIM);
                case DEAD -> state.setAndContinue(DEATH_ANIM);
                default -> state.setAndContinue(IDLE_ANIM);
            };
        }).setAnimationSpeedHandler(entity ->
                // 歩いている間だけ、一歩のアニメを STEP_SLOWNESS 倍の時間をかけて流す
                entity.getState() == State.WALK ? 1.0D / STEP_SLOWNESS : 1.0D));
        // ダメージ(頭だけゆれる)。ふだんのアニメに重ねて流す(サーバーから triggerAnim で合図したときだけ)
        controllers.add(new AnimationController<>(this, "damage_controller", 0, state -> PlayState.STOP)
                .triggerableAnim("damage", DAMAGE_ANIM));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
