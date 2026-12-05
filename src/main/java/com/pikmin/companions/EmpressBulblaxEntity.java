package com.pikmin.companions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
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

// クイーンチャッピー(ボス)。その場から動かず、向きも変えない。
// 眠る → 攻撃されて起きる → 待機。ダメージがたまると 振り払い → 左右に転がる(壁から壁へ) → 待機。ときどき幼生を産む。
// 当たり判定は、体の向き(東西南北のどれか)に合わせた、横長の四角1つ(makeBoundingBox)。
// ピクミンの「投げて当てる・くっつく・殴る」は、ふつうの当たり判定を使うので、そのまま体のどこにでも当たる
public class EmpressBulblaxEntity extends Monster implements GeoEntity, MultiBoxBody {

    // ---- ★ステータス ----
    public static final double MAX_HEALTH = 400.0D;            // 最大HP
    public static final double ARMOR = 4.0D;                   // 防御力

    // ---- ★大きさの倍率(ユーザーの指定で大きくした。1.0 = モデルそのままの大きさ: 横4.1・長さ11.6・高さ4)。
    //      見た目(EmpressBulblaxClient)・当たり判定・体の曲がる中心(EmpressPose)・登録の大きさ(EmpressBulblaxes)が、みんなこれに合わせて変わる ----
    public static final float SCALE = 1.5F;

    // ---- ★当たり判定(ユーザーの指定: モデルに合わせる)。モデルの骨の大きさ(ピクセル ÷ 16)から決めた箱(倍率 1.0 のとき) ----
    // 1行 = {前の端, 後ろの端(真ん中から頭のほうが +), 横の半分, 下, 上}(ブロック)
    // 0番が本体の当たり判定(いちばん太い、おなかの真ん中)。1番から先は、体の一部(EmpressBulblaxPart)
    private static final double[][] BODY_BOXES = scaled(new double[][] {
            {0.0D, -2.125D, 2.0625D, 0.0D, 4.0D},          // 0: おなかの真ん中(abdomen_3)
            {5.5625D, 3.875D, 1.0D, 0.9375D, 3.5D},        // 1: 頭(上あご・下あご・目)
            {3.875D, 2.125D, 1.3125D, 0.0D, 3.375D},       // 2: 胴体(abdomen_1 と足)
            {2.125D, 0.0D, 1.6875D, 0.25D, 3.625D},        // 3: おなかの前(abdomen_2)
            {-2.125D, -4.25D, 1.6875D, 0.25D, 3.625D},     // 4: おなかの後ろ(abdomen_4)
            {-4.25D, -6.0D, 1.3125D, 0.5D, 3.375D},        // 5: おしり(abdomen_5)
    });
    private static final double BODY_FRONT = 5.5625D * SCALE;  // 真ん中から頭の先まで
    private static final double BODY_BACK = 6.0D * SCALE;      // 真ん中からおしりの先まで
    // (体の一部を探すときに広げる距離は MultiBoxBody.SEARCH_MARGIN_*。前はここで 7.0 × SCALE)

    // 倍率 1.0 の数を、SCALE 倍にする
    private static double[][] scaled(double[][] raw) {
        double[][] out = new double[raw.length][];
        for (int i = 0; i < raw.length; i++) {
            out[i] = new double[raw[i].length];
            for (int j = 0; j < raw[i].length; j++) {
                out[i][j] = raw[i][j] * SCALE;
            }
        }
        return out;
    }

    // ---- ★アニメの長さ(tick。アニメのファイルに合わせてある) ----
    private static final int WAKE_UP_TICKS = 40;               // wake_up 2秒
    private static final int HURT_TICKS = 20;                  // damage 1秒
    private static final int SHAKE_TICKS = 30;                 // shake_off 1.5秒
    private static final int ROLL_TURN_TICKS = 40;             // roll_left / roll_right の1回転 2秒
    private static final int LARVA_ANIM_TICKS = 10;            // spqwn_larva 0.5秒(1匹ごとに1回流す)
    private static final int OPEN_EYES_AT = 5;                 // 起きるアニメの、この時点で目を開ける(眠りの絵をやめる)

    // ---- ★ダメージアニメ ----
    private static final int HURT_COOLDOWN = 40;               // ダメージアニメのあと、次のダメージアニメまでの間(tick)

    // ---- ★振り払い ----
    private static final float SHAKE_DAMAGE_RATIO = 0.08F;     // 振り払いを始める、たまったダメージ(最大HPに対する割合。0.08 で 32)
    private static final double SHAKE_RADIUS = 3.0D;           // 体のまわり、この範囲(ブロック)のピクミンを吹き飛ばす
    private static final int SHAKE_FLING_TICK = 5;             // 吹き飛ばす時点(アニメの最初の揺れ 0.25秒)
    private static final double SHAKE_FLING_SPEED = 0.8D;      // 吹き飛ばす強さ(横)
    private static final double SHAKE_FLING_UP = 0.5D;         // 吹き飛ばす強さ(上)
    private static final int SHAKE_STAND_UP_TICKS = 100;       // 吹き飛ばされたピクミンが起き上がるまで(tick)
    private static final double SHAKE_ONE_WAY_SPREAD = 0.25D;   // 振り払いでまとめて飛ばすとき、前後にばらけさせる量(0 で、みんな真横)
    private static final double SHAKE_FAR_SIDE_SPEED_MULT = 1.6D; // 飛ばす向きと反対がわにいたピクミンの、横の強さの倍率(体を飛びこえる)
    private static final double SHAKE_FAR_SIDE_UP = 0.8D;       // 飛ばす向きと反対がわにいたピクミンの、上の強さ
    private static final int WAKE_FLING_TICK = 12;            // 起きるアニメで、ピクミンを吹き飛ばす時点(tick。0.6秒 = 頭を振り始めるところ)

    // ---- ★回転攻撃 ----
    private static final int[] ROLL_TURNS = {1, 2, 1};         // 回転の回数(1回目は壁まで、2回目は反対の壁まで、3回目は部屋の真ん中まで)
    private static final double ROLL_MAX_DISTANCE_PER_TURN = 20.0D; // 1回転で進む距離の上限(ブロック)。遠いときは回転の回数を増やす(すべって見えないように)
    private static final double WALL_DETECT_RANGE = 24.0D;     // 壁を探す距離(ブロック)。壁がなければ、ここまでを壁とみなす
    private static final double WALL_DETECT_STEP = 0.25D;      // 壁を探すときの、1歩の細かさ(ブロック)
    private static final double WALL_MARGIN = 0.1D;            // 壁の手前に残すすきま(ブロック。めりこみ防止)
    private static final float ROLL_DAMAGE = 10.0F;            // 回転に当たったときのダメージ
    private static final float LARVA_CRUSH_EXTRA_DAMAGE = 10.0F; // ベビーチャッピーをつぶすとき、残りの体力に足すダメージ(一撃で倒れるように)
    private static final int ROLL_HIT_INTERVAL = 10;          // 同じ相手に、次にダメージを与えるまで(tick)
    private static final double ROLL_KNOCKBACK = 1.2D;         // 回転に当たったときの吹き飛ばし(横)
    private static final double ROLL_KNOCKBACK_UP = 0.4D;      // 回転に当たったときの吹き飛ばし(上)
    private static final double ROLL_HIT_INFLATE = 0.3D;       // 回転の当たる範囲を、体よりこれだけ広げる(ブロック)
    private static final int ROLL_SOUND_INTERVAL = 10;         // ゴロゴロの音の間隔(tick)
    // 左右とアニメが逆に見えるときは、これを false にする(roll_left で、体の右へ動くようになる)
    private static final boolean ROLL_LEFT_MOVES_LEFT = true;

    // ---- ★落石(転がって壁に当たったとき) ----
    private static final double ROCK_TARGET_RANGE = 32.0D;     // この距離のプレイヤーの真上に、1つずつ落とす(ブロック)
    // ★のこりHPで落石が激しくなる(ユーザーの指定): HP の割合がこれより下なら、次の段階
    private static final float ROCK_RAGE_RATIO_1 = 2.0F / 3.0F;
    private static final float ROCK_RAGE_RATIO_2 = 1.0F / 3.0F;
    // ★段階ごとの、プレイヤーのまわりに追加で落とす数(真上の1つとは別)と、落とす範囲(プレイヤーからの距離、ブロック)
    private static final int[] ROCK_EXTRA_COUNT = {0, 2, 4};
    private static final double[] ROCK_EXTRA_MAX_DIST = {0.0D, 6.0D, 8.0D};
    private static final double ROCK_EXTRA_MIN_DIST = 2.5D;
    // ★落石どうしの、いちばん近い間かく(重ならないように)と、場所を探す回数
    private static final double ROCK_SPACING = 2.5D;
    private static final int ROCK_SPOT_TRIES = 12;
    private static final float WALL_HIT_VOLUME = 2.0F;         // 壁に当たったときの音の大きさ

    // ---- ★幼生の産出 ----
    private static final int LARVA_COUNT = 1;                  // 1回に産む数(ユーザーの指定: 3秒に1匹)
    private static final int LARVA_INTERVAL = 60;              // 産む間隔(tick。60 = 3秒、起きて待機している間に数える)
    private static final int LARVA_MAX = 10;                   // まわりにいられる幼生の最大数
    private static final double LARVA_COUNT_RANGE = 32.0D;     // 幼生を数える範囲(ブロック)
    private static final int LARVA_SPAWN_AT = 5;               // 1回のアニメの、この時点で1匹出す(おなかがふくらみきったところ)

    // ---- ★ボスのHPゲージ ----
    private static final double BOSS_BAR_RANGE = 48.0D;        // この距離のプレイヤーに、HPゲージを見せる(起きている間)

    // ---- 状態 ----
    public enum State { SLEEP, WAKE_UP, IDLE, HURT, SHAKE_OFF, ROLL_LEFT, ROLL_RIGHT, SPAWN_LARVA, DEAD }

    private static final EntityDataAccessor<Integer> STATE =
            SynchedEntityData.defineId(EmpressBulblaxEntity.class, EntityDataSerializers.INT);
    // 向き(東西南北。Direction の 2D の番号)。当たり判定の形を、画面側でも同じにするために伝える
    private static final EntityDataAccessor<Integer> FACING =
            SynchedEntityData.defineId(EmpressBulblaxEntity.class, EntityDataSerializers.INT);
    // いびきの合図(いびきを鳴らすたびに増える)。画面側は、これに合わせて はなちょうちんを最初からふくらませる
    private static final EntityDataAccessor<Integer> SNORE_PULSE =
            SynchedEntityData.defineId(EmpressBulblaxEntity.class, EntityDataSerializers.INT);

    // ---- ★音 ----
    private static final int SNORE_LOOP_TICKS = 190;           // いびきのくり返し(tick。音の長さ 9.49秒 = はなちょうちんの3回の呼吸)
    private static final float SNORE_VOLUME = 1.5F;            // いびきの大きさ(1.0 で16ブロック、1.5 で24ブロックまで届く)
    private static final float VOICE_VOLUME = 2.0F;            // 起きる・振り払い・転がり始めの大きさ(2.0 で32ブロック)
    private static final double STOP_SOUND_RANGE = 64.0D;      // 起きたとき、この距離のプレイヤーの、いびきを止める
    private static final float LAY_LARVA_VOLUME = 1.0F;        // 幼生を産む音の大きさ
    private static final int DEATH_FALL_DELAY_TICKS = 23;      // 倒されてから、倒れ始めるまで(tick。倒れるのに20tick → 声の「ドスン」2.15秒で倒れきる)
    private static final int DEATH_TOTAL_TICKS = 56;           // 倒されてから、体が消えるまで(tick。声の長さ 2.8秒)
    private static final int HURT_SOUND_COOLDOWN = 20;        // ダメージの声の間隔(tick。ピクミンが何匹で殴っても、1秒に1回まで)

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final ServerBossEvent bossEvent = new ServerBossEvent(this.getDisplayName(),
            BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);

    private int stateTicks = 0;           // いまの状態になってからの経過tick(両側で数える)
    private int snoreTimer = 0;           // 次のいびきまで(サーバー側)
    private int lastHurtSoundTick = -1000; // 最後にダメージの声を出した時刻(サーバー側)
    private int deathTicks = 0;           // 倒されてからの経過tick
    private int snoreClock = -1;          // 最後のいびきの合図からの経過tick(画面側。-1 = まだ合図がない)
    private float cycleDamage = 0.0F;     // 前の攻撃サイクルが終わってから受けたダメージ
    private int hurtCooldown = 0;
    private int larvaTimer = 0;
    private int larvaLeft = 0;            // このあと産む数

    // 回転攻撃(サーバー側だけ)
    private int rollLeg = 0;              // いま何回目の転がりか(0 〜 ROLL_TURNS.length-1)
    private int rollSign = 1;             // 1回目に転がる向き(+1 = 体の左、-1 = 体の右)
    private int rollSignForLeg = 1;       // いまの転がりの向き
    private int rollLegTicks = 0;         // この転がりの長さ(tick)
    private double rollSpeed = 0.0D;      // この転がりの速さ(ブロック/tick)
    private double rollRemaining = 0.0D;  // この転がりで、あと進む距離(ブロック)
    private double rollFirstWall = 0.0D;  // 1回目の向きの、壁までの距離
    private double rollOtherWall = 0.0D;  // 反対の向きの、壁までの距離
    private boolean rollBlocked = false;  // 思わぬものにぶつかって、止まった
    private final Map<Integer, Integer> rollHitTimes = new HashMap<>();   // 相手ごとの、最後にダメージを与えた時刻

    // 画面側: 前のアニメの状態(回転のアニメの前後は、補間しない)
    private State lastAnimState = State.SLEEP;

    // 体の一部の当たり判定(頭・胴体・おなかの前・おなかの後ろ・おしり)
    private final EmpressBulblaxPart[] parts;

    public EmpressBulblaxEntity(EntityType<? extends EmpressBulblaxEntity> type, Level level) {
        super(type, level);
        this.xpReward = 50;
        this.setPersistenceRequired();
        this.parts = new EmpressBulblaxPart[BODY_BOXES.length - 1];
        for (int i = 0; i < this.parts.length; i++) {
            this.parts[i] = new EmpressBulblaxPart(this, i + 1);
        }
        // 体の一部の番号は、本体の番号のすぐあと(エンダードラゴンと同じやり方)
        this.setId(ENTITY_COUNTER.getAndAdd(this.parts.length + 1) + 1);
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

    private void refreshParts() {
        if (this.parts != null) {
            for (EmpressBulblaxPart part : this.parts) {
                part.refreshBox();
            }
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, MAX_HEALTH)
                .add(Attributes.ARMOR, ARMOR)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)            // 自分では歩かない
                .add(Attributes.ATTACK_DAMAGE, ROLL_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, 0.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);     // ノックバックで動かない
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(STATE, State.SLEEP.ordinal());
        this.entityData.define(FACING, Direction.SOUTH.get2DDataValue());
        this.entityData.define(SNORE_PULSE, 0);
    }

    // 追いかける・歩き回る・見回すAIは、ない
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
    }

    public Direction getFacing() {
        return Direction.from2DDataValue(this.entityData.get(FACING));
    }

    private void setFacing(Direction dir) {
        this.entityData.set(FACING, dir.get2DDataValue());
        this.lockRotation();
        this.reapplyPosition();   // 当たり判定の形を作り直す
        this.refreshParts();
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (STATE.equals(key)) {
            this.stateTicks = 0;
        }
        if (FACING.equals(key)) {
            this.reapplyPosition();
            this.refreshParts();
        }
        if (SNORE_PULSE.equals(key)) {
            this.snoreClock = 0;   // いびきが鳴ったので、はなちょうちんの動きを最初に戻す
        }
    }

    // はなちょうちんの大きさ(0 = なし、1 = いちばん大きい)。眠っている間だけ、チャッピーと同じふくらみ方。
    // いびきの合図からの時間で決める(いびきの音とずれないように)。画面側が毎フレーム呼ぶ
    public float getSnotBubbleSize(float partialTick) {
        if (this.getState() != State.SLEEP || this.snoreClock < 0) {
            return 0.0F;
        }
        return BulborbEntity.snotBubbleCurve((this.snoreClock + partialTick) / 20.0F);
    }

    // ---- 音 ----

    private void playVoice(net.minecraftforge.registries.RegistryObject<net.minecraft.sounds.SoundEvent> sound, float volume) {
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(), sound.get(), SoundSource.HOSTILE, volume, 1.0F);
    }

    // マイクラのふつうのダメージ音は使わない(ピクミンが殴るたびに鳴りっぱなしになるので、hurt で間をあけて鳴らす)
    @Override
    @Nullable
    protected net.minecraft.sounds.SoundEvent getHurtSound(DamageSource source) {
        return null;
    }

    // ダメージの声(HURT_SOUND_COOLDOWN に1回まで)
    private void playHurtSound() {
        if (this.tickCount - this.lastHurtSoundTick < HURT_SOUND_COOLDOWN) {
            return;
        }
        this.lastHurtSoundTick = this.tickCount;
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(), EmpressSounds.HURT.get(),
                SoundSource.HOSTILE, VOICE_VOLUME, 0.95F + this.random.nextFloat() * 0.1F);
    }

    // 眠っている間: SNORE_LOOP_TICKS ごとに、いびきを鳴らして、画面側に合図を送る
    private void tickSnore() {
        if (--this.snoreTimer <= 0) {
            this.snoreTimer = SNORE_LOOP_TICKS;
            this.playVoice(EmpressSounds.SNORE, SNORE_VOLUME);
            this.entityData.set(SNORE_PULSE, this.entityData.get(SNORE_PULSE) + 1);
        }
    }

    // 鳴っているいびきを、近くのプレイヤーの側で止める(起きたとき)
    private void stopSnore() {
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        for (ServerPlayer player : serverLevel.players()) {
            if (player.distanceToSqr(this) <= STOP_SOUND_RANGE * STOP_SOUND_RANGE) {
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundStopSoundPacket(
                        EmpressSounds.SNORE.getId(), SoundSource.HOSTILE));
            }
        }
    }

    // 眠りの絵(目を閉じた絵)を使うか
    public boolean areEyesClosed() {
        State s = this.getState();
        return s == State.SLEEP || (s == State.WAKE_UP && this.stateTicks < OPEN_EYES_AT);
    }

    // ---- 向きと当たり判定 ----

    // 体の前(頭の向き)と、体の左の向き(どちらも長さ1、横だけ)
    private Vec3 forward() {
        Direction d = this.getFacing();
        return new Vec3(d.getStepX(), 0.0D, d.getStepZ());
    }

    private Vec3 left() {
        // 南(+Z)を向いているとき、左は東(+X)
        Direction d = this.getFacing();
        return new Vec3(d.getStepZ(), 0.0D, -d.getStepX());
    }

    // 本体の当たり判定 = 0番の箱(コンストラクタの途中で呼ばれることもあるので、そのときは標準の形)
    @Override
    protected AABB makeBoundingBox() {
        if (this.entityData == null) {
            return super.makeBoundingBox();
        }
        return this.boxAt(0, this.position());
    }

    // i 番の箱が、どの骨についているか(体の真ん中から外へ順に。EmpressPose の骨の番号)
    private static final int[][] BOX_BONES = {
            {},                                       // 0: おなかの真ん中(動かない)
            {EmpressPose.FRONT, EmpressPose.NECK},    // 1: 頭
            {EmpressPose.FRONT, EmpressPose.NECK},    // 2: 胴体
            {EmpressPose.FRONT},                      // 3: おなかの前
            {EmpressPose.BACK},                       // 4: おなかの後ろ
            {EmpressPose.BACK, EmpressPose.TAIL},     // 5: おしり
    };
    // ★当たり判定の箱の曲がる向きが、アニメと左右逆に見えるときは -1 にする
    private static final double POSE_YAW_SIGN = 1.0D;

    // i 番の箱を、体の向きと、アニメでの体の曲がり具合(眠り・起きる・ダメージ・振り払い)に合わせて置いたもの。
    // 曲がって斜めになった箱は、それを囲む四角にする
    public AABB boxAt(int i, Vec3 pos) {
        double[] b = BODY_BOXES[i];
        Vec3 f = this.forward();
        Vec3 l = this.left();
        double minX = Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        for (int corner = 0; corner < 4; corner++) {
            double fw = (corner & 1) == 0 ? b[0] : b[1];          // 前への距離
            double lt = (corner & 2) == 0 ? b[2] : -b[2];         // 左への距離
            double[] posed = this.poseLocal(i, fw, lt, false);
            double wx = pos.x + f.x * posed[0] + l.x * posed[1];
            double wz = pos.z + f.z * posed[0] + l.z * posed[1];
            minX = Math.min(minX, wx);
            maxX = Math.max(maxX, wx);
            minZ = Math.min(minZ, wz);
            maxZ = Math.max(maxZ, wz);
        }
        return new AABB(minX, pos.y + b[3], minZ, maxX, pos.y + b[4], maxZ);
    }

    // 箱 i の中の点(まっすぐの体での、前への距離 fw・左への距離 lt)を、いまの体の曲がりに合わせて回す。
    // inverse = true なら逆(いまの曲がった体での点 → まっすぐの体での点)。戻り値は {前への距離, 左への距離}
    private double[] poseLocal(int i, double fw, double lt, boolean inverse) {
        int[] bones = BOX_BONES[i];
        int n = bones.length;
        for (int step = 0; step < n; step++) {
            // まっすぐ → 曲がり: 外がわの骨から順に(子の骨 → 親の骨)。逆はその反対の順で、逆向きに回す
            int k = inverse ? step : n - 1 - step;
            double yaw = Math.toRadians(POSE_YAW_SIGN * EmpressPose.yaw(this.getState(), this.stateTicks, bones[k]));
            if (inverse) {
                yaw = -yaw;
            }
            double pv = EmpressPose.PIVOT[bones[k]];
            double rf = fw - pv;
            double cos = Math.cos(yaw);
            double sin = Math.sin(yaw);
            double nl = lt * cos - rf * sin;
            double nf = lt * sin + rf * cos;
            fw = nf + pv;
            lt = nl;
        }
        return new double[] {fw, lt};
    }

    // ---- くっついているピクミン用(体が曲がっても、その部位といっしょに動くように) ----

    // 箱 i の大きさ {前の端, 後ろの端, 横の半分, 下, 上}(まっすぐの体で)
    public double[] boxSpec(int i) {
        return BODY_BOXES[i].clone();
    }

    // 世界の位置 → 箱 i の中の位置 {前への距離, 左への距離, 足元からの高さ}(まっすぐの体で)
    public double[] toLocal(int i, Vec3 world) {
        Vec3 rel = world.subtract(this.position());
        Vec3 f = this.forward();
        Vec3 l = this.left();
        double[] p = this.poseLocal(i, rel.x * f.x + rel.z * f.z, rel.x * l.x + rel.z * l.z, true);
        return new double[] {p[0], p[1], rel.y};
    }

    // 箱 i の中の位置(まっすぐの体で) → いまの曲がった体での、世界の位置
    public Vec3 toWorld(int i, double fw, double lt, double y) {
        double[] p = this.poseLocal(i, fw, lt, false);
        Vec3 f = this.forward();
        Vec3 l = this.left();
        return new Vec3(this.getX() + f.x * p[0] + l.x * p[1], this.getY() + y, this.getZ() + f.z * p[0] + l.z * p[1]);
    }

    // その場所にいちばん近い箱の番号(曲がった体の、箱そのものとの距離で比べる)
    public int closestBoxIndex(Vec3 world) {
        int best = 0;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < BODY_BOXES.length; i++) {
            double[] b = BODY_BOXES[i];
            double[] p = this.toLocal(i, world);
            double df = Math.max(0.0D, Math.max(p[0] - b[0], b[1] - p[0]));
            double dl = Math.max(0.0D, Math.abs(p[1]) - b[2]);
            double dy = Math.max(0.0D, Math.max(p[2] - b[4], b[3] - p[2]));
            double d = df * df + dl * dl + dy * dy;
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }

    // 体の箱すべて(本体と、体の一部)
    public AABB[] bodyBoxes() {
        AABB[] boxes = new AABB[BODY_BOXES.length];
        for (int i = 0; i < boxes.length; i++) {
            boxes[i] = this.boxAt(i, this.position());
        }
        return boxes;
    }

    // 体全体を囲む四角(見えているかの判定・まわりを探すとき用)
    public AABB fullBox() {
        AABB all = null;
        for (AABB b : this.bodyBoxes()) {
            all = all == null ? b : all.minmax(b);
        }
        return all;
    }

    // 体のどこか(どの箱か)が、その範囲に触れているか
    @Override
    public boolean bodyIntersects(AABB area) {
        for (AABB b : this.bodyBoxes()) {
            if (b.intersects(area)) {
                return true;
            }
        }
        return false;
    }

    // その場所にいちばん近い、体の箱
    public AABB closestBox(Vec3 pos) {
        AABB best = null;
        double bestDist = Double.MAX_VALUE;
        for (AABB b : this.bodyBoxes()) {
            double d = b.distanceToSqr(pos);
            if (d < bestDist) {
                bestDist = d;
                best = b;
            }
        }
        return best;
    }

    // 相手の体が、その範囲に触れているか(クイーンチャッピーは、体の一部も含める)
    // (ダマグモインフェルノも、頭と足の箱で見る = MultiBoxBody)
    public static boolean touches(LivingEntity target, AABB area) {
        if (target instanceof MultiBoxBody boss) {
            return boss.bodyIntersects(area);
        }
        return target.getBoundingBox().intersects(area);
    }

    // その範囲に触れている生き物の一覧(getEntitiesOfClass と同じ。ただしクイーンチャッピーは、体の一部に触れても入る)
    public static <T extends LivingEntity> List<T> hitsIn(Level level, Class<T> type, AABB area,
                                                           java.util.function.Predicate<? super T> filter) {
        List<T> list = new java.util.ArrayList<>(level.getEntitiesOfClass(type, area,
                e -> !(e instanceof MultiBoxBody) && filter.test(e)));
        for (LivingEntity boss : level.getEntitiesOfClass(LivingEntity.class,
                area.inflate(MultiBoxBody.SEARCH_MARGIN_XZ, MultiBoxBody.SEARCH_MARGIN_Y, MultiBoxBody.SEARCH_MARGIN_XZ),
                b -> b instanceof MultiBoxBody body && body.bodyIntersects(area))) {
            if (type.isInstance(boss) && filter.test(type.cast(boss))) {
                list.add(type.cast(boss));
            }
        }
        return list;
    }

    // 体の一部が画面の外にはみ出していても、消えずに描かれるように
    @Override
    public AABB getBoundingBoxForCulling() {
        return this.fullBox();
    }

    // 体の向きを、決めた向きに固定する(両側)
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

    // 動いても、体の向きを変えない
    @Override
    protected float tickHeadTurn(float yaw, float amount) {
        this.lockRotation();
        return amount;
    }

    // 出したとき: いちばん近いプレイヤーのほうを向く(東西南北のどれか)。そのあとは向きを変えない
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

    // ---- 動かない ----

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
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    // 移動: 転がっている間だけ横に動く(落ちる動きはふつうどおり)。ほかのときは、横に動かない
    @Override
    public void travel(Vec3 input) {
        Vec3 v = this.getDeltaMovement();
        Vec3 roll = this.rollVelocity();
        this.setDeltaMovement(roll.x, v.y, roll.z);
        super.travel(Vec3.ZERO);
    }

    // この tick に転がって進む動き(サーバー側。転がっていなければ 0)
    private Vec3 rollVelocity() {
        State s = this.getState();
        if (this.level().isClientSide || (s != State.ROLL_LEFT && s != State.ROLL_RIGHT)
                || this.rollBlocked || this.rollRemaining <= 0.0D) {
            return Vec3.ZERO;
        }
        double step = Math.min(this.rollSpeed, this.rollRemaining);
        this.rollRemaining -= step;
        return this.left().scale(this.rollSignForLeg * step);
    }

    // ---- 毎tick ----

    @Override
    public void tick() {
        super.tick();
        this.stateTicks++;
        if (this.snoreClock >= 0) {
            this.snoreClock++;
        }
        this.lockRotation();
        this.refreshParts();   // 体の一部を、本体の位置へ(両側)

        if (this.level().isClientSide || this.isDeadOrDying()) {
            return;
        }

        if (this.hurtCooldown > 0) {
            this.hurtCooldown--;
        }

        switch (this.getState()) {
            case SLEEP -> this.tickSnore();
            case WAKE_UP -> {
                // 起きるアニメで頭を振るとき、振り払いと同じように、くっついている・まわりのピクミンを吹き飛ばす
                if (this.stateTicks == WAKE_FLING_TICK) {
                    this.flingPikmin(null);
                }
                if (this.stateTicks >= WAKE_UP_TICKS) {
                    this.setState(State.IDLE);
                }
            }
            case IDLE -> this.tickIdle();
            case HURT -> {
                if (this.stateTicks >= HURT_TICKS) {
                    this.setState(State.IDLE);
                    this.hurtCooldown = HURT_COOLDOWN;
                }
            }
            case SHAKE_OFF -> this.tickShake();
            case ROLL_LEFT, ROLL_RIGHT -> this.tickRoll();
            case SPAWN_LARVA -> this.tickLarva();
            case DEAD -> { }
        }

        if (this.tickCount % 10 == 0) {
            this.updateBossBarPlayers();
        }
        this.bossEvent.setProgress(this.getHealth() / this.getMaxHealth());
    }

    // 待機: ダメージがたまっていれば振り払い、そうでなければ、ときどき幼生を産む
    private void tickIdle() {
        if (this.shouldShake()) {
            this.startShake();
            return;
        }
        if (++this.larvaTimer >= LARVA_INTERVAL) {
            this.larvaTimer = 0;
            if (EmpressLarvae.canSpawn(this, LARVA_MAX, LARVA_COUNT_RANGE)) {
                this.larvaLeft = LARVA_COUNT;
                this.setState(State.SPAWN_LARVA);
            }
        }
    }

    private boolean shouldShake() {
        return this.cycleDamage >= this.getMaxHealth() * SHAKE_DAMAGE_RATIO;
    }

    // ---- ダメージ ----

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (!hurt || this.level().isClientSide || !this.isAlive()) {
            return hurt;
        }
        State s = this.getState();
        if (s == State.SLEEP) {
            if (source.getEntity() instanceof LivingEntity) {
                this.setState(State.WAKE_UP);
                this.stopSnore();
                this.playVoice(EmpressSounds.WAKE, VOICE_VOLUME);
            }
            return hurt;
        }
        this.playHurtSound();   // 起きているときのダメージの声(起こしたときは、起きる声だけ)
        // 攻撃サイクルの間(振り払い・転がり)のダメージは、次の振り払いに数えない
        if (s == State.SHAKE_OFF || s == State.ROLL_LEFT || s == State.ROLL_RIGHT) {
            return hurt;
        }
        this.cycleDamage += amount;
        if (s == State.IDLE && this.hurtCooldown <= 0 && !this.shouldShake()) {
            this.setState(State.HURT);
        }
        return hurt;
    }

    // ---- 振り払い ----

    // 振り払いを始める。このあと転がる向き(1回目)を、ここで先に決めておく(ピクミンを、その反対へ飛ばすため)
    private void startShake() {
        this.setState(State.SHAKE_OFF);
        this.cycleDamage = 0.0F;
        this.rollSign = this.random.nextBoolean() ? 1 : -1;
        this.playVoice(EmpressSounds.SHAKE, VOICE_VOLUME);
    }

    private void tickShake() {
        if (this.stateTicks == SHAKE_FLING_TICK) {
            // 転がる向きの反対へ、ピクミンをまとめて吹き飛ばす(ユーザーの指定)
            this.flingPikmin(this.left().scale(-this.rollSign));
        }
        if (this.stateTicks >= SHAKE_TICKS) {
            this.startRoll();   // 振り払いのあとは、必ず転がる
        }
    }

    // 体にくっついているピクミンと、まわりのピクミンを、体の外へ吹き飛ばす(くっつきは knockDown ではなれる)。
    // flingDir が null なら、体の真ん中の線から外へ(起きるとき)。null でなければ、みんなその向きへまとめて
    private void flingPikmin(@Nullable Vec3 flingDir) {
        AABB area = this.fullBox().inflate(SHAKE_RADIUS, 1.0D, SHAKE_RADIUS);
        List<PikminEntity> list = this.level().getEntitiesOfClass(PikminEntity.class, area,
                p -> p.isAlive() && p.getOwnerUUID() != null && !p.isPassenger() && !p.isDowned());
        for (PikminEntity pikmin : list) {
            Vec3 dir;
            double speed = SHAKE_FLING_SPEED;
            double up = SHAKE_FLING_UP;
            if (flingDir == null) {
                dir = this.awayFromBody(pikmin.position());
            } else {
                // 少しだけ前後にばらけさせる(1か所に重ならないように)
                Vec3 f = this.forward();
                double spread = (this.random.nextDouble() * 2.0D - 1.0D) * SHAKE_ONE_WAY_SPREAD;
                dir = flingDir.add(f.scale(spread)).normalize();
                // 飛ばす向きと反対がわにいたピクミンは、体を飛びこえるように、強く・高く飛ばす
                Vec3 rel = pikmin.position().subtract(this.position());
                if (rel.x * flingDir.x + rel.z * flingDir.z < 0.0D) {
                    speed *= SHAKE_FAR_SIDE_SPEED_MULT;
                    up = SHAKE_FAR_SIDE_UP;
                }
            }
            pikmin.knockDown(SHAKE_STAND_UP_TICKS, this);
            pikmin.setDeltaMovement(dir.x * speed, up, dir.z * speed);
            pikmin.hurtMarked = true;
            pikmin.hasImpulse = true;
        }
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.HOSTILE, 2.0F, 0.5F);
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.CLOUD, this.getX(), this.getY() + 2.0D, this.getZ(),
                    40, 2.0D, 1.0D, 4.0D, 0.1D);
        }
    }

    // 体の真ん中の線(頭からおしり)から、その場所へ向かう横の向き(長さ1)。線の上なら、左右どちらかへ
    private Vec3 awayFromBody(Vec3 pos) {
        Vec3 f = this.forward();
        Vec3 rel = pos.subtract(this.position());
        double along = Mth.clamp(rel.x * f.x + rel.z * f.z, -BODY_BACK, BODY_FRONT);
        Vec3 out = new Vec3(rel.x - f.x * along, 0.0D, rel.z - f.z * along);
        if (out.lengthSqr() < 1.0E-4D) {
            out = this.left().scale(this.random.nextBoolean() ? 1.0D : -1.0D);
        }
        return out.normalize();
    }

    // ---- 回転攻撃 ----

    // 左右の壁までの距離を調べて、1回目の向きをランダムに決める
    private void startRoll() {
        // 1回目の向き(rollSign)は、振り払いを始めたときに決めてある
        this.rollFirstWall = this.freeDistance(this.rollSign);
        this.rollOtherWall = this.freeDistance(-this.rollSign);
        this.rollHitTimes.clear();
        this.playVoice(EmpressSounds.ROLL_START, VOICE_VOLUME);
        this.startRollLeg(0);
    }

    // 何回目の転がりを始める。距離から速さを決めて、アニメの終わりに着くようにする
    private void startRollLeg(int leg) {
        this.rollLeg = leg;
        double distance;
        if (leg == 0) {
            distance = this.rollFirstWall;                                    // 壁まで
        } else if (leg == 1) {
            distance = this.rollFirstWall + this.rollOtherWall;               // 反対の壁まで
        } else {
            distance = (this.rollFirstWall + this.rollOtherWall) * 0.5D;      // 部屋の真ん中まで
        }
        int sign = (leg % 2 == 0) ? this.rollSign : -this.rollSign;
        int turns = ROLL_TURNS[leg];
        while (distance / turns > ROLL_MAX_DISTANCE_PER_TURN) {
            turns++;
        }
        this.rollLegTicks = turns * ROLL_TURN_TICKS;
        this.rollSpeed = distance / this.rollLegTicks;
        this.rollRemaining = distance;
        this.rollBlocked = false;
        // +1 = 体の左。アニメの左右がモデルと逆なら ROLL_LEFT_MOVES_LEFT で入れかえる
        boolean movesLeft = sign > 0;
        boolean playLeft = ROLL_LEFT_MOVES_LEFT == movesLeft;
        this.rollSignForLeg = sign;
        this.setState(playLeft ? State.ROLL_LEFT : State.ROLL_RIGHT);
    }


    private void tickRoll() {
        // 思わぬもの(ブロック)にぶつかったら、その転がりは、その場で回り終わるまで待つ(何度も回り続けない)
        if (this.horizontalCollision && this.rollRemaining > 0.0D && this.stateTicks > 1) {
            this.rollBlocked = true;
        }
        this.hitTouching();
        if (this.stateTicks % ROLL_SOUND_INTERVAL == 0) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    EmpressSounds.ROLL.get(), SoundSource.HOSTILE, VOICE_VOLUME, 0.95F + this.random.nextFloat() * 0.1F);
        }
        if (this.stateTicks >= this.rollLegTicks) {
            // 1回目・2回目は壁まで転がったので、壁に当たった衝撃で落石が落ちてくる(3回目は部屋の真ん中で止まる)
            if (this.rollLeg < 2) {
                this.hitWall();
            }
            if (this.rollLeg + 1 < ROLL_TURNS.length) {
                this.startRollLeg(this.rollLeg + 1);
            } else {
                this.endCycle();
            }
        }
    }

    // 壁に当たった: 大きな音と、近くの見張り砲台(なければプレイヤー(スペクテイター以外))の真上に落石
    private void hitWall() {
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                EmpressSounds.WALL_HIT.get(), SoundSource.HOSTILE, WALL_HIT_VOLUME, 1.0F);
        int rage = this.rockRage();
        java.util.List<net.minecraft.world.phys.Vec3> placed = new java.util.ArrayList<>();
        // 落とす相手: 近くに見張り砲台があれば、砲台を優先する(ユーザーの指定。砲台ごとに1つずつ)。なければプレイヤー
        java.util.List<net.minecraft.world.entity.Entity> targets = new java.util.ArrayList<>(
                serverLevel.getEntitiesOfClass(SentryTurretEntity.class, this.getBoundingBox().inflate(ROCK_TARGET_RANGE),
                        t -> t.canLure() && t.distanceToSqr(this) <= ROCK_TARGET_RANGE * ROCK_TARGET_RANGE));
        if (targets.isEmpty()) {
            for (ServerPlayer player : serverLevel.players()) {
                if (!player.isSpectator() && player.isAlive()
                        && player.distanceToSqr(this) <= ROCK_TARGET_RANGE * ROCK_TARGET_RANGE) {
                    targets.add(player);
                }
            }
        }
        for (net.minecraft.world.entity.Entity player : targets) {
            {
                if (FallingRockEntity.dropAt(serverLevel, player.getX(), player.getY(), player.getZ())) {
                    placed.add(player.position());
                }
                // のこりHPが少ないほど、まわりにも落とす(重ならない場所を探す)
                for (int i = 0; i < ROCK_EXTRA_COUNT[rage]; i++) {
                    for (int t = 0; t < ROCK_SPOT_TRIES; t++) {
                        double angle = this.random.nextDouble() * Math.PI * 2.0D;
                        double dist = ROCK_EXTRA_MIN_DIST
                                + this.random.nextDouble() * (ROCK_EXTRA_MAX_DIST[rage] - ROCK_EXTRA_MIN_DIST);
                        net.minecraft.world.phys.Vec3 spot = new net.minecraft.world.phys.Vec3(
                                player.getX() + Math.cos(angle) * dist, player.getY(), player.getZ() + Math.sin(angle) * dist);
                        boolean far = true;
                        for (net.minecraft.world.phys.Vec3 p : placed) {
                            double dx = p.x - spot.x;
                            double dz = p.z - spot.z;
                            if (dx * dx + dz * dz < ROCK_SPACING * ROCK_SPACING) {
                                far = false;
                                break;
                            }
                        }
                        if (far && FallingRockEntity.dropAt(serverLevel, spot.x, spot.y, spot.z)) {
                            placed.add(spot);
                            break;
                        }
                    }
                }
            }
        }
    }

    // 落石の激しさ(0 = ふつう・1 = 激しい・2 = とても激しい)。のこりHPの割合で決まる
    private int rockRage() {
        float ratio = this.getHealth() / this.getMaxHealth();
        return ratio > ROCK_RAGE_RATIO_1 ? 0 : ratio > ROCK_RAGE_RATIO_2 ? 1 : 2;
    }

    // 攻撃サイクルのおわり: 待機に戻る
    private void endCycle() {
        this.rollRemaining = 0.0D;
        this.cycleDamage = 0.0F;
        this.hurtCooldown = HURT_COOLDOWN;
        this.setState(State.IDLE);
    }

    // 体の左(sign=+1)・右(-1)へ、壁(またはがけ)にぶつからずに進める距離
    private double freeDistance(int sign) {
        Vec3 dir = this.left().scale(sign);
        AABB[] boxes = this.bodyBoxes();
        double free = 0.0D;
        for (double d = WALL_DETECT_STEP; d <= WALL_DETECT_RANGE; d += WALL_DETECT_STEP) {
            Vec3 offset = dir.scale(d);
            boolean blocked = false;
            for (AABB b : boxes) {   // 頭からおしりまで、体のどこかが壁に当たるか
                if (!this.level().noCollision(this, b.deflate(0.05D, 0.0D, 0.05D).move(0.0D, 0.1D, 0.0D).move(offset))) {
                    blocked = true;
                    break;
                }
            }
            // 足もとに床がない(がけ)なら、そこで止まる(いちばん太い、おなかの真ん中の下で見る)
            AABB center = boxes[0].deflate(0.05D, 0.0D, 0.05D).move(offset);
            boolean noFloor = this.level().noCollision(this, center.move(0.0D, -1.2D, 0.0D));
            if (blocked || noFloor) {
                break;
            }
            free = d;
        }
        return Math.max(0.0D, free - WALL_MARGIN);
    }

    // 転がっている体に触れたプレイヤー・ピクミン・オッチンに、ダメージと吹き飛ばし(相手ごとに間をあける)
    private void hitTouching() {
        AABB area = this.fullBox().inflate(ROLL_HIT_INFLATE);
        Vec3 push = this.left().scale(this.rollSignForLeg);
        // 当たる相手: まわりの生き物すべて(ユーザーの指定。ピクミン・オッチン・ほかの mob・ベビーチャッピーも)。
        // プレイヤーは、クリエイティブ・スペクテイター以外
        for (LivingEntity e : this.level().getEntitiesOfClass(LivingEntity.class, area,
                e -> e != this && e.isAlive() && !(e instanceof EmpressBulblaxEntity) && canRollHit(e)
                        && this.bodyIntersects(e.getBoundingBox().inflate(ROLL_HIT_INFLATE)))) {
            Integer last = this.rollHitTimes.get(e.getId());
            if (last != null && this.tickCount - last < ROLL_HIT_INTERVAL) {
                continue;
            }
            this.rollHitTimes.put(e.getId(), this.tickCount);
            // ベビーチャッピーは、一撃でつぶれる(ユーザーの指定)
            if (e instanceof BulborbLarvaEntity) {
                e.invulnerableTime = 0;
                e.hurt(this.damageSources().mobAttack(this), e.getHealth() + LARVA_CRUSH_EXTRA_DAMAGE);
                continue;
            }
            if (e.hurt(this.damageSources().mobAttack(this), ROLL_DAMAGE) && e.isAlive()) {
                // 進む向きへはね飛ばす(体の真ん中の線から外への向きも少し足す)
                Vec3 out = this.awayFromBody(e.position());
                Vec3 dir = push.add(out.scale(0.5D)).normalize();
                e.setDeltaMovement(dir.x * ROLL_KNOCKBACK, ROLL_KNOCKBACK_UP, dir.z * ROLL_KNOCKBACK);
                e.hurtMarked = true;
                e.hasImpulse = true;
            }
        }
    }

    // 転がりが当たる相手か(プレイヤーは、クリエイティブ・スペクテイター以外。ほかの生き物は全部)
    private static boolean canRollHit(LivingEntity e) {
        if (e instanceof Player player) {
            return !player.isCreative() && !player.isSpectator();
        }
        return true;
    }

    // ---- 幼生の産出 ----

    private void tickLarva() {
        int inCycle = this.stateTicks % LARVA_ANIM_TICKS;
        if (inCycle == LARVA_SPAWN_AT && this.larvaLeft > 0) {
            this.larvaLeft--;
            if (EmpressLarvae.spawn(this, this.larvaSpawnPos(), LARVA_MAX, LARVA_COUNT_RANGE)) {
                Vec3 p = this.larvaSpawnPos();
                this.level().playSound(null, p.x, p.y, p.z, EmpressSounds.LAY_LARVA.get(), SoundSource.HOSTILE,
                        LAY_LARVA_VOLUME, 0.9F + this.random.nextFloat() * 0.2F);
            }
        }
        if (this.stateTicks >= LARVA_COUNT * LARVA_ANIM_TICKS) {
            this.setState(State.IDLE);
        }
    }

    // 幼生を出す場所: おしりの先の、少し外
    public Vec3 larvaSpawnPos() {
        return this.position().subtract(this.forward().scale(BODY_BACK + 0.5D)).add(0.0D, 0.5D, 0.0D);
    }

    // ---- ボスのHPゲージ ----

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

    // マイクラのふつうの死ぬ音は使わない(die で、倒される声を鳴らす)
    @Override
    @Nullable
    protected net.minecraft.sounds.SoundEvent getDeathSound() {
        return null;
    }

    // 倒されたあと: 声の最後の「ドスン」(2.15秒)に合わせて倒れきるように、しばらく立ったまま → 倒れる → 声が終わるまで倒れたまま → 消える
    @Override
    protected void tickDeath() {
        this.deathTicks++;
        if (this.deathTicks <= DEATH_FALL_DELAY_TICKS) {
            return;   // 立ったまま
        }
        if (this.deathTime >= 19 && this.deathTicks < DEATH_TOTAL_TICKS) {
            return;   // 倒れたまま(標準では、ここで消えてしまう)
        }
        super.tickDeath();
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!this.level().isClientSide) {
            this.playVoice(EmpressSounds.DEATH, VOICE_VOLUME);
            this.stopSnore();   // 眠ったまま倒されたとき
            this.setState(State.DEAD);
            this.bossEvent.removeAllPlayers();
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        super.remove(reason);
        this.bossEvent.removeAllPlayers();
    }

    // ---- 保存 ----
    // 途中の状態(起きる・ダメージ・振り払い・転がり・産出)は、待機にして保存する(読みこんだとき破綻しないように)

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("EmpressAsleep", this.getState() == State.SLEEP);
        tag.putInt("EmpressFacing", this.getFacing().get2DDataValue());
        tag.putFloat("EmpressCycleDamage", this.cycleDamage);
        tag.putInt("EmpressLarvaTimer", this.larvaTimer);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("EmpressFacing")) {
            this.setFacing(Direction.from2DDataValue(tag.getInt("EmpressFacing")));
        }
        if (tag.contains("EmpressAsleep")) {
            this.setState(tag.getBoolean("EmpressAsleep") ? State.SLEEP : State.IDLE);
        }
        this.cycleDamage = tag.getFloat("EmpressCycleDamage");
        this.larvaTimer = tag.getInt("EmpressLarvaTimer");
        if (this.hasCustomName()) {
            this.bossEvent.setName(this.getDisplayName());
        }
    }

    @Override
    public void setCustomName(@Nullable net.minecraft.network.chat.Component name) {
        super.setCustomName(name);
        this.bossEvent.setName(this.getDisplayName());
    }

    // ---- アニメ(ファイルの中の名前は "wmpress_bulblax"・"damage"・"spqwn_larva" のまま使う) ----

    private static final String ANIM = "animation.wmpress_bulblax.";
    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop(ANIM + "idle");
    private static final RawAnimation SLEEP_ANIM = RawAnimation.begin().thenLoop(ANIM + "sleep");
    private static final RawAnimation WAKE_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "wake_up");
    private static final RawAnimation HURT_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "damage");
    private static final RawAnimation SHAKE_ANIM = RawAnimation.begin().thenPlayAndHold(ANIM + "shake_off");
    private static final RawAnimation ROLL_LEFT_ANIM = RawAnimation.begin().thenLoop(ANIM + "roll_left");
    private static final RawAnimation ROLL_RIGHT_ANIM = RawAnimation.begin().thenLoop(ANIM + "roll_right");
    private static final RawAnimation LARVA_ANIM = RawAnimation.begin().thenLoop(ANIM + "spqwn_larva");
    // ★ふつうのアニメの切りかえの補間(tick)。回転のアニメの前後は 0(ぐるっと回り戻るのを防ぐ)
    private static final int ANIM_TRANSITION = 4;

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main_controller", ANIM_TRANSITION, state -> {
            State s = this.getState();
            boolean rolling = s == State.ROLL_LEFT || s == State.ROLL_RIGHT;
            boolean wasRolling = this.lastAnimState == State.ROLL_LEFT || this.lastAnimState == State.ROLL_RIGHT;
            if (s != this.lastAnimState) {
                state.getController().transitionLength(rolling || wasRolling ? 0 : ANIM_TRANSITION);
                this.lastAnimState = s;
            }
            return switch (s) {
                case SLEEP -> state.setAndContinue(SLEEP_ANIM);
                case WAKE_UP -> state.setAndContinue(WAKE_ANIM);
                case HURT -> state.setAndContinue(HURT_ANIM);
                case SHAKE_OFF -> state.setAndContinue(SHAKE_ANIM);
                case ROLL_LEFT -> state.setAndContinue(ROLL_LEFT_ANIM);
                case ROLL_RIGHT -> state.setAndContinue(ROLL_RIGHT_ANIM);
                case SPAWN_LARVA -> state.setAndContinue(LARVA_ANIM);
                default -> state.setAndContinue(IDLE_ANIM);
            };
        }));
    }

    // ★アニメで動かさなくなった骨を、元の姿勢に戻す時間(tick)。GeckoLib の標準は1tickで、
    // 転がり終わり(体が -360度)から0度へ戻すときに、その場で猛スピードで1回転して見えた。ほぼ0にして、すぐ戻す
    // (0 にすると割り算で壊れるので、とても小さい値)
    private static final double BONE_RESET_TICKS = 0.001D;

    @Override
    public double getBoneResetTime() {
        return BONE_RESET_TICKS;
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
