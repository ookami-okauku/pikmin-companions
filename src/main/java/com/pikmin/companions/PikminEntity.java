package com.pikmin.companions;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.ArrayList;
import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

import net.minecraft.server.level.ServerPlayer;

import net.minecraft.world.entity.Entity;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.minecraft.world.phys.Vec3;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;

// 全色のピクミンに共通する土台のクラス
public abstract class PikminEntity extends PathfinderMob implements GeoEntity, ItemCollector {

    private final AnimatableInstanceCache cache =
            GeckoLibUtil.createInstanceCache(this);

    // 持ち主のUUID(いない場合は null)
    @Nullable
    private UUID ownerUUID;

    // 連れ歩き中なら true、解散中なら false
    private boolean following = false;

    // 「オゥ！」の音を、続けて鳴らしすぎないための記録
    private int lastCallSoundTick = -100;

    // 解散から呼ばれたときの、ジャンプの設定
    private static final double HOP_POWER = 0.3D;   // ジャンプの強さ(0.3 で、約0.5ブロック)
    private static final int HOP_DELAY = 8;         // ジャンプしてから、動き出すまでの時間(tick)
    private int hopDelay = 0;

    // 近づいたら自動で連れ歩きに戻る距離(ブロック)
    private static final double AUTO_FOLLOW_RANGE = 1.0D;

    // 解散した直後、一度離れるまで自動で戻らないための目印
    private boolean waitForOwnerToLeave = false;
    // アイテムを持ち主に渡したあとは、渡す距離(ItemCarrier の DELIVER_DISTANCE 2)より遠く、
    // この距離(ブロック、当たり判定の外側から)まで離れるまで戻らない。
    // 1ブロックで判定すると、渡した直後に「離れた」になって、次の作業の前に持ち主にふれて連れ歩きに戻っていた
    private static final double DELIVER_LEAVE_RANGE = 3.0D;
    private boolean waitAfterDeliver = false;

    // 倒れてから、自動で起き上がるまでの残り時間(tick)。-1 は、自動では起き上がらない
    private int autoStandTicks = -1;
    // 電気の壁でしびれている残り時間(tick。-1 = しびれていない)。0 になると死ぬ。ピクミンホイッスルで呼ぶと起き上がって治る
    private int shockTicks = -1;
    // ★しびれてから死ぬまでの時間(tick。100 = 5秒、ユーザーの指定)と、しびれている間の火花の間かく
    private static final int SHOCK_DEATH_TICKS = 100;
    private static final int SHOCK_SPARK_INTERVAL = 3;
    // パニック(毒・ウィザー・燃えている)の残り時間(tick)。0 になると死ぬ。ピクミンホイッスルで呼ぶか、自然に治れば助かる
    private int panicTicks = -1;
    // ★パニックになってから死ぬまでの時間(tick。100 = 5秒。電気でしびれたときと同じ、ユーザーの指定)
    private static final int PANIC_DEATH_TICKS = SHOCK_DEATH_TICKS;
    // ★なつき度1段階ごとに、パニック・しびれで死ぬまでの時間がのびる(tick。20 = 1秒、♥3 で 5秒 → 8秒。ユーザーの指定)
    private static final int AFFECTION_SURVIVE_TICKS_PER_LEVEL = 20;
    // ★♥3 の子は、振り払いで倒れたとき、早く起き上がる(起き上がるまでの時間の倍率。0.6 = 5秒 → 3秒。ユーザーの指定)
    private static final float AFFECTION_STAND_UP_RATIO = 0.6F;

    // 自動で起き上がったあとに、戦う相手(倒してきた敵)
    @Nullable
    private LivingEntity standUpTarget = null;

    // 投げられて飛んでいる最中かどうか
    private boolean thrown = false;

    // 突進(トツゲキ笛)
    private static final int CHARGE_TICKS = 10;        // 突進する時間(tick)。長いほど遠くへ行く
    private static final double CHARGE_SPEED = 0.9D;   // 1tickに進む距離。大きいほど速い
    private int chargeTicks = 0;
    private Vec3 chargeDir = Vec3.ZERO;
    private int chargeElapsed = 0;
    // ロックオンレンズで、この突進でねらっている敵(いなければ null。ユーザーの指定: 敵を追いかけて突進する)
    @Nullable
    private LivingEntity chargeTarget = null;
    // ★ロックオンした突進の、いちばん長い時間(tick。0.9 × 30 = 27ブロックまで追いかける)
    private static final int CHARGE_LOCK_MAX_TICKS = 30;
    // ★ロックオンした敵を追いかけるのをやめる距離(ブロック。これより離れたら、まっすぐ進む)
    private static final double CHARGE_LOCK_GIVE_UP = 24.0D;

    // 突進のあと、敵がいなければ連れ歩き状態に戻すための記録
    private boolean returnAfterCharge = false;
    private int afterChargeTicks = 0;
    private static final int AFTER_CHARGE_WAIT = 25;   // 突進が終わってから、敵を探して待つ時間(tick)

    // 投げられてからの経過tick
    private int thrownTicks = 0;

    // ロックオンレンズで、この投げでねらっている敵(いなければ null)
    @Nullable
    private LivingEntity lockOnTarget = null;

    // ★追加: 水に入っているときのダメージ(間隔tick・ダメージ量)
    private static final int WATER_DAMAGE_INTERVAL = 20;
    private static final float WATER_DAMAGE = 1.0F;

    // ★追加: 水に入っている時間(tick)
    private int waterTicks = 0;

    // ---- 育ち具合(葉 → つぼみ → 花) ----

    public static final int STAGE_LEAF = 0;
    public static final int STAGE_BUD = 1;
    public static final int STAGE_FLOWER = 2;

    // つぼみ・花の、攻撃力と速さの倍率(色ごとの基本の強さに、掛ける)
    private static final double BUD_ATTACK = 1.25D;
    private static final double BUD_SPEED = 1.1D;
    private static final double FLOWER_ATTACK = 1.5D;
    private static final double FLOWER_SPEED = 1.25D;

    // 育ち具合(画面側にも伝える)
    private static final EntityDataAccessor<Integer> GROWTH_STAGE =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.INT);

    // 倒れている状態(振り払いなどで倒されて、連れ歩きに戻るまで起き上がらない)
    private static final EntityDataAccessor<Boolean> DOWNED =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BOOLEAN);

    // 地面に埋まっている状態(岩ピクミンが踏みつぶし系の攻撃を受けたとき。ユーザーの指定。芽の見た目になる)
    private static final EntityDataAccessor<Boolean> BURIED =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BOOLEAN);
    // ★埋まってから、自動で引っこ抜けて飛び出るまで(tick。200 = 10秒。ユーザーの指定)
    public static final int BURY_AUTO_POP_TICKS = 200;
    // ★引っこ抜けたときに、ぴょんと上へ飛び出す勢い(芽を引き抜いたときと同じ)
    private static final double BURY_POP_HOP = 0.4D;
    private int buriedTicks = -1;            // 埋まってからの時間(-1 = 埋まっていない)
    @Nullable
    private LivingEntity buryAttacker;       // 埋めた敵(自動で飛び出たら、この敵とまた戦う)

    // 倍率を付け外しするための目印
    private static final UUID GROWTH_ATTACK_ID = UUID.fromString("5b0c6c1e-7a51-4f0e-9d2b-1c3e5a7f9b01");
    private static final UUID GROWTH_SPEED_ID = UUID.fromString("5b0c6c1e-7a51-4f0e-9d2b-1c3e5a7f9b02");
    private static final UUID GROWTH_FLYING_ID = UUID.fromString("5b0c6c1e-7a51-4f0e-9d2b-1c3e5a7f9b03");
    private static final UUID NORMAL_ATTACK_SCALE_ID = UUID.fromString("5b0c6c1e-7a51-4f0e-9d2b-1c3e5a7f9b04");

    // ★通常攻撃(殴る攻撃)のダメージの倍率。通常攻撃は無敵時間を無視するので、何匹もで殴ると強すぎないように下げる
    // (0.25 = 攻撃力の4分の1。色ごとの差・育ち具合・ゲキカラスプレーをかけたあとの攻撃力に、この倍率をかける。岩ピクミンの頭突きにも使う)
    protected static final double NORMAL_ATTACK_SCALE = 0.25D;

    // ★投げたピクミンが、ウジンコ(♂・♀)の頭の上から落ちて当たったら、一撃で倒す。
    // 「頭の上」= ピクミンの足が、ウジンコの高さのこの割合より上。体力に足して与えるダメージ(念のため)、音の大きさ、火花の数
    private static final double STOMP_HEIGHT_RATIO = 0.5D;
    private static final float STOMP_EXTRA_DAMAGE = 10.0F;
    private static final float STOMP_VOLUME = 1.0F;
    private static final int STOMP_PARTICLES = 8;

    // ---- 敵にくっつく(投げて敵に当たったとき。岩ピクミン以外) ----
    // ★くっついている間の攻撃の間隔(tick。20 = 1秒)。強さは、地面で殴る攻撃と同じ(NORMAL_ATTACK_SCALE)
    private static final int LATCH_ATTACK_INTERVAL = 20;
    // ★くっついてから、最初の攻撃までの時間(tick)
    private static final int LATCH_FIRST_ATTACK_DELAY = 10;
    // ★ピクミンの足が、敵の高さのこの割合より上なら、背中の上にくっつく(下なら、横にくっつく)
    private static final double LATCH_TOP_RATIO = 0.8D;
    // ★背中の上にくっつくとき、真ん中から離れてよい距離の割合(敵の幅の半分に対して)
    private static final double LATCH_TOP_SPREAD = 0.7D;
    // ★敵からこれ以上離れたら(テレポートなど)、はなれる(ブロック)
    private static final double LATCH_MAX_DISTANCE = 8.0D;

    // くっついている敵のエンティティ番号(-1 = くっついていない)と、くっついている場所(敵の向きを0にしたときの、敵の足元からの位置)。
    // 画面側でも同じ計算で位置を合わせるので、画面側にも伝える
    private static final EntityDataAccessor<Integer> LATCH_TARGET =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> LATCH_X =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> LATCH_Y =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> LATCH_Z =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.FLOAT);
    // クイーンチャッピーの、どの部位(箱の番号)にくっついているか(-1 = ふつうの敵)。
    // このときの LATCH_X/Y/Z は、その部位の中の位置(前への距離・高さ・左への距離。まっすぐの体で)
    private static final EntityDataAccessor<Integer> LATCH_PART =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.INT);

    // 次の攻撃までの残り時間(tick)
    private int latchAttackCooldown = 0;

    // ---- パニック(毒・ウィザー・燃えている) ----
    // ダメージを受ける状態異常になると、解散状態になって、あたりを走り回る。パニックの声をくり返す(画面側 client/PikminPanicSound)。
    // ピクミンホイッスルで呼ぶと、状態異常が治る(cureByWhistle)。自然に治ったら、解散状態のまま落ち着く
    // ★走り回る速さ(歩く速さの何倍か)と、走る先を選ぶ範囲(横・縦、ブロック)と、走る先を選び直す間隔(tick)
    private static final double PANIC_SPEED = 1.6D;
    private static final int PANIC_RANGE_XZ = 8;
    private static final int PANIC_RANGE_Y = 3;
    private static final int PANIC_REPATH_TICKS = 20;

    // パニック中か(画面側にも伝える。声を流すため)
    // 興奮状態(画面側で、葉っぱにピンクのもくもくを出す)
    private static final EntityDataAccessor<Boolean> DANCING =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> PANICKING =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BOOLEAN);

    // 画面側で流しているパニックの声(client/PikminPanicSound が使う。サーバー側では使わない)
    @Nullable
    public Object panicSoundHandle = null;

    // ---- アイテム拾い(持ち主がピクミンバックパックを付けているとき。ItemCarrier) ----
    // (registerGoals が、この下の初期化より先に呼ばれるので、初期化はしないで getItemCarrier で作る)
    private ItemCarrier itemCarrier;

    // 運んでいるアイテム(1つめの山を1個ぶん。画面側で、持つアニメ・アイテムの表示に使う)
    private static final EntityDataAccessor<ItemStack> CARRIED_ITEM =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.ITEM_STACK);

    // ---- 係のピクミン(ユーザーの指定: 畑・牧場の仕事だけをする専門のピクミン) ----
    // 畑の杭・牧場の杭で自分のピクミンを右クリックすると、近くの畑・牧場の係になる(もう一度で解任 → 連れ歩き)。
    // 係は: オニヨンに戻らない(持ち主が遠く・ログアウト・放っておいても)、笛・持ち主にふれても連れ歩きに戻らない、
    // 敵をねらわない、整地や関係ないアイテム拾いをしない、自分の畑・牧場の仕事だけ(持ち主がいなくても)。
    // 畑・牧場がなくなったら、解散状態に戻る。画面側へは WORK_KIND(0 なし・1 畑・2 牧場)と WORK_SITE(畑・牧場の番号 id)
    public static final byte WORK_NONE = 0;
    public static final byte WORK_FARM = 1;
    public static final byte WORK_PASTURE = 2;
    public static final byte WORK_LUMBER = 3;   // 木こりの係(LumberGoal)
    private static final EntityDataAccessor<Byte> WORK_KIND =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Long> WORK_SITE =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.LONG);
    // ★係の畑・牧場がまだあるか調べる間かく(tick)
    private static final int WORK_SITE_CHECK_INTERVAL = 100;

    // ---- 拠点の住人(ユーザーの指定。HomeBase) ----
    // 住人は連れ歩き・解散から外れて、拠点で自由に暮らす。笛で呼べない・持ち主が抜けてもオニヨンに戻らない。
    // 係は必ず住人(assignWork で住人にする)。係をやめても住人のまま。拠点の杭で外すと連れ歩きに戻る(leaveHome)
    private static final EntityDataAccessor<Boolean> RESIDENT =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BOOLEAN);
    // ---- 生活リズム(ユーザーの指定: 夕方に集まる・夜に寝る・朝に起きてのび。HomeLifeGoals.NightGoal) ----
    // 眠っている(画面側で横に寝かせて「Zzz」)・のびをしている(画面側で両手を上げる)
    private static final EntityDataAccessor<Boolean> SLEEPING =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> STRETCHING =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BOOLEAN);
    // ★のびをする時間(tick)・攻撃されて起きたあと、また眠るまでの時間(tick)
    private static final int STRETCH_TICKS = 30;
    private static final int WAKE_COOLDOWN_TICKS = 200;
    private int stretchTicks = 0;
    private int wakeCooldown = 0;

    public boolean isPikminSleeping() {
        return this.entityData.get(SLEEPING);
    }

    public void setPikminSleeping(boolean sleeping) {
        if (sleeping != this.isPikminSleeping()) {
            this.entityData.set(SLEEPING, sleeping);
        }
    }

    // ---- 家・名前(ユーザーの指定。いっしょに暮らす演出の5つ目) ----
    // 名前: 住人にすると自動で名前がつく(名札で変えられる)。名前は言語ファイルの name.pikmin_companions_mod.auto.<番号>
    public static final int AUTO_NAME_COUNT = 126;
    // ベテランのしるし: 係として働いた時間(tick)と倒した敵の数で、銅・銀・金の星(VETERAN 0〜3、画面側へ送る)
    private static final EntityDataAccessor<Byte> VETERAN =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BYTE);
    // なつき度の段階(0〜3、名前の横の ♥ のために画面側へ送る)
    private static final EntityDataAccessor<Byte> AFFECTION_LEVEL =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BYTE);
    // ★名前の横のハートの色(ピンク)
    private static final int AFFECTION_HEART_COLOR = 0xFF6FA8;
    // ★ベテランの点(働いた分 + 倒した敵 × KILL_POINTS)が、これ以上で 銅・銀・金
    private static final int[] VETERAN_SCORES = {30, 120, 300};
    // ★働いた時間の1点(tick。1200 = 1分)・敵を1匹倒した点
    private static final int WORK_TICKS_PER_POINT = 1200;
    private static final int KILL_POINTS = 2;
    // ★ベテランの星の色(銅・銀・金)
    private static final int[] VETERAN_COLORS = {0xD08850, 0xD8E0E8, 0xFFD040};
    // ★ベテランの係は、仕事が少し速い(1段階ごと): 木こりの力・歩く速さ
    public static final double VETERAN_WORK_BONUS = 0.15D;
    private static final double VETERAN_SPEED_BONUS = 0.05D;
    private static final UUID VETERAN_SPEED_ID = UUID.fromString("8e3a2f61-4c0b-4d7e-b5a9-2f6c1d9e7a33");
    // ★ベテランは攻撃力も上がる(1段階ごと。ユーザーの指定。係でなくても)
    private static final double VETERAN_ATTACK_BONUS = 0.10D;
    private static final UUID VETERAN_ATTACK_ID = UUID.fromString("3c7d1e95-2b4a-4f86-a0d3-9e5b7c2f1a48");
    private int veteranWorkTicks = 0;
    private int veteranKills = 0;

    public byte getVeteranLevel() {
        return this.entityData.get(VETERAN);
    }

    // ベテランポイント(働いた分 + 倒した敵 × KILL_POINTS)
    public int getVeteranPoints() {
        return this.veteranWorkTicks / WORK_TICKS_PER_POINT + this.veteranKills * KILL_POINTS;
    }

    // 次の段階に必要なポイント(金なら 0)
    public int getNextVeteranPoints() {
        int level = this.getVeteranLevel();
        return level < VETERAN_SCORES.length ? VETERAN_SCORES[level] : 0;
    }

    // ---- オニヨンにしまっても、名前とベテランを覚えておく(ユーザーの指定。OnionStorage の profiles) ----
    // 覚えることがなければ null
    @Nullable
    public CompoundTag saveProfile() {
        if (!this.hasCustomName() && this.veteranWorkTicks == 0 && this.veteranKills == 0
                && this.affection == 0 && this.personality == PERSONALITY_NONE) {
            return null;
        }
        CompoundTag tag = new CompoundTag();
        if (this.hasCustomName() && this.getCustomName() != null) {
            tag.putString("Name", Component.Serializer.toJson(this.getCustomName()));
        }
        tag.putInt("VetWork", this.veteranWorkTicks);
        tag.putInt("VetKills", this.veteranKills);
        tag.putInt("Affection", this.affection);
        tag.putByte("Personality", this.personality);
        tag.putBoolean(NAME_RULE_KEY, true);
        return tag;
    }

    public void loadProfile(CompoundTag tag) {
        if (tag.contains("Name")) {
            Component name = Component.Serializer.fromJson(tag.getString("Name"));
            if (name != null) {
                this.setCustomName(name);
            }
        }
        this.veteranWorkTicks = tag.getInt("VetWork");
        this.veteranKills = tag.getInt("VetKills");
        this.affection = tag.getInt("Affection");
        this.personality = tag.getByte("Personality");
        this.updateVeteranLevel();
        this.syncAffectionLevel();
        // 前の決まり(オニヨンから出すときにも名前をつけた)で覚えた自動の名前は外す(ベテランポイントはそのまま)
        if (!tag.getBoolean(NAME_RULE_KEY)) {
            this.dropOldAutoName();
        }
    }

    // 自動の名前の番号(自動でついた名前でなければ -1)
    public static int autoNameIndex(@Nullable Component name) {
        if (name != null && name.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                && tc.getKey().startsWith(AUTO_NAME_PREFIX)) {
            try {
                return Integer.parseInt(tc.getKey().substring(AUTO_NAME_PREFIX.length()));
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }

    private static final String AUTO_NAME_PREFIX = "name.pikmin_companions_mod.auto.";

    // 名前がなければ、自動で名前をつける。持ち主のほかのピクミン(地上とオニヨンの中)が使っていない名前から選ぶ(ユーザーの指定: かぶりを減らす)
    public void giveAutoNameIfNone() {
        if (this.hasCustomName() || !(this.level() instanceof ServerLevel level)) {
            return;
        }
        boolean[] used = new boolean[AUTO_NAME_COUNT];
        UUID owner = this.ownerUUID;
        if (owner != null) {
            for (ServerLevel l : level.getServer().getAllLevels()) {
                for (PikminEntity p : l.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(PikminEntity.class),
                        p -> p != this && owner.equals(p.getOwnerUUID()) && p.hasCustomName())) {
                    int i = autoNameIndex(p.getCustomName());
                    if (i >= 0 && i < AUTO_NAME_COUNT) {
                        used[i] = true;
                    }
                }
            }
            List<Integer> usedIndexes = new ArrayList<>(OnionStorage.get(level).usedAutoNames(owner));
            usedIndexes.addAll(OwnerAwayStash.usedAutoNames(level.getServer(), owner));   // 持ち主が抜けている間しまってある子も
            for (int i : usedIndexes) {
                if (i >= 0 && i < AUTO_NAME_COUNT) {
                    used[i] = true;
                }
            }
        }
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < AUTO_NAME_COUNT; i++) {
            if (!used[i]) {
                free.add(i);
            }
        }
        int pick = free.isEmpty() ? this.getRandom().nextInt(AUTO_NAME_COUNT) : free.get(this.getRandom().nextInt(free.size()));
        this.setCustomName(Component.translatable(AUTO_NAME_PREFIX + pick));
    }

    // 仕事の速さの倍率(木こりの力など)
    public double getVeteranWorkMultiplier() {
        return 1.0D + VETERAN_WORK_BONUS * this.getVeteranLevel();
    }

    public void addVeteranKill() {
        this.veteranKills++;
        this.updateVeteranLevel();
    }

    private void updateVeteranLevel() {
        int score = this.veteranWorkTicks / WORK_TICKS_PER_POINT + this.veteranKills * KILL_POINTS;
        byte level = 0;
        for (int i = 0; i < VETERAN_SCORES.length; i++) {
            if (score >= VETERAN_SCORES[i]) {
                level = (byte) (i + 1);
            }
        }
        if (level != this.getVeteranLevel()) {
            this.entityData.set(VETERAN, level);
        }
    }

    // 係として働いている間、時間を数える。ベテランの係は歩くのが少し速い
    private void tickVeteran() {
        if (this.tickCount % 20 != 0) {
            return;
        }
        // 前から住んでいる住人・係にも、名前・性格がなければつける
        if (this.isResident() && !this.hasCustomName()) {
            this.giveAutoNameIfNone();
        }
        if (this.isResident()) {
            this.assignPersonalityIfNone();
        }
        this.tickTogether();
        if (this.isWorker() && !this.isRestTime()) {
            this.veteranWorkTicks += 20;
            this.updateVeteranLevel();
        }
        this.setVeteranModifier(Attributes.MOVEMENT_SPEED, VETERAN_SPEED_ID,
                this.isWorker() ? VETERAN_SPEED_BONUS * this.getVeteranLevel() : 0.0D);
        this.setVeteranModifier(Attributes.ATTACK_DAMAGE, VETERAN_ATTACK_ID, VETERAN_ATTACK_BONUS * this.getVeteranLevel());
    }

    private void setVeteranModifier(Attribute attribute, UUID id, double want) {
        AttributeInstance inst = this.getAttribute(attribute);
        if (inst == null) {
            return;
        }
        AttributeModifier now = inst.getModifier(id);
        if ((now == null ? 0.0D : now.getAmount()) != want) {
            inst.removeModifier(id);
            if (want > 0.0D) {
                inst.addTransientModifier(new AttributeModifier(id, "Pikmin veteran", want, AttributeModifier.Operation.MULTIPLY_TOTAL));
            }
        }
    }

    // 名前の横に、ベテランの星(銅・銀・金)と、なつき度のハート(♥1〜3 の数だけ、ピンク。ユーザーの指定)
    @Override
    public Component getDisplayName() {
        Component base = super.getDisplayName();
        byte v = this.getVeteranLevel();
        byte hearts = this.entityData.get(AFFECTION_LEVEL);
        if (v <= 0 && hearts <= 0) {
            return base;
        }
        net.minecraft.network.chat.MutableComponent name = base.copy();
        if (v > 0) {
            name.append(Component.literal(" \u2605").withStyle(
                    net.minecraft.network.chat.Style.EMPTY.withColor(VETERAN_COLORS[Math.min(v, VETERAN_COLORS.length) - 1])));
        }
        if (hearts > 0) {
            name.append(Component.literal(" " + "\u2665".repeat(hearts)).withStyle(
                    net.minecraft.network.chat.Style.EMPTY.withColor(AFFECTION_HEART_COLOR)));
        }
        return name;
    }

    // なつき度の段階を画面側へ送る(なつき度が変わったとき・読みこんだとき)
    private void syncAffectionLevel() {
        this.entityData.set(AFFECTION_LEVEL, (byte) this.getAffectionLevel());
    }

    // ---- なつき度・性格(ユーザーの指定。いっしょに暮らす演出) ----
    // なつき度: なでる(素手で右クリック)・いっしょに過ごす・おみやげを渡すと上がる。段階 ♥1〜3 でふるまいが変わる(強さは変わらない)
    // 性格: 住人にしたときに決まる。遊び方・寝る時間・逃げ方が変わる(HomeLifeGoals)
    public static final byte PERSONALITY_NONE = 0;
    // (番号は保存するので変えない。4 は前の「食いしんぼう」の番号を、ユーザーの指定で「花好き」にした)
    public static final byte PERSONALITY_CALM = 1;      // のんびり: 日なたぼっこ・昼寝が多い、ゆっくり歩く、夕方すぐ寝る、うたげは座って見る
    public static final byte PERSONALITY_LIVELY = 2;    // 元気: 追いかけっこ・散歩が多い、速い、いつもはねる、夜ふかし
    public static final byte PERSONALITY_TIMID = 3;     // こわがり: 敵と戦わずに逃げる、雷で長くびっくりする
    public static final byte PERSONALITY_FLOWER = 4;    // 花好き: 花を見ることが多い(いつも座る)、おみやげは花
    public static final byte PERSONALITY_CLINGY = 5;    // 甘えんぼう: 持ち主のそばに来たがる、なつき度が上がりやすい
    public static final byte PERSONALITY_SLEEPY = 6;    // ねぼすけ: 昼寝が多い、夕方すぐ寝る、朝おそくまで寝ている
    public static final byte PERSONALITY_MISCHIEF = 7;  // いたずらっ子: 追いかけっこがとても多い、少し速い
    public static final byte PERSONALITY_LONELY = 8;    // さみしがり: ほかの子のそばへ行きたがる
    public static final byte PERSONALITY_CURIOUS = 9;   // 好奇心旺盛: 遠くまで散歩する、おみやげをよく見つける
    public static final byte PERSONALITY_BRAVE = 10;    // 勇敢: 広い範囲の敵に向かっていく、雷でびっくりしにくい
    public static final byte PERSONALITY_MYPACE = 11;   // マイペース: 持ち主に気づきにくい、集まりにも来ないことがある
    public static final byte PERSONALITY_CHATTY = 12;   // おしゃべり: ほかの子のところへ行って、向かい合っておしゃべり
    public static final byte PERSONALITY_SUNNY = 13;    // 日なた好き: 日なたぼっこがとても多い
    public static final byte PERSONALITY_WATER = 14;    // 水好き: 水辺へ行って水をながめる(どの色でも)
    public static final byte PERSONALITY_DANCER = 15;   // 踊り好き: 昼間もときどき踊る、うたげでよくはねる
    public static final byte PERSONALITY_SHY = 16;      // はずかしがり: 手を振らずに目をそらす、持ち主のそばには来ない
    public static final int PERSONALITY_COUNT = 16;
    // ★なつき度の点が、これ以上で ♥1・♥2・♥3
    private static final int[] AFFECTION_SCORES = {10, 40, 100};
    // ★なでたときの点・なでて点がもらえる間かく(tick)・おみやげを渡したときの点
    private static final int PET_POINTS = 2;
    private static final int PET_POINT_COOLDOWN = 600;
    private static final int GIFT_AFFECTION = 1;
    // ★いっしょに過ごした点: 持ち主が TOGETHER_RANGE 以内にいる時間が TOGETHER_TICKS たまるごとに1点
    private static final int TOGETHER_TICKS = 6000;
    private static final double TOGETHER_RANGE = 16.0D;
    // ★甘えんぼうは、なつき度の点が何倍か
    private static final int CLINGY_AFFECTION_MULT = 2;
    private byte personality = PERSONALITY_NONE;
    private int affection = 0;
    private int togetherTicks = 0;
    private long nextPetPointTime = 0L;
    // ★連れ歩きで敵を倒した(攻撃に加わった)回数が、これだけたまるごとに、なつき度が1点(ユーザーの指定: 少しずつ上がる)
    private static final int KILLS_PER_AFFECTION = 3;
    // ★倒したとき、持ち主がこの距離(ブロック)以内にいるときだけ数える(いっしょに戦った)
    private static final double KILL_AFFECTION_OWNER_RANGE = 32.0D;
    private int killAffectionCount = 0;

    public byte getPersonality() {
        return this.personality;
    }

    public boolean hasPersonality(byte p) {
        return this.personality == p;
    }

    public int getAffection() {
        return this.affection;
    }

    // パニック・しびれで死ぬまでにのびる時間(tick)
    private int affectionSurviveBonus() {
        return AFFECTION_SURVIVE_TICKS_PER_LEVEL * this.getAffectionLevel();
    }

    // なつき度の段階(0〜3)
    public int getAffectionLevel() {
        int lv = 0;
        for (int i = 0; i < AFFECTION_SCORES.length; i++) {
            if (this.affection >= AFFECTION_SCORES[i]) {
                lv = i + 1;
            }
        }
        return lv;
    }

    // 段階を ♥♥♡ の文字に
    public static String affectionHearts(int level) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < AFFECTION_SCORES.length; i++) {
            sb.append(i < level ? '\u2665' : '\u2661');
        }
        return sb.toString();
    }

    // 性格がなければ決める(住人にしたとき)
    public void assignPersonalityIfNone() {
        if (this.personality == PERSONALITY_NONE) {
            this.personality = (byte) (1 + this.getRandom().nextInt(PERSONALITY_COUNT));
        }
    }

    // メッセージに使う名前(名前があれば名前、なければ「赤ピクミン」など)
    public Component messageName() {
        return this.hasCustomName() && this.getCustomName() != null ? this.getCustomName() : PikminText.pikminName(this.getPikminColor());
    }

    // なつき度を上げる。段階が上がったら、持ち主に知らせて、ハートを出す
    public void addAffection(int points) {
        if (points <= 0) {
            return;
        }
        int before = this.getAffectionLevel();
        this.affection += points * (this.personality == PERSONALITY_CLINGY ? CLINGY_AFFECTION_MULT : 1);
        int after = this.getAffectionLevel();
        this.syncAffectionLevel();
        if (after > before) {
            Player owner = this.getOwner();
            if (owner != null) {
                owner.displayClientMessage(PikminText.msg("affection_up", this.messageName(), affectionHearts(after)), false);
            }
            this.spawnHearts(7);
        }
    }

    private void spawnHearts(int count) {
        if (this.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.HEART, this.getX(), this.getY() + this.getBbHeight() + 0.3D, this.getZ(),
                    count, 0.3D, 0.15D, 0.3D, 0.0D);
        }
    }

    // なでる(持ち主が素手で右クリック): ハートを出して、ぴょんと喜ぶ。PET_POINT_COOLDOWN ごとに、なつき度が上がる
    public void pet(Player player) {
        this.spawnHearts(3);
        if (this.onGround() && !this.isOnGroundPose()) {
            this.setDeltaMovement(this.getDeltaMovement().x, 0.35D, this.getDeltaMovement().z);
            this.hasImpulse = true;
        }
        this.getLookControl().setLookAt(player, 30.0F, 30.0F);
        net.minecraftforge.registries.RegistryObject<net.minecraft.sounds.SoundEvent> voice = PikminSounds.CALL.get(this.getPikminColor());
        if (voice != null) {
            this.playSound(voice.get(), 0.6F, 1.25F + this.getRandom().nextFloat() * 0.15F);
        }
        long now = this.level().getGameTime();
        if (now >= this.nextPetPointTime) {
            this.nextPetPointTime = now + PET_POINT_COOLDOWN;
            this.addAffection(PET_POINTS);
        }
        player.displayClientMessage(PikminText.msg("pikmin_petted", this.messageName(), affectionHearts(this.getAffectionLevel())), true);
    }

    // 連れ歩きのピクミンとして、敵を倒すのに加わった(HomeLog.onDeath から)。KILLS_PER_AFFECTION 回ごとに、なつき度が1点。
    // 拠点の住人・係はのぞく(連れ歩きの子だけ)。持ち主がそばにいるときだけ
    public void onSquadKill() {
        Player owner = this.getOwner();
        if (this.isHomeBound() || owner == null || owner.level() != this.level() || owner.isSpectator()
                || owner.distanceToSqr(this) > KILL_AFFECTION_OWNER_RANGE * KILL_AFFECTION_OWNER_RANGE) {
            return;
        }
        if (++this.killAffectionCount >= KILLS_PER_AFFECTION) {
            this.killAffectionCount = 0;
            this.addAffection(1);
        }
    }

    // 持ち主のそばで過ごした時間を数える(20tick ごと)
    private void tickTogether() {
        Player owner = this.getOwner();
        if (!this.isHomeBound() || owner == null || owner.level() != this.level() || owner.isSpectator()
                || owner.distanceToSqr(this) > TOGETHER_RANGE * TOGETHER_RANGE) {
            return;
        }
        this.togetherTicks += 20;
        if (this.togetherTicks >= TOGETHER_TICKS) {
            this.togetherTicks = 0;
            this.addAffection(1);
        }
    }

    // ---- ふれあい(ユーザーの指定。HomeLifeGoals.GreetGoal・GiftGoal・HomeLog) ----
    // 集まる: 持ち主がログインした・拠点に帰ってきたとき(HomeLog)。保存しない
    public static final byte GREET_NONE = 0;
    public static final byte GREET_GATHER = 1;
    private byte greetRequest = GREET_NONE;
    @Nullable
    private java.util.UUID greetPlayer = null;
    // おみやげを運んでいる(渡したら、持ち主に知らせて喜ぶ)
    private boolean giftPending = false;

    // 朝のあいさつ(♥3 の子。のびが終わったら、持ち主のところへ走ってきて手を振る。ユーザーの指定)。保存しない
    private boolean morningGreetPending = false;

    public void queueMorningGreet() {
        this.morningGreetPending = true;
    }

    public void startGreet(byte mode, Player player) {
        this.greetRequest = mode;
        this.greetPlayer = player.getUUID();
    }

    public byte getGreetRequest() {
        return this.greetRequest;
    }

    @Nullable
    public java.util.UUID getGreetPlayer() {
        return this.greetPlayer;
    }

    public void clearGreetRequest() {
        this.greetRequest = GREET_NONE;
        this.greetPlayer = null;
    }

    public void setGiftPending(boolean pending) {
        this.giftPending = pending;
    }

    // ---- 雷でびっくり(ユーザーの指定。HomeLifeGoals.StartleGoal・ThunderEvents) ----
    // びっくりしている(画面側で頭の上に「!」)。保存しない
    private static final EntityDataAccessor<Boolean> STARTLED =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BOOLEAN);
    // ★びっくりして逃げまどう時間(tick)・はねる強さ
    private static final int STARTLE_TICKS = 50;
    // ★こわがりは、びっくりする時間が何倍か
    private static final int TIMID_STARTLE_MULT = 2;
    private static final double STARTLE_HOP = 0.45D;
    private long startleUntil = 0L;
    @Nullable
    private Vec3 startleFrom = null;

    public boolean isStartled() {
        return this.entityData.get(STARTLED);
    }

    @Nullable
    public Vec3 getStartleFrom() {
        return this.startleFrom;
    }

    // 雷が近くに落ちた: 寝ていたら起きて、ぴょんとはねて、雷から逃げまどう
    public void startle(Vec3 from) {
        if (this.isPikminSleeping() || this.getRelaxPose() != RELAX_NONE) {
            this.wakeUp();
        }
        this.stretchTicks = 0;
        this.entityData.set(STRETCHING, false);
        this.startleFrom = from;
        // こわがりは、長くびっくりする
        int startleTicks = this.personality == PERSONALITY_TIMID ? STARTLE_TICKS * TIMID_STARTLE_MULT
                : this.personality == PERSONALITY_BRAVE ? STARTLE_TICKS / 2 : STARTLE_TICKS;   // 勇敢な子は、すぐおさまる
        this.startleUntil = this.level().getGameTime() + startleTicks;
        this.entityData.set(STARTLED, true);
        if (this.onGround() || this.isNoGravity()) {
            this.setDeltaMovement(this.getDeltaMovement().x, STARTLE_HOP, this.getDeltaMovement().z);
            this.hasImpulse = true;
        }
    }

    // ---- くつろぎ(ユーザーの指定: 住人の遊び。HomeLifeGoals.ResidentStrollGoal) ----
    // 姿勢: 日なたぼっこ(少しそって、目を閉じて両手を広げる)・昼寝(横向き)
    public static final byte RELAX_NONE = 0;
    public static final byte RELAX_SUNBATHE = 1;
    public static final byte RELAX_NAP = 2;
    public static final byte RELAX_SIT = 3;   // 花を見ながら座る(ユーザーの指定: 一部の子)
    public static final byte RELAX_WAVE = 4;  // 持ち主に手を振る(ふれあい。HomeLifeGoals.GreetGoal)
    public static final byte RELAX_PARTY = 5; // 夜のうたげで、両手を上げて踊る(HomeLifeGoals.NightGoal)
    private static final EntityDataAccessor<Byte> RELAX =
            SynchedEntityData.defineId(PikminEntity.class, EntityDataSerializers.BYTE);
    // 追いかけっこで追いかけられている(追いかける子の番号・いつまで。保存しない)
    private int chasedBy = -1;
    private long chasedUntil = 0L;

    public byte getRelaxPose() {
        return this.entityData.get(RELAX);
    }

    public void setRelaxPose(byte pose) {
        if (pose != this.getRelaxPose()) {
            this.entityData.set(RELAX, pose);
        }
    }

    // 寝転がっている(夜に寝ている・昼寝)。羽・ヒカリは浮かずに地面に寝転がる
    public boolean isLyingDown() {
        byte pose = this.getRelaxPose();
        return this.isPikminSleeping() || pose == RELAX_NAP;
    }

    // 地面におりている(寝転がる・座る)。羽・ヒカリは浮かず、羽ばたかない
    public boolean isOnGroundPose() {
        return this.isLyingDown() || this.getRelaxPose() == RELAX_SIT;
    }

    // 目を閉じている(寝ている・昼寝・日なたぼっこ)
    public boolean isEyesClosed() {
        return this.isLyingDown() || this.getRelaxPose() == RELAX_SUNBATHE;
    }

    public void setChasedBy(int chaserId, long until) {
        this.chasedBy = chaserId;
        this.chasedUntil = until;
    }

    // いま追いかけられている子の、追いかける子(いなければ null)
    @Nullable
    public PikminEntity getChaser() {
        if (this.chasedBy < 0 || this.level().getGameTime() > this.chasedUntil) {
            return null;
        }
        return this.level().getEntity(this.chasedBy) instanceof PikminEntity p && p.isAlive() ? p : null;
    }

    public boolean isStretching() {
        return this.entityData.get(STRETCHING);
    }

    // 起きて、のびをする
    public void startStretch() {
        this.stretchTicks = STRETCH_TICKS;
        this.entityData.set(STRETCHING, true);
    }

    // 攻撃された・敵が来た: 起きて、しばらく眠らない
    public void wakeUp() {
        this.setPikminSleeping(false);
        this.setRelaxPose(RELAX_NONE);
        this.wakeCooldown = WAKE_COOLDOWN_TICKS;
    }

    public boolean canSleepAgain() {
        return this.wakeCooldown <= 0;
    }

    // 拠点で暮らしていて、夕方・夜(仕事をやめて休む時間)か
    public boolean isRestTime() {
        return this.isHomeBound() && HomeLifeGoals.isRestTime(this.level());
    }

    // ItemCollector: 休む時間は、新しくアイテムを拾いに行かない
    @Override
    public boolean isResting() {
        return this.isRestTime() || this.isPikminSleeping();
    }

    private void tickSleepState() {
        if (this.wakeCooldown > 0) {
            this.wakeCooldown--;
        }
        if (this.isStartled() && this.level().getGameTime() > this.startleUntil) {
            this.entityData.set(STARTLED, false);   // びっくりがおさまった
            this.startleFrom = null;
        }
        if (this.stretchTicks > 0 && --this.stretchTicks <= 0) {
            this.entityData.set(STRETCHING, false);
            if (this.morningGreetPending) {   // のびが終わった: 朝のあいさつに行く
                this.morningGreetPending = false;
                Player owner = this.getOwner();
                if (owner != null && owner.isAlive() && owner.level() == this.level()) {
                    this.startGreet(GREET_GATHER, owner);
                }
            }
        }
        if (this.isLyingDown() || this.isStretching()) {   // 寝ている間・昼寝・のびをしている間は動かない
            this.getNavigation().stop();
            this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
        }
    }

    // WorkerAssign.Releases で住人の「全員解除」を数えるときの種類(係の WORK_* とは別の番号)
    public static final byte WORK_RESIDENT_KEY = 9;
    private int residentGeneration = 0;

    public boolean isResident() {
        return this.entityData.get(RESIDENT);
    }

    // 拠点に住んでいる(住人か係)。笛・持ち主の接近・オニヨンに戻るなどを受けつけない
    public boolean isHomeBound() {
        return this.isWorker() || this.isResident();
    }

    // 住人にする(解散状態にして、まわりのことをやめる)
    public void assignResident() {
        if (this.level() instanceof net.minecraft.server.level.ServerLevel level && this.ownerUUID != null) {
            this.residentGeneration = WorkerAssign.Releases.get(level).generation(this.ownerUUID, WORK_RESIDENT_KEY, 0L);
        }
        this.getItemCarrier().dropAll();
        this.setTarget(null);
        this.unlatch();
        this.following = false;
        this.waitForOwnerToLeave = true;
        this.entityData.set(RESIDENT, true);
        // 名前がなければ、自動で名前をつける(名札で変えられる。ユーザーの指定)
        this.giveAutoNameIfNone();
        this.assignPersonalityIfNone();
    }

    // 拠点から出る(住人も係もやめて、連れ歩きに戻る)
    public void leaveHome() {
        this.entityData.set(WORK_KIND, WORK_NONE);
        this.entityData.set(WORK_SITE, 0L);
        this.entityData.set(RESIDENT, false);
        this.returnToFollowing();
    }

    // 住人: 拠点が消えたら住人をやめて解散状態に。設定タブの「全員解除」のあとに読みこまれたら、連れ歩きに戻る
    // 水に弱い色の、拠点の住人・係は、水を通る道を選ばない(遊び・仕事で水に入って死ぬ子が多かった。連れ歩きはいままでどおり)
    private void syncHomeWaterMalus() {
        if (!this.isHurtByWater()) {
            return;
        }
        float want = this.isHomeBound() ? -1.0F : net.minecraft.world.level.pathfinder.BlockPathTypes.WATER.getMalus();
        if (this.getPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.WATER) != want) {
            this.setPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.WATER, want);
        }
    }

    public boolean isHurtByWaterPublic() {
        return this.isHurtByWater();
    }

    private void tickResident() {
        if (!this.isResident() || this.isWorker() || this.tickCount % WORK_SITE_CHECK_INTERVAL != 0
                || !(this.level() instanceof net.minecraft.server.level.ServerLevel level) || this.ownerUUID == null) {
            return;
        }
        if (HomeBase.get(level).getBase(this.ownerUUID) == null) {
            this.entityData.set(RESIDENT, false);
            return;
        }
        if (WorkerAssign.Releases.get(level).generation(this.ownerUUID, WORK_RESIDENT_KEY, 0L) > this.residentGeneration) {
            this.leaveHome();
        }
    }
    // 任命したときの「解除の回」(WorkerAssign.Releases)
    private int workGeneration = 0;

    public boolean isWorker() {
        return this.entityData.get(WORK_KIND) != WORK_NONE;
    }

    public byte getWorkKind() {
        return this.entityData.get(WORK_KIND);
    }

    public long getWorkSite() {
        return this.entityData.get(WORK_SITE);
    }

    // 係にする(解散状態にして、まわりのことをやめる)
    public void assignWork(byte kind, long site) {
        // 任命したときの「解除の回」(設定タブの全員解除で、読みこまれていない係もやめさせるため。WorkerAssign.Releases)
        if (this.level() instanceof net.minecraft.server.level.ServerLevel level && this.ownerUUID != null) {
            this.workGeneration = WorkerAssign.Releases.get(level).generation(this.ownerUUID, kind, site);
        }
        this.getItemCarrier().dropAll();
        this.setTarget(null);
        this.unlatch();
        this.following = false;
        this.waitForOwnerToLeave = true;
        if (!this.isResident()) {
            this.assignResident();   // 係は必ず住人(ユーザーの指定)
        }
        this.entityData.set(WORK_KIND, kind);
        this.entityData.set(WORK_SITE, site);
    }

    // 係をやめる(follow = true なら連れ歩きに戻る。false なら解散状態のまま)
    public void releaseWork(boolean follow) {
        this.entityData.set(WORK_KIND, WORK_NONE);
        this.entityData.set(WORK_SITE, 0L);
        if (follow && !this.isResident()) {   // 住人は、係をやめても住人のまま(ユーザーの指定)
            this.returnToFollowing();
        }
    }

    // ItemCollector: 係は持ち主がいなくても、自分の畑・牧場の中のものを拾って、そのチェストへ運ぶ
    @Override
    @Nullable
    public java.util.UUID getOwnerId() {
        return this.ownerUUID;
    }

    @Override
    public boolean worksWithoutOwner() {
        return this.isWorker();
    }

    @Override
    public boolean acceptsItem(net.minecraft.world.entity.item.ItemEntity item) {
        if (this.isResident() && !this.isWorker()) {
            // 係でない住人は、拠点で自由に暮らす(アイテム拾いはしない)。
            // ただし整地で出たものは、整地のチェストが拠点の中にあるか、持ち主が拠点の中にいるときだけ運ぶ(ユーザーの指定)
            net.minecraft.nbt.CompoundTag data = item.getPersistentData();
            return this.ownerUUID != null && data.hasUUID(LevelingArea.HELD_KEY)
                    && this.ownerUUID.equals(data.getUUID(LevelingArea.HELD_KEY)) && this.fetchesLevelingDrops();
        }
        if (!this.isWorker() || !(this.level() instanceof net.minecraft.server.level.ServerLevel level) || this.ownerUUID == null) {
            return true;
        }
        long site = this.getWorkSite();
        if (this.getWorkKind() == WORK_FARM) {
            return FarmArea.get(level).getFarms(this.ownerUUID).stream()
                    .anyMatch(f -> f.id() == site && f.contains(item.blockPosition())
                            && StorageData.usable(level, this.ownerUUID, StorageData.forFarm(level, this.ownerUUID, f)));
        }
        if (this.getWorkKind() == WORK_LUMBER) {
            LumberData.Forest forest = LumberData.get(level).getForest(this.ownerUUID, site);
            if (forest != null && this.getCollectorRole() == COLLECT_LUMBER && forest.box().contains(item.position())) {
                return true;   // 回収役は、倉庫がなくても拾う(持ち主へ運ぶ)
            }
            return forest != null && forest.box().contains(item.position())
                    && StorageData.usable(level, this.ownerUUID, StorageData.forForest(level, this.ownerUUID, forest));
        }
        return PastureArea.get(level).getPastures(this.ownerUUID).stream()
                .anyMatch(p -> p.id() == site && p.box().contains(item.position())
                        && StorageData.usable(level, this.ownerUUID, StorageData.forPasture(level, this.ownerUUID, p)));
    }

    // ItemCollector: 係でない住人が、整地で出たものを運ぶか(整地のチェストが拠点の中にある、か、持ち主が拠点の中にいる)
    @Override
    public boolean fetchesLevelingDrops() {
        if (!this.isResident() || this.isWorker() || this.ownerUUID == null
                || !(this.level() instanceof net.minecraft.server.level.ServerLevel level) || CaveTravel.isCave(level)) {
            return false;
        }
        HomeBase.Base base = HomeBase.get(level).getBase(this.ownerUUID);
        if (base == null) {
            return false;
        }
        net.minecraft.core.BlockPos chest = LevelingArea.get(level).deliveryChest(level, this.ownerUUID);
        if (chest != null) {
            // チェストへ届ける設定: チェストが拠点の中のときだけ(拠点の外のチェストへは、住人は運ばない)
            return base.isInside(chest.getX() + 0.5D, chest.getY(), chest.getZ() + 0.5D, 0.0D);
        }
        Player owner = this.getOwner();
        return owner != null && owner.level() == level && !owner.isSpectator()
                && base.isInside(owner.getX(), owner.getY(), owner.getZ(), 0.0D);
    }

    // 係の畑・牧場がもうなければ、係をやめて解散状態に戻る
    private void tickWorkSite() {
        if (!this.isWorker() || this.tickCount % WORK_SITE_CHECK_INTERVAL != 0
                || !(this.level() instanceof net.minecraft.server.level.ServerLevel level) || this.ownerUUID == null) {
            return;
        }
        long site = this.getWorkSite();
        boolean exists = switch (this.getWorkKind()) {
            case WORK_FARM -> FarmArea.get(level).getFarms(this.ownerUUID).stream().anyMatch(f -> f.id() == site);
            case WORK_PASTURE -> PastureArea.get(level).getPastures(this.ownerUUID).stream().anyMatch(p -> p.id() == site);
            default -> LumberData.get(level).getForest(this.ownerUUID, site) != null;
        };
        if (!exists) {
            this.releaseWork(false);
            return;
        }
        // 設定タブの「全員解除」のあとに読みこまれた係: やめて連れ歩きに戻る
        if (WorkerAssign.Releases.get(level).generation(this.ownerUUID, this.getWorkKind(), site) > this.workGeneration) {
            this.releaseWork(true);
        }
    }

    public ItemCarrier getItemCarrier() {
        if (this.itemCarrier == null) {
            this.itemCarrier = new ItemCarrier(this);
        }
        return this.itemCarrier;
    }

    // 運んでいるアイテム(画面側でも使える。運んでいなければ空)
    public ItemStack getCarriedDisplay() {
        return this.entityData.get(CARRIED_ITEM);
    }

    @Override
    public void setCarriedDisplay(ItemStack stack) {
        this.entityData.set(CARRIED_ITEM, stack);
    }

    // 持ち主にアイテムを渡したあと: 解散状態のまま(持ち主のそばにいても、連れ歩きには戻らない)、また拾いに行く
    @Override
    public void afterDeliver() {
        this.waitForOwnerToLeave = true;
        this.waitAfterDeliver = true;
        // おみやげを渡した: 持ち主に知らせて、ぴょんと喜ぶ
        if (this.giftPending) {
            this.giftPending = false;
            this.addAffection(GIFT_AFFECTION);   // おみやげを受け取ってもらえた
            Player owner = this.getOwner();
            if (owner != null) {
                owner.displayClientMessage(PikminText.msg("gift_received", PikminText.pikminName(this.getPikminColor())), true);
            }
            if (this.onGround()) {
                this.setDeltaMovement(this.getDeltaMovement().x, 0.4D, this.getDeltaMovement().z);
                this.hasImpulse = true;
            }
        }
        // 整地の回収役が運び終わった: 範囲へ戻る(遠くの持ち主へ運んで時間がかかっても戻れるように、ここで時刻を入れ直す)
        if (this.collectorReturn) {
            this.collectorReturn = false;
            this.setLevelingWorkTime(this.level().getGameTime());
        }
    }

    // 整地の回収役として拾ったものを運んでいる(運び終わったら範囲へ戻る)
    private boolean collectorReturn = false;

    // 拾い・運びを続けられる状態か(解散中で、パニック・倒れている・くっつく・飛んでいる・乗っている・突進ではない)。
    // 運んでいる間は、連れ歩き状態に変わっても、最後まで運ぶ(ユーザーの指定。ピクミンホイッスルで呼んだときは
    // callByWhistle が先に落とさせる)
    @Override
    public boolean canCollectItems() {
        return (this.isDismissed() || this.getItemCarrier().isCarrying()) && !this.isPanicking() && !this.isDancing() && !this.isDowned() && !this.isLatched()
                && !this.isThrown() && !this.isPassenger() && !this.isCharging();
    }

    // 1匹が運べる量。紫ピクミンだけ10倍(ユーザーの指定)
    @Override
    public int getCarryStacks() {
        return this.getPikminColor() == PikminColor.PURPLE ? ItemCarrier.PURPLE_STACKS : ItemCarrier.NORMAL_STACKS;
    }

    // ---- 回収役(ユーザーの指定: 整地・木こりで、落ちたアイテムを運ぶ役) ----
    // 整地: 作業中の範囲のそばで手伝っている(解散中・係でない)持ち主のピクミンのうち、番号の小さい順に LevelingArea の人数まで。
    //       掘らずに、整地の途中でも落ちたアイテムを届け先(持ち主かチェスト)へ運ぶ(ItemCarrier)。
    // 木こり: その範囲の木こりの係のうち、番号の小さい順に LumberData の人数まで。登らずに、落ちた原木を倉庫(なければ持ち主)へ運ぶ。
    // 人数が0なら回収役はいない(今までどおり)
    public static final byte COLLECT_NONE = 0;
    public static final byte COLLECT_LEVELING = 1;
    public static final byte COLLECT_LUMBER = 2;
    // ★回収役かどうかを決め直す間かく(tick)
    private static final int COLLECTOR_CHECK_INTERVAL = 20;
    // ★整地の範囲から、この距離(ブロック)以内で手伝っているピクミンを数える(LevelingDigGoal の WORK_MARGIN と同じ)
    private static final double COLLECTOR_AREA_MARGIN = 8.0D;
    private byte collectorRole = COLLECT_NONE;
    // 前に決めた時刻(初めは、すぐ決めるように過去。Long.MIN_VALUE にすると引き算があふれて、一度も決めなかった)
    private long collectorCheckTime = -1000000L;

    public byte getCollectorRole() {
        if (!(this.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return COLLECT_NONE;
        }
        long now = level.getGameTime();
        if (now - this.collectorCheckTime >= COLLECTOR_CHECK_INTERVAL || now < this.collectorCheckTime) {
            this.collectorCheckTime = now;
            this.collectorRole = this.computeCollectorRole(level);
        }
        return this.collectorRole;
    }

    private byte computeCollectorRole(net.minecraft.server.level.ServerLevel level) {
        java.util.UUID owner = this.ownerUUID;
        if (owner == null || !this.isAlive()) {
            return COLLECT_NONE;
        }
        if (this.isWorker()) {
            if (this.getWorkKind() != WORK_LUMBER) {
                return COLLECT_NONE;
            }
            long site = this.getWorkSite();
            int n = LumberData.get(level).getCollectors(site);
            if (n <= 0) {
                return COLLECT_NONE;
            }
            int rank = 0;
            for (PikminEntity p : level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(PikminEntity.class),
                    p -> p.isAlive() && owner.equals(p.ownerUUID) && p.getWorkKind() == WORK_LUMBER && p.getWorkSite() == site)) {
                if (p.getId() < this.getId()) {
                    rank++;
                }
            }
            return rank < n ? COLLECT_LUMBER : COLLECT_NONE;
        }
        if (!this.isDismissed() || this.isResident() || CaveTravel.isCave(level)) {
            return COLLECT_NONE;   // 住人はアイテムを拾わないので、回収役にしない(整地を手伝うときは掘るだけ)
        }
        LevelingArea data = LevelingArea.get(level);
        LevelingArea.Area area = data.getArea(owner);
        int n = data.getCollectors(owner);
        double m = COLLECTOR_AREA_MARGIN;
        // 数えるのは、範囲のそばにいるピクミンと、整地で出たものを運んでいる途中のピクミン
        // (回収役が遠くの持ち主へ運んでいる間に、ほかのピクミンが回収役にならないように)
        if (n <= 0 || area == null || area.mode() == LevelingArea.Mode.FILL
                || (!area.isNear(this.getX(), this.getY(), this.getZ(), m) && !this.getItemCarrier().isLevelingLoad())) {
            return COLLECT_NONE;
        }
        int rank = 0;
        for (PikminEntity p : level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(PikminEntity.class),
                p -> p.isAlive() && owner.equals(p.ownerUUID) && p.isDismissed() && !p.isHomeBound()
                        && (area.isNear(p.getX(), p.getY(), p.getZ(), m) || p.getItemCarrier().isLevelingLoad()))) {
            if (p.getId() < this.getId()) {
                rank++;
            }
        }
        return rank < n ? COLLECT_LEVELING : COLLECT_NONE;
    }

    // ItemCollector: 回収役は、持ち主の距離・持ち物の空きを見ずに、受け持ちのアイテムを拾う
    // (整地 = 持ち主の整地で出たアイテム、木こり = 自分の範囲の中に落ちているもの)
    @Override
    public boolean collectsFromArea(net.minecraft.world.entity.item.ItemEntity item) {
        byte role = this.getCollectorRole();
        if (role == COLLECT_NONE || this.ownerUUID == null
                || !(this.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return false;
        }
        if (role == COLLECT_LEVELING) {
            net.minecraft.nbt.CompoundTag data = item.getPersistentData();
            return data.hasUUID(LevelingArea.HELD_KEY) && this.ownerUUID.equals(data.getUUID(LevelingArea.HELD_KEY));
        }
        LumberData.Forest forest = LumberData.get(level).getForest(this.ownerUUID, this.getWorkSite());
        return forest != null && forest.box().contains(item.position());
    }

    // 整地で出たものを拾ったとき: 整地の回収役なら、運び終わったら範囲へ戻る(LevelingDigGoal の「次の範囲へ歩く」と同じしくみ)
    @Override
    public void afterLevelingPickUp() {
        if (this.getCollectorRole() == COLLECT_LEVELING) {
            this.setLevelingWorkTime(this.level().getGameTime());
            this.collectorReturn = true;
        }
    }

    // 圧死のダメージを受けない残り時間(tick)。仕切弁ボックスで移った直後など、まわりが混み合うときに使う
    private int crowdProtectTicks = 0;

    // 持ち主がサーバーにいない時間(tick)。OwnerLeaveReturn.OFFLINE_RETURN_TICKS たつと、オニヨンに戻る
    private int ownerOfflineTicks = 0;

    // 持ち主がワールドから出ていたら、しばらく待ってしまう(OwnerAwayStash。そのとき読みこまれていなかったピクミン用)
    private void tickOwnerOffline() {
        if (this.tickCount % OwnerLeaveReturn.CHECK_INTERVAL != 0 || !this.isAlive()) {   // 住人・係もふくめ全部(ユーザーの指定)
            return;
        }
        if (OwnerLeaveReturn.isOwnerOnline(this)) {
            this.ownerOfflineTicks = 0;
            return;
        }
        this.ownerOfflineTicks += OwnerLeaveReturn.CHECK_INTERVAL;
        if (this.ownerOfflineTicks >= OwnerLeaveReturn.OFFLINE_RETURN_TICKS) {
            OwnerAwayStash.stash(this, this.ownerUUID);   // しまっておき、持ち主が入ったら元の場所に戻す(前はオニヨンに戻していた)
        }
    }

    // しばらく、圧死のダメージを受けないようにする
    public void protectFromCrowding(int ticks) {
        this.crowdProtectTicks = Math.max(this.crowdProtectTicks, ticks);
    }

    protected PikminEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.setMaxUpStep(1.0F);   // 1ブロックの段差を登れるようにする
        this.jumpControl = new PikminFences.NoGateJumpControl(this);   // 閉じたフェンスゲートをくぐるときに跳ねない
        this.refreshDimensions();   // 大きさの倍率(SIZE_SCALE)をすぐ当たり判定に入れる
    }

    // ★ピクミンの大きさの倍率(ユーザーの指定: 試しに半分)。当たり判定(getDimensions)と見た目(PikminRenderer・GlowPikminRenderer の withScale)の両方に効く
    public static final float SIZE_SCALE = 0.5F;

    @Override
    public net.minecraft.world.entity.EntityDimensions getDimensions(net.minecraft.world.entity.Pose pose) {
        return super.getDimensions(pose).scale(SIZE_SCALE);
    }

    // 地面を歩く色は、フェンスをくぐる道も作る(ユーザーの指定。PikminFences。羽・ヒカリは飛ぶので別)
    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        return new PikminFences.Navigation(this, level);
    }

    // メッセージに使う名前(例: 「赤ピクミン」)。色ごとのクラスで決める
    protected abstract String getPikminName();

    // ★追加: アニメーション名の前の部分。標準は赤のもの(animation.red_pikmin.○○)。専用の色は上書きする
    protected String getAnimationPrefix() {
        return "red_pikmin";
    }

    // ★追加: 解散中の攻撃を、色ごとのクラスで独自に行うか(岩ピクミンだけ true)
    protected boolean usesCustomAttack() {
        return false;
    }

    // ★追加: 色ごとの特別なアニメを再生中か(true の間は、歩き・待機のアニメを止める)
    protected boolean isSpecialAnimActive() {
        return false;
    }

    // ★追加: 羽ばたきを、ずっと再生する色か(羽ピクミンだけ true)
    protected boolean hasWings() {
        return false;
    }

    // 泳ぐアニメ(animation.<色>.swim)を流す状態か(青ピクミンだけが上書きする。ふつうは流さない)
    protected boolean isSwimAnimActive() {
        return false;
    }

    // ---- 育ち具合 ----

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(GROWTH_STAGE, STAGE_LEAF);
        this.entityData.define(DOWNED, false);
        this.entityData.define(BURIED, false);
        this.entityData.define(LATCH_TARGET, -1);
        this.entityData.define(LATCH_X, 0.0F);
        this.entityData.define(LATCH_Y, 0.0F);
        this.entityData.define(LATCH_Z, 0.0F);
        this.entityData.define(LATCH_PART, -1);
        this.entityData.define(PANICKING, false);
        this.entityData.define(DANCING, false);
        this.entityData.define(CARRIED_ITEM, ItemStack.EMPTY);
        this.entityData.define(WORK_KIND, WORK_NONE);
        this.entityData.define(WORK_SITE, 0L);
        this.entityData.define(RESIDENT, false);
        this.entityData.define(SLEEPING, false);
        this.entityData.define(STRETCHING, false);
        this.entityData.define(STARTLED, false);
        this.entityData.define(VETERAN, (byte) 0);
        this.entityData.define(AFFECTION_LEVEL, (byte) 0);
        this.entityData.define(RELAX, RELAX_NONE);
    }

    // ---- パニック ----

    public boolean isPanicking() {
        return this.entityData.get(PANICKING);
    }

    // ダメージを受けるタイプの状態異常(毒・ウィザー・燃えている)になっているか。
    // 効かない色(白=毒、赤=火、ヒカリ=全部)は、もともとかからないので、false になる
    public boolean hasPanicAffliction() {
        return this.hasEffect(MobEffects.POISON) || this.hasEffect(MobEffects.WITHER) || this.isOnFire();
    }

    // ピクミンホイッスル・ヒマジン笛で呼ばれたとき: 毒・ウィザー・火を治して、パニックをやめる
    // (PikminWhistleItem・IdlersAlerts から呼ぶ)
    public void cureByWhistle() {
        if (this.level().isClientSide) {
            return;
        }
        this.removeEffect(MobEffects.POISON);
        this.removeEffect(MobEffects.WITHER);
        this.clearFire();
        this.entityData.set(PANICKING, false);
        this.panicTicks = -1;
    }

    // 毎tick(サーバー側): 状態異常になったらパニックを始める。治ったら、やめる
    private void tickPanic() {
        boolean afflicted = this.hasPanicAffliction() && PikminSounds.PANIC.containsKey(this.getPikminColor());
        if (!this.isPanicking()) {
            // 投げられて飛んでいる間・倒れている間は、着地する・起き上がるまで待つ
            if (afflicted && !this.thrown && !this.isDowned() && !this.isBuried()) {
                this.entityData.set(PANICKING, true);
                this.panicTicks = PANIC_DEATH_TICKS + this.affectionSurviveBonus();   // このあいだに笛で呼ばないと死ぬ(なついているほど長い)
                // どの状態異常でパニックになったか(死ぬまで、その状態異常を続けて見せる)
                this.panicCause = this.isOnFire() ? PanicCause.FIRE
                        : this.hasEffect(MobEffects.WITHER) ? PanicCause.WITHER : PanicCause.POISON;
                this.dismountFromOatchi();   // オッチンのお尻に乗っていたら、まわりに降りる(乗っていても状態異常は受ける。ユーザーの指定)
                this.unlatch();
                this.chargeTicks = 0;
                this.returnAfterCharge = false;
                this.setFollowing(false);
                this.setTarget(null);
                this.getNavigation().stop();
            }
            return;
        }
        // 自然には治らない(ユーザーの指定: ピクミンホイッスルで呼ばないと助からない)。
        // かかった状態異常を、死ぬまで続いているように見せる(燃える・毒・ウィザー。ダメージは受けない = isInvulnerableTo)
        this.keepPanicAffliction();
        // 時間切れ: 死ぬ
        if (this.panicTicks >= 0 && --this.panicTicks < 0) {
            this.kill();
            return;
        }
        // パニック中は、治さずに連れ歩きにされても(念のため)、解散に戻す。戦わない
        if (this.following) {
            this.setFollowing(false);
        }
        this.setTarget(null);
    }

    // ---- 興奮状態(ダマグモインフェルノの興奮スプレー。ユーザーの指定) ----
    // スプレーを浴びると、ダマグモインフェルノの頭の下を、スキップするようにはねながら円をえがいて回る(笛も聞かない・戦わない)。
    // ダマグモインフェルノの段階が青に戻る・倒される、ピクミンが吹き飛ばされる(倒れる・投げられる・パニック)と終わる。
    // 赤の段階は円が広がって、足が踏みつける位置を回る(つぶされることがある)。円の大きさ・速さは GroovyLongLegsEntity が決める

    private static final int DANCE_HOP_INTERVAL = 8;            // ★スキップではねる間かく(tick)
    private static final double DANCE_HOP_SPEED = 0.34D;        // ★はねる高さ(上へとぶ速さ)
    private static final double DANCE_MOVE_RATE = 0.3D;         // ★円の上の目標へ近づく速さ(距離にかける割合)
    private static final double DANCE_MAX_SPEED = 0.36D;        // ★いちばん速い横の速さ(ブロック/tick)

    private int danceHostId = -1;   // 踊らせているダマグモインフェルノ(サーバー側。保存しない = 入り直すと終わる)

    // ★興奮状態の、葉っぱのまわりのピンクのもくもく(画面側。ユーザーの指定)
    private static final org.joml.Vector3f DANCE_MIST_COLOR = new org.joml.Vector3f(1.0F, 0.45F, 0.75F);   // スプレーと同じピンク
    private static final float DANCE_MIST_SIZE = 1.3F;          // 粒の大きさ
    private static final int DANCE_MIST_INTERVAL = 2;           // 出す間かく(tick)
    private static final int DANCE_MIST_COUNT = 2;              // 1回に出す数
    private static final double DANCE_MIST_HEIGHT = 1.0D;       // 葉っぱの高さ(足もとから。モデルの葉は 11〜18px)
    private static final double DANCE_MIST_SPREAD = 0.22D;      // 葉っぱのまわりに広げる半径

    // 興奮状態か(両側)
    public boolean isDancing() {
        return this.entityData.get(DANCING);
    }

    // 画面側: 葉っぱのまわりに、ピンクのもくもく
    private void spawnDanceMist() {
        if (this.tickCount % DANCE_MIST_INTERVAL != 0) {
            return;
        }
        net.minecraft.core.particles.DustParticleOptions dust =
                new net.minecraft.core.particles.DustParticleOptions(DANCE_MIST_COLOR, DANCE_MIST_SIZE);
        for (int i = 0; i < DANCE_MIST_COUNT; i++) {
            this.level().addParticle(dust,
                    this.getX() + (this.random.nextDouble() - 0.5D) * 2.0D * DANCE_MIST_SPREAD,
                    this.getY() + DANCE_MIST_HEIGHT + (this.random.nextDouble() - 0.5D) * DANCE_MIST_SPREAD,
                    this.getZ() + (this.random.nextDouble() - 0.5D) * 2.0D * DANCE_MIST_SPREAD,
                    0.0D, 0.02D, 0.0D);
        }
    }

    // オッチンに乗っていたら、オッチンのまわりに降りる(乗っていても状態異常・興奮スプレーは受ける。ユーザーの指定)
    private void dismountFromOatchi() {
        if (this.getVehicle() instanceof OatchiEntity oatchi) {
            oatchi.dropOffPikmin(this);
        } else if (this.isPassenger()) {
            this.stopRiding();
        }
    }

    // 興奮スプレーを浴びた(GroovyLongLegsEntity から呼ぶ)。投げられ中・倒れている・くっついている・パニック中は、かからない。
    // オッチンに乗っている子もかかる(降りて興奮する。ユーザーの指定)。ほかのもの(ウジンコに挟まれているなど)に乗っている子は、かからない
    public void startDance(GroovyLongLegsEntity host) {
        if (this.level().isClientSide || this.isDancing() || this.thrown || this.isLatched() || this.isBuried()
                || (this.isPassenger() && !(this.getVehicle() instanceof OatchiEntity)) || this.isPanicking()) {
            return;
        }
        this.dismountFromOatchi();
        if (this.isDowned()) {
            this.standUp();   // 倒れている子も、スプレーを浴びたら起き上がって興奮する(ユーザーの指定)
        }
        this.danceHostId = host.getId();
        this.entityData.set(DANCING, true);
        this.chargeTicks = 0;
        this.returnAfterCharge = false;
        this.getItemCarrier().dropAll();
        this.setFollowing(false);
        this.setTarget(null);
        this.getNavigation().stop();
    }

    private void stopDance() {
        this.danceHostId = -1;
        this.entityData.set(DANCING, false);
    }

    // 毎tick(サーバー側): 踊りを続けるか見る
    private void tickDance() {
        if (!this.isDancing()) {
            return;
        }
        GroovyLongLegsEntity host = this.danceHost();
        if (host == null || host.getDanceRadius() <= 0.0D || this.thrown || this.isDowned() || this.isLatched()
                || this.isPassenger() || this.isPanicking()) {
            this.stopDance();
            return;
        }
        if (this.following) {
            this.setFollowing(false);   // 笛で呼ばれても、踊り続ける
        }
        this.setTarget(null);
    }

    @javax.annotation.Nullable
    private GroovyLongLegsEntity danceHost() {
        Entity e = this.level().getEntity(this.danceHostId);
        return e instanceof GroovyLongLegsEntity g && g.isAlive() ? g : null;
    }

    // 踊る Goal: ダマグモインフェルノのまわりの円の上を、スキップではねながら回る
    private static class DanceGoal extends Goal {
        private final PikminEntity pikmin;

        DanceGoal(PikminEntity pikmin) {
            this.pikmin = pikmin;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK, Goal.Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return this.pikmin.isDancing() && !this.pikmin.isPanicking();
        }

        @Override
        public void start() {
            this.pikmin.getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            GroovyLongLegsEntity host = this.pikmin.danceHost();
            if (host == null) {
                return;
            }
            this.pikmin.getNavigation().stop();
            int id = this.pikmin.getId();
            double angle = Math.toRadians(host.tickCount * host.getDanceSpeed() + (id * 47) % 360);
            double r = host.getDanceRadius();
            double tx = host.getX() + Math.cos(angle) * r;
            double tz = host.getZ() + Math.sin(angle) * r;
            double dx = tx - this.pikmin.getX();
            double dz = tz - this.pikmin.getZ();
            double vx = dx * DANCE_MOVE_RATE;
            double vz = dz * DANCE_MOVE_RATE;
            double len = Math.sqrt(vx * vx + vz * vz);
            if (len > DANCE_MAX_SPEED) {
                vx *= DANCE_MAX_SPEED / len;
                vz *= DANCE_MAX_SPEED / len;
            }
            Vec3 v = this.pikmin.getDeltaMovement();
            double vy = v.y;
            if (this.pikmin.onGround() && (this.pikmin.tickCount + id) % DANCE_HOP_INTERVAL == 0) {
                vy = DANCE_HOP_SPEED;   // スキップするように、ピョンとはねる
            }
            this.pikmin.setDeltaMovement(vx, vy, vz);
            // 進む向き(円の接線)を向く
            float yaw = (float) Math.toDegrees(angle);   // 円の接線 (-sin, cos) の向き = マイクラの向き angle
            this.pikmin.setYRot(yaw);
            this.pikmin.yBodyRot = yaw;
            this.pikmin.yHeadRot = yaw;
        }
    }

    // パニックの原因になった状態異常
    private enum PanicCause { FIRE, POISON, WITHER }

    private PanicCause panicCause = PanicCause.POISON;

    // パニックの間、その状態異常が切れないようにする(見た目だけ。ダメージは isInvulnerableTo で受けない)
    private void keepPanicAffliction() {
        int left = Math.max(this.panicTicks, 0) + 1;
        switch (this.panicCause) {
            case FIRE -> {
                if (this.getRemainingFireTicks() < left) {
                    this.setRemainingFireTicks(left);
                }
            }
            case POISON, WITHER -> {
                net.minecraft.world.effect.MobEffect effect =
                        this.panicCause == PanicCause.POISON ? MobEffects.POISON : MobEffects.WITHER;
                MobEffectInstance now = this.getEffect(effect);
                if (now == null || now.getDuration() < left) {
                    this.addEffect(new MobEffectInstance(effect, left));
                }
            }
        }
    }

    // つぼみ・花になれる色か(つぼみ・花の絵がある色だけ true にする)
    public boolean supportsGrowth() {
        return false;
    }

    // いまの育ち具合(0 = 葉、1 = つぼみ、2 = 花)
    public int getGrowthStage() {
        return this.entityData.get(GROWTH_STAGE);
    }

    // 育ち具合を変えて、攻撃力と速さの倍率を合わせる
    public void setGrowthStage(int stage) {
        int newStage = Math.max(STAGE_LEAF, Math.min(STAGE_FLOWER, stage));
        int oldStage = this.getGrowthStage();
        this.entityData.set(GROWTH_STAGE, newStage);

        double attack = (newStage == STAGE_FLOWER) ? FLOWER_ATTACK : (newStage == STAGE_BUD) ? BUD_ATTACK : 1.0D;
        double speed = (newStage == STAGE_FLOWER) ? FLOWER_SPEED : (newStage == STAGE_BUD) ? BUD_SPEED : 1.0D;
        this.applyGrowthMultiplier(Attributes.ATTACK_DAMAGE, GROWTH_ATTACK_ID, attack);
        this.applyGrowthMultiplier(Attributes.MOVEMENT_SPEED, GROWTH_SPEED_ID, speed);
        this.applyGrowthMultiplier(Attributes.FLYING_SPEED, GROWTH_FLYING_ID, speed);

        if (oldStage != newStage) {
            this.onGrowthStageChanged(oldStage, newStage);
        }
    }

    private void applyGrowthMultiplier(Attribute attribute, UUID id, double multiplier) {
        AttributeInstance instance = this.getAttribute(attribute);
        if (instance == null) {
            return;   // その項目を持たない色(飛ばない色の、飛ぶ速さ等)
        }
        instance.removeModifier(id);
        if (multiplier != 1.0D) {
            instance.addTransientModifier(new AttributeModifier(id, "Pikmin growth",
                    multiplier - 1.0D, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    // 育ち具合が変わったときに呼ばれる。色ごとに上書きできる(普通は何もしない)
    protected void onGrowthStageChanged(int oldStage, int newStage) {
    }

    // ★追加: このピクミンの色(オニヨンの数え方に使う)。色ごとのクラスで決める
    public abstract PikminColor getPikminColor();

    // ★追加: ペレットを使うとき、オニヨンを探す範囲(ブロック)
    private static final int ONION_SEARCH_RANGE = 10;

    // 全色共通の基本ステータス。色ごとに add し直して変えられる
    public static AttributeSupplier.Builder createBaseAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 10.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.25D)
                .add(Attributes.ATTACK_DAMAGE, 1.0D);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new PanicRunGoal(this));
        this.goalSelector.addGoal(0, new DanceGoal(this));
        this.goalSelector.addGoal(0, new HomeLifeGoals.StartleGoal(this));
        this.goalSelector.addGoal(0, new HomeLifeGoals.WaterEscapeGoal(this));   // 拠点のピクミンが水に落ちたら陸へ上がる   // 雷でびっくりして逃げまどう(拠点の住人・係)   // ダマグモインフェルノの興奮スプレーで、興奮して踊る
        this.goalSelector.addGoal(1, new PikminFloatGoal(this));
        this.goalSelector.addGoal(1, new HomeLifeGoals.WorkerFleeGoal(this));
        this.goalSelector.addGoal(1, new HomeLifeGoals.NightGoal(this));   // 生活リズム: 夕方に集まる・夜に寝る・持ち主といっしょに寝る   // 係: 敵が近づいたら逃げまどう(ユーザーの指定)
        this.goalSelector.addGoal(2, new DismissedAttackGoal(this, 1.2D));
        this.goalSelector.addGoal(2, new ItemCarrier.CollectGoal(this));   // アイテム拾い(戦う相手がいないときだけ)
        this.goalSelector.addGoal(2, new LevelingDigGoal(this));   // 整地: 整地の杭の範囲のブロックを壊して運ぶ(戦う相手・拾うアイテムがないときだけ)
        this.goalSelector.addGoal(2, new LevelingFillGoal(this));  // 整地の埋め立て: 届け先のチェストのブロックで穴を埋める
        this.goalSelector.addGoal(2, new FarmGoal(this));          // 畑: 実った作物を収穫して植え直し、畑のチェストへ運ぶ
        this.goalSelector.addGoal(2, new PastureGoal(this));       // 牧場: チェストのエサを動物にあげて増やす
        this.goalSelector.addGoal(2, new LumberGoal(this));        // 木こり: 範囲の木をよじ登って上から切る
        this.goalSelector.addGoal(3, new PikminFollowOwnerGoal(this, 1.2D, 4.0F, 2.0F));
        this.goalSelector.addGoal(2, new HomeLifeGoals.GreetGoal(this));   // 住人: 持ち主に手を振る・はねて喜ぶ・集まる(ふれあい)
        this.goalSelector.addGoal(2, new HomeLifeGoals.GiftGoal(this));    // 住人: ときどき、おみやげを持ってくる
        this.goalSelector.addGoal(3, new HomeLifeGoals.ResidentStrollGoal(this));   // 住人: 拠点の中を自由に歩く
        this.goalSelector.addGoal(4, new WildStrollGoal(this, 0.8D));
        this.goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 6.0F));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));

        // ターゲットを選ぶ側
        this.targetSelector.addGoal(1, new DismissedTargetGoal(this));
    }

    // ---- 電気でしびれる(電気の壁) ----

    public boolean isShocked() {
        return this.shockTicks >= 0;
    }

    // 電気の壁に触れた: しびれて倒れる。SHOCK_DEATH_TICKS のうちにピクミンホイッスルで呼ばないと死ぬ(黄ピクミンは平気)
    public void electrocute() {
        if (this.level().isClientSide || this.getPikminColor() == PikminColor.YELLOW || this.isShocked() || !this.isAlive()) {
            return;
        }
        this.knockDown(-1, null);
        this.shockTicks = SHOCK_DEATH_TICKS + this.affectionSurviveBonus();   // なついているほど長い
    }

    // 毎tick(サーバー側): しびれている間は火花。時間がたつと死ぬ。起き上がっていたら(笛で呼ばれた)治っている
    private void tickShock() {
        if (!this.isShocked()) {
            return;
        }
        if (!this.isDowned()) {
            this.shockTicks = -1;   // 起き上がった = 治った
            return;
        }
        if (this.tickCount % SHOCK_SPARK_INTERVAL == 0 && this.level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.ELECTRIC_SPARK, this.getX(), this.getY() + this.getBbHeight() * 0.5D,
                    this.getZ(), 3, 0.2D, 0.2D, 0.2D, 0.05D);
        }
        if (--this.shockTicks < 0) {
            this.hurt(this.damageSources().lightningBolt(), Float.MAX_VALUE);
            if (this.isAlive()) {
                this.kill();
            }
        }
    }

    // ---- 倒れる(振り払いなど) ----

    public boolean isDowned() {
        return this.entityData.get(DOWNED);
    }

    // 倒される: 連れ歩きが解除されて、連れ歩きに戻るまで、動かない
    public void knockDown() {
        this.knockDown(-1, null);
    }

    // 倒される。autoStandUpTicks が 0 以上なら、その時間(tick)のあとに、自動で起き上がって、
    // attacker(倒してきた敵)と戦い始める。-1 なら、自動では起き上がらない
    public void knockDown(int autoStandUpTicks, @Nullable LivingEntity attacker) {
        if (this.isDowned() || this.isBuried()) {
            return;
        }
        this.thrown = false;
        this.chargeTicks = 0;
        this.returnAfterCharge = false;
        this.unlatch();   // 振り払われたら、敵からはなれる
        this.setFollowing(false);
        this.getNavigation().stop();
        this.setTarget(null);
        this.entityData.set(DOWNED, true);
        // ♥3 の子は早く起き上がる
        this.autoStandTicks = autoStandUpTicks > 0 && this.getAffectionLevel() >= AFFECTION_SCORES.length
                ? Math.max(1, Math.round(autoStandUpTicks * AFFECTION_STAND_UP_RATIO)) : autoStandUpTicks;
        this.standUpTarget = attacker;
        this.onKnockedDown();
    }

    // 倒れて、時間がたったとき: 声を出して、跳んで起き上がり、倒してきた敵と、また戦う
    private void autoStandUp() {
        LivingEntity target = this.standUpTarget;
        this.standUpTarget = null;
        this.standUp();
        this.playCallSound();
        if (target != null && target.isAlive() && this.isDismissed()) {
            this.setTarget(target);
        }
    }

    // 倒されたときに呼ばれる。色ごとに上書きできる(普通は何もしない)
    protected void onKnockedDown() {
    }

    // 連れ歩きに戻ったとき: 起き上がる(ちょっと跳ぶ)
    private void standUp() {
        this.entityData.set(DOWNED, false);
        this.shockTicks = -1;   // しびれも治る
        this.autoStandTicks = -1;
        this.standUpTarget = null;
        PikminColor color = this.getPikminColor();
        boolean flyer = color == PikminColor.WING || color == PikminColor.GLOW;
        if (!flyer && this.onGround() && !this.isPassenger() && !this.isInWater()) {
            this.setDeltaMovement(this.getDeltaMovement().x, HOP_POWER, this.getDeltaMovement().z);
            this.hasImpulse = true;
            this.hopDelay = HOP_DELAY;
        }
    }

    // 倒れている間は、動かない(AIも止まる)
    @Override
    protected boolean isImmobile() {
        return this.isDowned() || this.isLatched() || this.isBuried() || super.isImmobile();
    }

    // ---- 地面に埋まる(岩ピクミンが踏みつぶし系の攻撃を受けたとき。ユーザーの指定) ----
    // 埋まっている間は、芽の見た目(PikminRenderer)・動かない・攻撃を受けない・笛や持ち主が近づいても戻らない。
    // 持ち主が右クリックで引っこ抜くと連れ歩きに、BURY_AUTO_POP_TICKS たつと自動で飛び出て、埋めた敵とまた戦う。
    // 育ち具合は変わらない(花へ育てない。ユーザーの指定)

    public boolean isBuried() {
        return this.entityData.get(BURIED);
    }

    public void bury(@Nullable LivingEntity attacker) {
        if (this.level().isClientSide || this.isBuried() || !this.isAlive()) {
            return;
        }
        if (this.isPassenger()) {
            this.stopRiding();
        }
        this.thrown = false;
        this.chargeTicks = 0;
        this.returnAfterCharge = false;
        this.unlatch();
        this.getItemCarrier().dropAll();
        this.setFollowing(false);
        this.getNavigation().stop();
        this.setTarget(null);
        this.entityData.set(DOWNED, false);
        this.autoStandTicks = -1;
        this.standUpTarget = null;
        this.entityData.set(BURIED, true);
        this.buriedTicks = 0;
        this.buryAttacker = attacker;
        this.setDeltaMovement(0.0D, Math.min(0.0D, this.getDeltaMovement().y), 0.0D);
        if (this.level() instanceof ServerLevel level) {
            BlockState ground = level.getBlockState(this.blockPosition().below());
            if (!ground.isAir()) {
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, ground),
                        this.getX(), this.getY() + 0.1D, this.getZ(), 12, 0.2D, 0.05D, 0.2D, 0.1D);
            }
        }
    }

    // 引っこ抜く(持ち主の右クリック: player = 持ち主 → 連れ歩きに。自動: player = null → 埋めた敵とまた戦う)
    public void popOutOfGround(@Nullable Player player) {
        this.popOutOfGround(player, true);
    }

    // playSound が false なら、引っこ抜く音を鳴らさない(ヒッコヌキ笛でまとめて抜くとき、音は笛の側でまとめて鳴らす)
    public void popOutOfGround(@Nullable Player player, boolean playSound) {
        if (this.level().isClientSide || !this.isBuried()) {
            return;
        }
        LivingEntity attacker = this.buryAttacker;
        this.entityData.set(BURIED, false);
        this.buriedTicks = -1;
        this.buryAttacker = null;
        this.setDeltaMovement(0.0D, BURY_POP_HOP, 0.0D);
        this.hasImpulse = true;
        this.hopDelay = HOP_DELAY;
        if (this.level() instanceof ServerLevel level) {
            BlockState ground = level.getBlockState(this.blockPosition().below());
            if (!ground.isAir()) {
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, ground),
                        this.getX(), this.getY(), this.getZ(), 10, 0.15D, 0.05D, 0.15D, 0.08D);
            }
            if (playSound) {
                level.playSound(null, this.getX(), this.getY(), this.getZ(), PikminSprouts.PLUCK.get(),
                        net.minecraft.sounds.SoundSource.NEUTRAL, 1.0F, 0.9F + level.random.nextFloat() * 0.2F);
            }
        }
        if (player != null) {
            this.setFollowing(true);
        } else if (attacker != null && attacker.isAlive() && this.isDismissed()) {
            this.setTarget(attacker);
        }
    }

    private void tickBuried() {
        this.setDeltaMovement(0.0D, Math.min(0.0D, this.getDeltaMovement().y), 0.0D);
        if (++this.buriedTicks >= BURY_AUTO_POP_TICKS) {
            this.popOutOfGround(null);
        }
    }

    // 持ち主を設定する
    public void setOwner(@Nullable Player player) {
        this.ownerUUID = (player == null) ? null : player.getUUID();
    }

    // 持ち主のUUIDを返す
    @Nullable
    public UUID getOwnerUUID() {
        return this.ownerUUID;
    }

    // 持ち主のプレイヤーを返す(同じワールドにいなければ null)
    @Nullable
    public Player getOwner() {
        if (this.ownerUUID == null) {
            return null;
        }
        return this.level().getPlayerByUUID(this.ownerUUID);
    }

    // ついてくる状態かどうか
    public boolean isFollowing() {
        return this.following;
    }

    public void setFollowing(boolean following) {
        if (following && this.isBuried()) {
            return;   // 埋まっている間は、引っこ抜くまで戻らない
        }
        if (following && this.isDancing()) {
            return;   // 興奮状態は、連れ歩きに戻らない(「オゥ!」の声も出さない。ユーザーの指定)
        }
        if (following && this.isHomeBound()) {
            return;   // 係・住人は、連れ歩きに戻らない(外すときは releaseWork・leaveHome)
        }
        boolean wasFollowing = this.following;
        this.following = following;
        if (following) {
            this.unlatch();   // 笛で呼ばれた・持ち主が近づいた: 敵からはなれる
        }
        if (following && this.isDowned()) {
            this.standUp();
        }
        if (!following) {
            // 解散したら「一度離れるまで待つ」状態にする
            this.waitForOwnerToLeave = true;
            this.waitAfterDeliver = false;   // 解散させたときは、今までどおり1ブロック離れたら
        } else if (!wasFollowing) {
            // 連れ歩き状態になった: 「オゥ！」
            this.playCallSound();
        }
    }

    // 呼ばれてびっくりする声(色ごとに違う)
    private void playCallSound() {
        if (this.level().isClientSide) {
            return;
        }
        // 笛で何匹も一度に呼ばれても、同じ子が短い間に何度も鳴かない
        if (this.tickCount - this.lastCallSoundTick < 20) {
            return;
        }
        this.lastCallSoundTick = this.tickCount;
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                PikminSounds.CALL.get(this.getPikminColor()).get(),
                net.minecraft.sounds.SoundSource.NEUTRAL,
                0.8F, 0.95F + this.random.nextFloat() * 0.1F);
    }

    // 笛で呼ばれたとき。連れ歩き状態に戻り、戦いもやめる
    // 解散していたピクミンは、ジャンプしてから動き出す
    public void callByWhistle() {
        if (this.isDancing() || this.isHomeBound() || this.isBuried()) {
            return;   // 興奮状態・係・住人は、笛で呼んでも戻らない(ユーザーの指定)
        }
        this.getItemCarrier().dropAll();   // アイテム拾いを中断して、持っているものは、その場に落とす
        this.returnToFollowing();
    }

    // 連れ歩き状態に戻る(笛で呼んだときと同じ動き。運んでいるアイテムは落とさない)
    protected void returnToFollowing() {
        if (this.isDancing()) {
            return;
        }
        boolean wasDismissed = !this.following && !this.thrown && !this.isCharging();
        this.thrown = false;   // 飛んでいる最中に呼ばれたら、解散にしない
        this.setFollowing(true);
        this.setTarget(null);
        this.getNavigation().stop();

        PikminColor color = this.getPikminColor();
        boolean flyer = color == PikminColor.WING || color == PikminColor.GLOW;
        if (wasDismissed && !flyer && this.onGround() && !this.isPassenger() && !this.isInWater()) {
            this.setDeltaMovement(this.getDeltaMovement().x, HOP_POWER, this.getDeltaMovement().z);
            this.hasImpulse = true;
            this.hopDelay = HOP_DELAY;
        }
    }

    // ジャンプ中は、歩かない(上下だけ動く)
    @Override
    public void travel(Vec3 travelVector) {
        if (this.hopDelay > 0) {
            this.hopDelay--;
            super.travel(Vec3.ZERO);
        } else {
            super.travel(travelVector);
        }
    }

    // 投げられたときに呼ぶ。着地したら解散状態になる
    public void markThrown() {
        this.thrown = true;
        this.thrownTicks = 0;
        this.onThrown();
    }

    // 投げられた直後の、色ごとの処理(普通は何もしない。紫は、山の頂点で止まる準備をする)
    protected void onThrown() {
    }

    // 投げられてから何tickたったか(投げられていないときは、前の値のまま)
    protected int getThrownTicks() {
        return this.thrownTicks;
    }

    // 投げられて飛び終わったことにする(着地と同じ: 解散状態になる)。地面に着かない所(水の中)で止まったときに使う
    protected void finishThrow() {
        this.thrown = false;
        this.setFollowing(false);
        this.getNavigation().stop();
    }

    // オッチンの突進で、お尻から前へ投げ出されたときに呼ぶ。投げたのと同じあつかい(敵に当たったら、くっつく)
    public void markScatteredThrow() {
        this.markThrown();
        this.onScatteredThrow();
    }

    // 投げ出されたときの、色ごとの処理(普通は何もしない。紫は、着地の衝撃波を出さない)
    protected void onScatteredThrow() {
    }

    // ---- ロックオン(ロックオンレンズを持って投げたとき) ----

    // この投げでねらっている敵(いなければ null)。投げるときに、ピクミンハンドが決める
    public void setLockOnTarget(@Nullable LivingEntity target) {
        this.lockOnTarget = target;
    }

    // ねらっている敵が、まだ使えるか(生きていて、同じワールドにいる)。使えなければ null
    @Nullable
    protected LivingEntity getLockOnTarget() {
        LivingEntity t = this.lockOnTarget;
        if (t != null && t.isAlive() && !t.isRemoved() && t.level() == this.level()) {
            return t;
        }
        return null;
    }

    // 山なりに飛んでいる間、横の向きを、ねらっている敵のほうへ曲げる(横の速さは変えない。敵の真上を通り過ぎないように、
    // 残りの距離より速くはしない = 敵の上まで来たら、そのまま落ちて当たる)。全色で使う
    private void steerToLockOn() {
        LivingEntity t = this.getLockOnTarget();
        if (t == null) {
            return;
        }
        Vec3 v = this.getDeltaMovement();
        double dx = t.getX() - this.getX();
        double dz = t.getZ() - this.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 0.05D) {
            this.setDeltaMovement(0.0D, v.y, 0.0D);
            return;
        }
        double speed = Math.min(Math.sqrt(v.x * v.x + v.z * v.z), dist);
        this.setDeltaMovement(dx / dist * speed, v.y, dz / dist * speed);
    }

    // 着地したとき、足元のブロックの色の砂ぼこりを出す
    protected void spawnLandingDust() {
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        BlockState state = serverLevel.getBlockState(this.blockPosition().below());
        if (state.isAir()) {
            return;
        }
        serverLevel.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                this.getX(), this.getY() + 0.1D, this.getZ(),
                14, 0.25D, 0.05D, 0.25D, 0.12D);
    }

    // 突進を始める。始めたとたんに解散状態になる
    public void startCharge(Vec3 direction) {
        this.startCharge(direction, null);
    }

    // target があれば(ロックオンレンズ)、その敵を追いかけて突進する
    public void startCharge(Vec3 direction, @Nullable LivingEntity target) {
        this.chargeTarget = target;
        this.chargeElapsed = 0;
        this.chargeDir = new Vec3(direction.x, 0.0D, direction.z).normalize();
        this.steerChargeToTarget();
        this.chargeTicks = target != null ? CHARGE_LOCK_MAX_TICKS : CHARGE_TICKS;
        this.returnAfterCharge = true;
        this.afterChargeTicks = 0;
        this.thrown = false;
        this.setFollowing(false);
        this.getNavigation().stop();
        this.setTarget(null);
        this.faceChargeDirection();
    }

    public boolean isCharging() {
        return this.chargeTicks > 0;
    }

    // 突進で敵に当たったときの処理。色ごとに上書きできる(標準は、その敵と戦い始めるだけ)
    protected void onChargeHit(LivingEntity target) {
    }

    // 毎tickの突進処理
    private void tickCharge() {
        this.chargeElapsed++;
        // ロックオンした敵へ、毎tick向きを合わせる(追いかける)
        this.steerChargeToTarget();
        // 敵を狙うAIが、向きを変えてしまっても、毎tick突進の向きに戻す
        this.faceChargeDirection();

        // 横の壁にぶつかったら、そこで終わり
        if (this.horizontalCollision && this.chargeElapsed > 1) {
            this.chargeTicks = 0;
            this.chargeTarget = null;
            this.fallDistance = 0.0F;
            return;
        }

        // ロックオンした敵の真ん中まで来ても当たらなかった(体の一部だけに当たる敵など): 突進をやめて、その敵と戦う
        LivingEntity locked = this.chargeTarget;
        if (locked != null) {
            double dx = locked.getX() - this.getX();
            double dz = locked.getZ() - this.getZ();
            if (dx * dx + dz * dz < 0.25D) {
                this.chargeTicks = 0;
                this.chargeTarget = null;
                this.setDeltaMovement(0.0D, Math.min(this.getDeltaMovement().y, 0.0D), 0.0D);
                this.setTarget(locked);
                return;
            }
        }

        this.setDeltaMovement(
                this.chargeDir.x * CHARGE_SPEED,
                this.getDeltaMovement().y,
                this.chargeDir.z * CHARGE_SPEED);
        this.hurtMarked = true;
        this.fallDistance = 0.0F;
        this.chargeTicks--;

        // 敵対モブに触れたら、そこで突進を終えて、その敵と戦う
        // (中立mob は、持ち主の「ピクミンの設定」しだい)
        // (クイーンチャッピーは、体の一部(頭・おしりなど)に触れても当たる)
        List<LivingEntity> hits = EmpressBulblaxEntity.hitsIn(this.level(),
                LivingEntity.class,
                this.getBoundingBox().inflate(0.2D),
                m -> this.isThrowOrChargeTarget(m));
        if (!hits.isEmpty()) {
            LivingEntity target = hits.get(0);
            this.chargeTicks = 0;
            this.chargeTarget = null;
            this.setDeltaMovement(0.0D, Math.min(this.getDeltaMovement().y, 0.0D), 0.0D);
            this.onChargeHit(target);
            this.setTarget(target);
        }
    }

    // ロックオンした敵のほうへ、突進の向きを変える。敵がいなくなった・遠すぎるときは、ねらいをやめて、いまの向きのまま
    private void steerChargeToTarget() {
        LivingEntity t = this.chargeTarget;
        if (t == null) {
            return;
        }
        if (!t.isAlive() || t.level() != this.level() || this.distanceToSqr(t) > CHARGE_LOCK_GIVE_UP * CHARGE_LOCK_GIVE_UP) {
            this.chargeTarget = null;
            // 追いかけるために長くしていた時間を、ふつうの突進の長さまでにする
            this.chargeTicks = Math.min(this.chargeTicks, Math.max(0, CHARGE_TICKS - this.chargeElapsed));
            return;
        }
        double dx = t.getX() - this.getX();
        double dz = t.getZ() - this.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len > 1.0E-4D) {
            this.chargeDir = new Vec3(dx / len, 0.0D, dz / len);
        }
    }

    // 体と頭を、突進する向きに向ける
    private void faceChargeDirection() {
        float yaw = (float) (Math.atan2(-this.chargeDir.x, this.chargeDir.z) * (180.0D / Math.PI));
        this.setYRot(yaw);
        this.yRotO = yaw;
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
        this.yHeadRot = yaw;
        this.yHeadRotO = yaw;
        this.setXRot(0.0F);
    }

    // 投げられて飛んでいる最中かどうか
    public boolean isThrown() {
        return this.thrown;
    }

    // ★追加: 投げられたときの高さの倍率。1.0が標準で、色ごとに上書きできる
    public double getThrowHeightMultiplier() {
        return 1.0D;
    }

    // ★追加: 投げられて敵に当たった瞬間に呼ばれる。色ごとのクラスで上書きする(普通は何もしない)
    protected void onThrownHit(LivingEntity target) {
    }

    // ---- 敵にくっつく ----

    // 投げて敵に当たったとき、くっつく色か(岩ピクミンだけ false)
    protected boolean canLatch() {
        return true;
    }

    // 敵にくっついているか
    public boolean isLatched() {
        return this.entityData.get(LATCH_TARGET) >= 0;
    }

    // くっついている敵(いない・読みこまれていない・死んでいるときは null)
    @Nullable
    public LivingEntity getLatchTarget() {
        int id = this.entityData.get(LATCH_TARGET);
        if (id < 0) {
            return null;
        }
        Entity e = this.level().getEntity(id);
        if (e instanceof LivingEntity living && living.isAlive() && !living.isRemoved()) {
            return living;
        }
        return null;
    }

    // 投げて当てる・トツゲキ笛の突進で、ぶつかったら戦う相手か。ふつうの敵(設定しだい)と、壊す壁。
    // 壊す壁は、自動ではねらわない(ユーザーの指定: 投げる・指示でだけ。DismissedTargetGoal は isAttackTarget のまま)
    private boolean isThrowOrChargeTarget(Entity target) {
        return PikminSettings.isAttackTarget(this, target)
                || (target instanceof PikminObstacle obstacle && obstacle.isAlive());   // 壊す壁・火や毒の穴
    }

    // 敵にくっつく。当たった場所に近い、敵の体の表面(横か、背中の上)を選ぶ
    protected void latchOnto(LivingEntity target) {
        if (target instanceof BreakableWallEntity wall) {
            this.latchOntoWall(wall);
            return;
        }
        double dx = this.getX() - target.getX();
        double dz = this.getZ() - target.getZ();
        double dy = this.getY() - target.getY();
        double half = target.getBbWidth() * 0.5D;
        double height = target.getBbHeight();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-3D) {
            double angle = this.random.nextDouble() * Math.PI * 2.0D;
            dx = Math.cos(angle);
            dz = Math.sin(angle);
            len = 1.0D;
        }
        if (target instanceof EmpressBulblaxEntity boss) {
            this.latchOntoEmpress(boss);
            return;
        }
        if (target instanceof GroovyLongLegsEntity groovy) {
            this.latchOntoHead(groovy, groovy.headBox());
            return;
        }
        if (target instanceof ManAtLegsEntity mal) {
            this.latchOntoHead(mal, mal.headBox());   // ダマグモキャノンも、頭の箱にくっつく
            return;
        }
        double ox;
        double oy;
        double oz;
        if (dy >= height * LATCH_TOP_RATIO) {
            // 上から当たった: 背中の上
            double r = Math.min(len, half * LATCH_TOP_SPREAD);
            ox = dx / len * r;
            oz = dz / len * r;
            oy = height;
        } else {
            // 横から当たった: 体の横(ピクミンの体の半分が、敵の体にうまる)
            ox = dx / len * half;
            oz = dz / len * half;
            oy = Math.max(0.0D, Math.min(dy, height - this.getBbHeight() * 0.5D));
        }
        // 敵が向きを変えても同じ場所にいるように、敵の向きを0にしたときの位置にして覚える
        double yaw = Math.toRadians(target.yBodyRot);
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        this.entityData.set(LATCH_X, (float) (ox * cos + oz * sin));
        this.entityData.set(LATCH_Y, (float) oy);
        this.entityData.set(LATCH_Z, (float) (-ox * sin + oz * cos));
        this.entityData.set(LATCH_PART, -1);
        this.entityData.set(LATCH_TARGET, target.getId());
        this.latchAttackCooldown = LATCH_FIRST_ATTACK_DELAY;
        this.getNavigation().stop();
        this.snapToLatch(target);
        this.hurtMarked = true;
    }

    // 壊す壁にくっつく: 当たった場所の、壁の表か裏の面(横はしと上下は、壁からはみ出さないように)
    private void latchOntoWall(BreakableWallEntity wall) {
        Direction face = wall.getFacing();
        double nx = face.getStepX();
        double nz = face.getStepZ();
        double dx = this.getX() - wall.getX();
        double dz = this.getZ() - wall.getZ();
        double side = dx * nx + dz * nz >= 0.0D ? 1.0D : -1.0D;   // 表がわか、裏がわか
        double along = dx * -nz + dz * nx;                          // 壁にそった位置
        double limit = BreakableWallEntity.WALL_WIDTH * 0.5D - this.getBbWidth() * 0.5D;
        along = Math.max(-limit, Math.min(limit, along));
        double depth = (BreakableWallEntity.WALL_THICKNESS + this.getBbWidth()) * 0.5D * side;
        double ox = nx * depth + -nz * along;
        double oz = nz * depth + nx * along;
        double oy = Math.max(0.0D, Math.min(this.getY() - wall.getY(), BreakableWallEntity.WALL_HEIGHT - this.getBbHeight()));
        double yaw = Math.toRadians(wall.yBodyRot);
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        this.entityData.set(LATCH_X, (float) (ox * cos + oz * sin));
        this.entityData.set(LATCH_Y, (float) oy);
        this.entityData.set(LATCH_Z, (float) (-ox * sin + oz * cos));
        this.entityData.set(LATCH_PART, -1);
        this.entityData.set(LATCH_TARGET, wall.getId());
        this.latchAttackCooldown = LATCH_FIRST_ATTACK_DELAY;
        this.getNavigation().stop();
        this.snapToLatch(wall);
        this.hurtMarked = true;
    }

    // クイーンチャッピーにくっつく: いちばん近い部位(箱)の表面(箱の上か、いちばん近い横の面)を選び、
    // その部位の中の位置として覚える(体が曲がっても、その部位といっしょに動く)
    private void latchOntoEmpress(EmpressBulblaxEntity boss) {
        int part = boss.closestBoxIndex(this.position());
        double[] b = boss.boxSpec(part);             // {前の端, 後ろの端, 横の半分, 下, 上}
        double[] p = boss.toLocal(part, this.position());   // {前への距離, 左への距離, 高さ}
        double fw = Mth.clamp(p[0], b[1], b[0]);
        double lt = Mth.clamp(p[1], -b[2], b[2]);
        double y;
        if (p[2] >= b[4] * LATCH_TOP_RATIO) {
            // 箱の上: 箱の真ん中から LATCH_TOP_SPREAD の範囲
            double mid = (b[0] + b[1]) * 0.5D;
            double spread = (b[0] - b[1]) * 0.5D * LATCH_TOP_SPREAD;
            fw = Mth.clamp(fw, mid - spread, mid + spread);
            lt = Mth.clamp(lt, -b[2] * LATCH_TOP_SPREAD, b[2] * LATCH_TOP_SPREAD);
            y = b[4];
        } else {
            // 横: いちばん近い面(前・後ろ・左・右)へ
            double toFront = Math.abs(p[0] - b[0]);
            double toBack = Math.abs(p[0] - b[1]);
            double toSide = Math.abs(Math.abs(p[1]) - b[2]);
            if (toSide <= toFront && toSide <= toBack) {
                lt = p[1] >= 0.0D ? b[2] : -b[2];
            } else if (toFront <= toBack) {
                fw = b[0];
            } else {
                fw = b[1];
            }
            y = Math.max(b[3], Math.min(p[2], b[4] - this.getBbHeight() * 0.5D));
        }
        this.entityData.set(LATCH_X, (float) fw);
        this.entityData.set(LATCH_Y, (float) y);
        this.entityData.set(LATCH_Z, (float) lt);
        this.entityData.set(LATCH_PART, part);
        this.entityData.set(LATCH_TARGET, boss.getId());
        this.latchAttackCooldown = LATCH_FIRST_ATTACK_DELAY;
        this.getNavigation().stop();
        this.snapToLatch(boss);
        this.hurtMarked = true;
    }

    // 頭だけに当たり判定がある敵(ダマグモインフェルノ・ダマグモキャノン)の頭にくっつく(本体の箱ではなく、頭の箱で、上か横を選ぶ)
    private void latchOntoHead(LivingEntity boss, AABB head) {
        double dx = this.getX() - boss.getX();
        double dz = this.getZ() - boss.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-3D) {
            double angle = this.random.nextDouble() * Math.PI * 2.0D;
            dx = Math.cos(angle);
            dz = Math.sin(angle);
            len = 1.0D;
        }
        double half = (head.maxX - head.minX) * 0.5D;
        double bottom = head.minY - boss.getY();
        double top = head.maxY - boss.getY();
        double dy = this.getY() - boss.getY();
        double ox;
        double oy;
        double oz;
        if (dy >= bottom + (top - bottom) * LATCH_TOP_RATIO) {
            // 上から当たった: 頭の上
            double r = Math.min(len, half * LATCH_TOP_SPREAD);
            ox = dx / len * r;
            oz = dz / len * r;
            oy = top;
        } else {
            // 横から当たった: 頭の横
            ox = dx / len * half;
            oz = dz / len * half;
            oy = Mth.clamp(dy, bottom, top - this.getBbHeight() * 0.5D);
        }
        double yaw = Math.toRadians(boss.yBodyRot);
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        this.entityData.set(LATCH_X, (float) (ox * cos + oz * sin));
        this.entityData.set(LATCH_Y, (float) oy);
        this.entityData.set(LATCH_Z, (float) (-ox * sin + oz * cos));
        this.entityData.set(LATCH_PART, -1);
        this.entityData.set(LATCH_TARGET, boss.getId());
        this.latchAttackCooldown = LATCH_FIRST_ATTACK_DELAY;
        this.getNavigation().stop();
        this.snapToLatch(boss);
        this.hurtMarked = true;
    }

    // 敵からはなれる(その場から落ちる)
    public void unlatch() {
        if (this.isLatched()) {
            this.entityData.set(LATCH_TARGET, -1);
        }
    }

    // くっついている場所へ、位置を合わせて、敵のほうを向く
    private void snapToLatch(LivingEntity target) {
        double lx = this.entityData.get(LATCH_X);
        double lz = this.entityData.get(LATCH_Z);
        int part = this.entityData.get(LATCH_PART);
        double x;
        double z;
        // 向く先(体の真ん中のほう)
        double faceX = target.getX();
        double faceZ = target.getZ();
        if (part >= 0 && target instanceof EmpressBulblaxEntity boss) {
            // クイーンチャッピー: くっついている部位の、いまの(曲がった体での)位置へ。その部位の真ん中のほうを向く
            Vec3 at = boss.toWorld(part, lx, lz, this.entityData.get(LATCH_Y));
            double[] b = boss.boxSpec(part);
            Vec3 mid = boss.toWorld(part, (b[0] + b[1]) * 0.5D, 0.0D, 0.0D);
            x = at.x;
            z = at.z;
            faceX = mid.x;
            faceZ = mid.z;
        } else {
            double yaw = Math.toRadians(target.yBodyRot);
            double cos = Math.cos(yaw);
            double sin = Math.sin(yaw);
            x = target.getX() + lx * cos - lz * sin;
            z = target.getZ() + lx * sin + lz * cos;
        }
        this.setPos(x, target.getY() + this.entityData.get(LATCH_Y), z);
        this.setDeltaMovement(Vec3.ZERO);
        this.fallDistance = 0.0F;

        float face = (float) (Math.atan2(-(faceX - x), faceZ - z) * (180.0D / Math.PI));
        this.setYRot(face);
        this.yBodyRot = face;
        this.yHeadRot = face;
        this.setXRot(0.0F);
    }

    // くっついているのをやめるべきか(サーバー側)
    private boolean shouldLetGo(LivingEntity target) {
        return !this.isAlive() || this.isPassenger() || this.isNoAi() || this.isDowned()
                || this.following || this.thrown || this.isCharging()
                || target.level() != this.level()
                // (クイーンチャッピーは体が長く、おしりの先が真ん中から遠いので、距離では見ない。位置は体から決まる)
                // (ダマグモインフェルノも、本体の箱は頭の下の地面で、眠っている頭は高いので、距離では見ない)
                || (!(target instanceof EmpressBulblaxEntity) && !(target instanceof GroovyLongLegsEntity)
                        && !(target instanceof ManAtLegsEntity)
                        && this.distanceToSqr(target) > LATCH_MAX_DISTANCE * LATCH_MAX_DISTANCE)
                || (target instanceof SheargrubMaleEntity grub && grub.isUntouchable());   // ウジンコが潜った
    }

    // 毎tick: くっついている間は、敵の動きに合わせて位置を決めて(画面側も同じ計算)、ときどき攻撃する
    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide && this.isBuried()) {
            this.tickBuried();
        }
        if (!this.isLatched()) {
            return;
        }
        LivingEntity target = this.getLatchTarget();
        if (this.level().isClientSide) {
            if (target != null) {
                this.snapToLatch(target);
            }
            return;
        }
        if (target == null || this.shouldLetGo(target)) {
            this.unlatch();
            return;
        }
        this.snapToLatch(target);
        this.setTarget(target);
        if (--this.latchAttackCooldown <= 0) {
            this.latchAttackCooldown = LATCH_ATTACK_INTERVAL;
            this.triggerAnim("attack_controller", "attack");
            this.swing(InteractionHand.MAIN_HAND);
            this.doHurtTarget(target);
        }
    }

    // くっついている間は、ほかのエンティティに押されない(押し合いの数にも入らないので、敵やほかのピクミンが圧死しない)
    @Override
    public boolean isPushable() {
        return !this.isLatched() && !this.isBuried() && super.isPushable();
    }

    // プレイヤーとは押し合わない(ユーザーの指定: ブランチマイニングの帰りなど、せまい所でピクミンにじゃまされて、
    // ブロックを登れないことがあった)。プレイヤーがピクミンを押すとき(push)も、ピクミンがプレイヤーを押すとき(doPush)も、何もしない
    @Override
    public void push(net.minecraft.world.entity.Entity other) {
        if (other instanceof Player) {
            return;
        }
        super.push(other);
    }

    @Override
    protected void doPush(net.minecraft.world.entity.Entity other) {
        if (other instanceof Player) {
            return;
        }
        super.doPush(other);
    }

    // くっついている間は、まわりを押さない(たくさんくっついても、圧死しない)
    @Override
    protected void pushEntities() {
        if (!this.isLatched()) {
            super.pushEntities();
        }
    }

    // 投げられて、相手の頭の上から落ちてきたか(下向きに動いていて、足が相手の高さの STOMP_HEIGHT_RATIO より上)
    private boolean isFallingOnto(LivingEntity target) {
        return this.getDeltaMovement().y < 0.0D
                && this.getY() >= target.getY() + target.getBbHeight() * STOMP_HEIGHT_RATIO;
    }

    // 背の低い敵(ベビーチャッピー)用: このtickで動く前の高さ(yo)も見る。
    // 落ちる速さ(1tickに0.5〜1ブロック)にくらべて体が低い(0.7)ので、当たったと分かったときには
    // もう地面近くまで下がっていて、isFallingOnto だと「横から当たった」になってしまうため
    private boolean wasFallingOnto(LivingEntity target) {
        double line = target.getY() + target.getBbHeight() * STOMP_HEIGHT_RATIO;
        return this.getDeltaMovement().y < 0.0D && Math.max(this.yo, this.getY()) >= line;
    }

    // ウジンコを踏みつぶす: 無敵時間を無視して、体力をすべて減らす。鈍い音と火花
    // (紫ピクミンの着地の衝撃波 `PurpleShockwave.emit` からも呼ぶ)
    void stompSheargrub(SheargrubMaleEntity grub) {
        this.stompOneHit(grub);
    }

    // 頭の上からの一撃で倒す(ウジンコ・チャッピーの幼生)
    void stompOneHit(LivingEntity grub) {
        grub.invulnerableTime = 0;
        grub.hurt(this.damageSources().mobAttack(this), grub.getHealth() + STOMP_EXTRA_DAMAGE);
        this.level().playSound(null, grub.getX(), grub.getY(), grub.getZ(), OatchiSounds.IMPACT.get(),
                net.minecraft.sounds.SoundSource.NEUTRAL, STOMP_VOLUME, 0.9F + this.random.nextFloat() * 0.2F);
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.CRIT, grub.getX(), grub.getY() + grub.getBbHeight(), grub.getZ(),
                    STOMP_PARTICLES, 0.3D, 0.1D, 0.3D, 0.1D);
        }
    }

    // ★追加: 水の中で、水面に浮かぶか。青など、持ち主の深さに合わせて潜る色が false にする
    protected boolean shouldFloatAtSurface() {
        return true;
    }

    // ★追加: 水に入るとダメージを受けるか。青・光など、水に強い色のクラスで false にする
    protected boolean isHurtByWater() {
        return true;
    }

    // 敵に食べられて倒されるところか(サーバー側だけ、保存しない)。白ピクミンの毒返しは、このときだけ(ユーザーの指定)。
    // 食べる攻撃(チャッピーのかみつき・ウジンコ♂の食べる)が、倒す直前に markEaten、倒したあと clearEaten を呼ぶ
    private boolean beingEaten = false;

    public void markEaten() {
        this.beingEaten = true;
    }

    public void clearEaten() {
        this.beingEaten = false;
    }

    protected boolean isBeingEaten() {
        return this.beingEaten;
    }

    // ★追加: 殴ったときのノックバックをなくす(殴る前の動きに戻す)。
    //        岩の「投げて当てた」ダメージは、これを通らないので、ノックバックが残る
    @Override
    //        通常攻撃は、無敵時間を無視する(何匹で殴っても、1回ずつダメージが入る)
    public boolean doHurtTarget(Entity target) {
        Vec3 motionBefore = target.getDeltaMovement();
        target.invulnerableTime = 0;
        // 殴るあいだだけ、攻撃力に NORMAL_ATTACK_SCALE をかける(投げて当てたダメージなどには、かけない)
        // 同じ相手を大勢で殴っているときは、さらに小さくする(PikminCrowdDamage)
        AttributeInstance attack = this.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attack != null && attack.getModifier(NORMAL_ATTACK_SCALE_ID) == null) {
            double scale = NORMAL_ATTACK_SCALE;
            if (!this.level().isClientSide) {
                scale *= PikminCrowdDamage.recordAndGetFactor(this, target);
            }
            attack.addTransientModifier(new AttributeModifier(NORMAL_ATTACK_SCALE_ID, "pikmin_normal_attack_scale",
                    scale - 1.0D, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
        boolean hit;
        try {
            hit = super.doHurtTarget(target);
        } finally {
            if (attack != null) {
                attack.removeModifier(NORMAL_ATTACK_SCALE_ID);
            }
        }
        if (hit) {
            target.setDeltaMovement(motionBefore);
            target.hurtMarked = true;   // 戻した動きを、画面側にも伝える
        }
        return hit;
    }

    // ★追加: 息が減る「溺れ」は使わず、水ダメージに一本化する
    @Override
    public boolean canBreatheUnderwater() {
        return true;
    }

    // 整地で壊しに向かっている・壊しているブロック(サーバー側だけ。同じブロックに集まりすぎないように使う、LevelingDigGoal)
    @Nullable
    private BlockPos levelingDigPos = null;

    @Nullable
    public BlockPos getLevelingDigPos() {
        return this.levelingDigPos;
    }

    public void setLevelingDigPos(@Nullable BlockPos pos) {
        this.levelingDigPos = pos;
    }

    // 最後に整地の作業(たたく・埋める)をした時刻(サーバー側だけ)。作業中の範囲が遠くに変わったら、
    // この時刻から LevelingDigGoal.FOLLOW_NEXT_TICKS 以内なら歩いて行く
    private long levelingWorkTime = -1000000L;

    public long getLevelingWorkTime() {
        return this.levelingWorkTime;
    }

    public void setLevelingWorkTime(long time) {
        this.levelingWorkTime = time;
    }

    // 整地で向かっている間は、水・溶岩の流れに押されない(流されて着けなかった)
    @Override
    public boolean isPushedByFluid() {
        return super.isPushedByFluid() && this.levelingDigPos == null;
    }

    // 木こりで幹を登っている間の位置(LumberGoal が決める。null = 登っていない)
    @Nullable
    private Vec3 climbAnchor = null;
    private float climbYaw = 0.0F;
    // 登り始めた地面(登っている途中でワールドを閉じたら、ここに立っていたことにして保存する)
    @Nullable
    private Vec3 climbGround = null;

    public void setClimbAnchor(@Nullable Vec3 anchor, float yaw, @Nullable Vec3 ground) {
        this.climbAnchor = anchor;
        this.climbYaw = yaw;
        this.climbGround = anchor == null ? null : ground;
    }

    // 整地でブロックをたたけるのが、ふつうより下へどれだけ深いか(ブロック)。浮いている羽ピクミンは、浮いている高さぶん(WingPikminEntity)
    public double getLevelingReachExtraDown() {
        return 0.0D;
    }

    // 解散状態(持ち主がいて、ついてこない)かどうか
    public boolean isDismissed() {
        return this.ownerUUID != null && !this.following;
    }

    // 投げられて高いところから落ちても、落下ダメージを受けない
    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false;
    }

    // ダメージを受けたときの声(色ごと)
    @Override
    // (パニック中は、ダメージの声を出さない。パニックの声だけにする)
    protected net.minecraft.sounds.SoundEvent getHurtSound(DamageSource source) {
        // (状態異常になった最初のtickは、まだパニックの目印がつく前なので、状態異常があるかも見る)
        if (this.isPanicking()
                || (this.hasPanicAffliction() && PikminSounds.PANIC.containsKey(this.getPikminColor()))) {
            return null;
        }
        return PikminSounds.DAMAGE.get(this.getPikminColor()).get();
    }

    // ★火のダメージで体につく火の長さ(秒。パニックが始まれば、そのあとはパニックが火を続ける)
    private static final int FIRE_PANIC_SECONDS = 3;

    // 落下ダメージは、どの経路でも受けない
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(net.minecraft.tags.DamageTypeTags.IS_FALL)) {
            return false;
        }
        boolean hurt = super.hurt(source, amount);
        // 焚き火・火・マグマブロックなどの火のダメージを受けたら、体に火がついてパニックになる(ユーザーの指定: 火元から離れる意味も込めて)。
        // 火に強い色(赤・ヒカリ)は、もともと火のダメージを受けない
        if (hurt && !this.level().isClientSide && source.is(net.minecraft.tags.DamageTypeTags.IS_FIRE)
                && !this.fireImmune() && this.isAlive() && !this.isPanicking()) {
            this.setSecondsOnFire(FIRE_PANIC_SECONDS);
        }
        if (hurt && (this.isPikminSleeping() || this.getRelaxPose() != RELAX_NONE) && !this.level().isClientSide) {
            this.wakeUp();   // 眠っていた・くつろいでいたら、攻撃されて起きる
        }

        // ダメージを受けたら、花 → つぼみ → 葉 と、1段階下がる
        if (hurt && this.isAlive() && this.getGrowthStage() > STAGE_LEAF
                && this.level() instanceof ServerLevel serverLevel) {
            this.setGrowthStage(this.getGrowthStage() - 1);
            serverLevel.sendParticles(ParticleTypes.CHERRY_LEAVES,
                    this.getX(), this.getY() + this.getBbHeight(), this.getZ(),
                    6, 0.15D, 0.1D, 0.15D, 0.0D);
        }
        return hurt;
    }

    // ワールドを閉じても持ち主を忘れないように保存する
    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (this.ownerUUID != null) {
            tag.putUUID("PikminOwner", this.ownerUUID);
        }
        tag.putBoolean("PikminFollowing", this.following);
        tag.putInt("PikminGrowth", this.getGrowthStage());
        tag.putBoolean("PikminDowned", this.isDowned());
        tag.putInt("PikminShock", this.shockTicks);
        if (this.isBuried()) {
            tag.putInt("PikminBuried", this.buriedTicks);
        }
        this.getItemCarrier().save(tag);   // 運んでいるアイテム(ワールドを閉じても、なくならないように)
        if (this.isWorker()) {
            tag.putByte("PikminWorkKind", this.getWorkKind());
            tag.putLong("PikminWorkSite", this.getWorkSite());
            tag.putInt("PikminWorkGen", this.workGeneration);
        }
        if (this.isResident()) {
            tag.putBoolean("PikminResident", true);
            tag.putInt("PikminResidentGen", this.residentGeneration);
        }
        tag.putInt("PikminVeteranWork", this.veteranWorkTicks);
        tag.putInt("PikminVeteranKills", this.veteranKills);
        tag.putInt("PikminAffection", this.affection);
        tag.putInt("PikminTogether", this.togetherTicks);
        tag.putInt("PikminKillAffection", this.killAffectionCount);
        tag.putByte("PikminPersonality", this.personality);
        tag.putBoolean(NAME_RULE_KEY, true);

        // 木こりで幹を登っている途中: 重さなしのまま・空中のまま保存しない(入り直すと空中で止まっていた)。
        // 登り始めた地面に立っていたことにする(木こりの続きは、読みこんだあと最初から)
        if (this.climbAnchor != null) {
            tag.putBoolean("NoGravity", false);
            if (this.climbGround != null) {
                Vec3 spot = this.findLoadSpot(this.climbGround);
                tag.put("Pos", this.newDoubleList(spot.x, spot.y, spot.z));
            }
        }
    }

    // ★読みこんだあと、この時間(tick)は押し合い・窒息のダメージを受けない(大勢の木こりが木のまわりに重なって読みこまれ、何匹か死んでいた)
    private static final int LOAD_CROWD_PROTECT_TICKS = 200;
    // ★木に登ったまま保存するとき、地面に置く場所をさがす広さ(ブロック)。ピクミンごとに向きをずらして散らす
    private static final int LOAD_SPOT_RADIUS = 3;

    // 木に登ったまま保存するときの、地面の置き場所: 登り始めた地面のまわりで、足もとと頭が空いていて、下が固い所
    // (同じ木の大勢が1か所に重ならないように、ピクミンの番号で向きと距離をずらす。見つからなければ、登り始めた地面)
    // ★ブロックの中に埋まっているかを調べる間かく(tick)
    private static final int WALL_ESCAPE_INTERVAL = 10;

    // ブロックの中に埋まったら(苗木が木に育って幹の中になった・砂が落ちてきた など)、近くの空いている所へ出る。
    // 自分では出られず、仕事に移らないと窒息死していた。木に登っている間・乗っている・くっついている間はのぞく
    private void escapeFromWall() {
        if (this.level().isClientSide || this.tickCount % WALL_ESCAPE_INTERVAL != 0 || !this.isAlive()
                || this.noPhysics || this.climbAnchor != null || this.isPassenger() || this.isLatched() || !this.isInWall()) {
            return;
        }
        Vec3 spot = this.findLoadSpot(this.position());
        if (!spot.equals(this.position())) {
            this.setPos(spot.x, spot.y, spot.z);
            this.setDeltaMovement(Vec3.ZERO);
            this.getNavigation().stop();
        }
    }

    // 地面の近くの、足もとと頭が空いていて下が固い所(木から下りたとき・木こりをやめたときにも使う。LumberGoal)
    public Vec3 findFreeSpotNear(Vec3 ground) {
        return this.findLoadSpot(ground);
    }

    private Vec3 findLoadSpot(Vec3 ground) {
        BlockPos base = BlockPos.containing(ground);
        double start = (this.getId() * 137.508D) % 360.0D;   // ピクミンごとに向きをずらす(黄金角)
        for (int r = 0; r <= LOAD_SPOT_RADIUS; r++) {
            int steps = r == 0 ? 1 : 8 * r;
            for (int i = 0; i < steps; i++) {
                double a = Math.toRadians(start + i * 360.0D / steps);
                int dx = (int) Math.round(Math.cos(a) * r);
                int dz = (int) Math.round(Math.sin(a) * r);
                for (int dy = 0; dy >= -1 && dy <= 1; dy = dy == 0 ? 1 : dy == 1 ? -1 : 2) {
                    BlockPos feet = base.offset(dx, dy, dz);
                    if (this.level().isLoaded(feet)
                            && this.level().getBlockState(feet).getCollisionShape(this.level(), feet).isEmpty()
                            && this.level().getBlockState(feet.above()).getCollisionShape(this.level(), feet.above()).isEmpty()
                            && !this.level().getBlockState(feet.below()).getCollisionShape(this.level(), feet.below()).isEmpty()) {
                        double jitter = ((this.getId() * 31) % 7 - 3) * 0.06D;
                        return new Vec3(feet.getX() + 0.5D + jitter, feet.getY(), feet.getZ() + 0.5D - jitter);
                    }
                }
            }
        }
        // 見つからない(チャンクが読みこまれていない など): 1点に重ならないように、少しだけずらす
        double a = Math.toRadians(start);
        double r = 0.3D + (this.getId() % 5) * 0.2D;
        return ground.add(Math.cos(a) * r, 0.0D, Math.sin(a) * r);
    }

    // 保存したデータを読み込む
    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // ピクミンは重さなしで保存しない(前のセーブで、木に登ったまま保存されて空中で止まっていたピクミンを落とす)
        this.setNoGravity(false);
        this.protectFromCrowding(LOAD_CROWD_PROTECT_TICKS);   // 読みこんだ直後は、重なっていても押し合い・窒息で死なない
        if (tag.hasUUID("PikminOwner")) {
            this.ownerUUID = tag.getUUID("PikminOwner");
        }
        // 古いデータ(この項目がない)は、連れ歩き状態として読み込む
        this.following = !tag.contains("PikminFollowing") || tag.getBoolean("PikminFollowing");

        // 解散状態で読み込んだ場合も、一度離れるまで自動で戻らない
        this.waitForOwnerToLeave = !this.following;

        this.setGrowthStage(tag.getInt("PikminGrowth"));
        this.entityData.set(DOWNED, tag.getBoolean("PikminDowned"));
        this.shockTicks = tag.contains("PikminShock") ? tag.getInt("PikminShock") : -1;
        if (tag.contains("PikminBuried")) {
            this.entityData.set(BURIED, true);
            this.buriedTicks = Math.max(0, tag.getInt("PikminBuried"));
        }
        this.getItemCarrier().load(tag);
        this.entityData.set(WORK_KIND, tag.getByte("PikminWorkKind"));
        this.entityData.set(WORK_SITE, tag.getLong("PikminWorkSite"));
        this.workGeneration = tag.getInt("PikminWorkGen");
        this.entityData.set(RESIDENT, tag.getBoolean("PikminResident"));
        this.residentGeneration = tag.getInt("PikminResidentGen");
        this.veteranWorkTicks = tag.getInt("PikminVeteranWork");
        this.veteranKills = tag.getInt("PikminVeteranKills");
        this.affection = tag.getInt("PikminAffection");
        this.syncAffectionLevel();
        this.togetherTicks = tag.getInt("PikminTogether");
        this.killAffectionCount = tag.getInt("PikminKillAffection");
        this.personality = tag.getByte("PikminPersonality");
        this.updateVeteranLevel();
        // 前は、オニヨンから出したときにも自動の名前をつけていた。名前は住人にしたときだけ(ユーザーの指定)なので、
        // この決まりの前に保存された、住人でない子の自動の名前は1回だけ外す(名札でつけた名前・ベテランポイントはそのまま)
        if (!tag.getBoolean(NAME_RULE_KEY)) {
            this.dropOldAutoName();
        }
    }

    // 名前は住人にしたときだけ、の決まりで保存したしるし
    private static final String NAME_RULE_KEY = "PikminNameRule";

    // 住人でない子の、自動でついた名前を外す(前の決まりの名前)
    private void dropOldAutoName() {
        if (!this.isResident() && autoNameIndex(this.getCustomName()) >= 0) {
            this.setCustomName(null);
        }
    }

    // 毎tick呼ばれる処理
    @Override
    public void aiStep() {
        super.aiStep();
        // 木こりで幹を登っている間は、動く処理が終わったあとに、決めた位置へ置き直す(LumberGoal)
        if (this.climbAnchor != null && !this.level().isClientSide) {
            this.setPos(this.climbAnchor.x, this.climbAnchor.y, this.climbAnchor.z);
            this.setDeltaMovement(Vec3.ZERO);
            // 向きも、幹のほうに置き直す(動く処理が横を向かせていた)
            this.setYRot(this.climbYaw);
            this.yBodyRot = this.climbYaw;
            this.yHeadRot = this.climbYaw;
        }

        if (this.crowdProtectTicks > 0) {
            this.crowdProtectTicks--;
        }
        this.escapeFromWall();

        // パニック: サーバーで始める・やめる。画面側では、パニック中は声を流す
        if (!this.level().isClientSide) {
            this.tickPanic();
            this.tickDance();
            this.getItemCarrier().tick();   // アイテム拾い: 続けられなくなったら、持っているものを落とす
            this.tickOwnerOffline();        // 持ち主がワールドから出ていたら、しまう(入り直したら戻る)
            this.tickWorkSite();            // 係: 畑・牧場がなくなったら、解散状態に戻る
            this.tickResident();            // 住人: 拠点がなくなったら住人をやめる
            this.syncHomeWaterMalus();      // 拠点のピクミン(水に弱い色)は、水を通る道を選ばない
            if (LumberGoal.DEBUG && this.getWorkKind() == WORK_LUMBER) {   // 調べる記録(木こりで棒立ちの子)
                StringBuilder goals = new StringBuilder();
                this.goalSelector.getRunningGoals().forEach(g -> goals.append(g.getGoal().getClass().getSimpleName()).append(' '));
                for (net.minecraft.world.entity.ai.goal.WrappedGoal w : this.goalSelector.getAvailableGoals()) {
                    if (w.getGoal() instanceof LumberGoal lg) {
                        lg.debugTick(goals.toString().trim());
                    }
                }
            }
            this.tickVeteran();             // ベテラン: 係として働いた時間を数える
            this.tickSleepState();          // 眠る・のび
        } else if (this.isPanicking()) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                    com.pikmin.companions.client.PikminPanicSound.ensurePlaying(this));
        }
        if (this.level().isClientSide && this.isDancing()) {
            this.spawnDanceMist();   // 興奮状態: 葉っぱにピンクのもくもく
        }

        // 倒れてから、決まった時間がたったら、自動で起き上がる
        if (!this.level().isClientSide && this.isDowned() && this.autoStandTicks >= 0
                && --this.autoStandTicks < 0) {
            this.autoStandUp();
        }
        if (!this.level().isClientSide) {
            this.tickShock();   // 電気でしびれている
        }

        if (!this.level().isClientSide && this.chargeTicks > 0) {
            this.tickCharge();
        }

        // 突進が終わって、少し待っても敵がいなければ、連れ歩き状態に戻る
        // (アイテムへ向かっている間は、拾うまで待つ。運んでいるなら、連れ歩きに戻っても落とさずに最後まで運ぶ。ユーザーの指定)
        if (!this.level().isClientSide && this.returnAfterCharge && this.chargeTicks <= 0
                && !this.getItemCarrier().isHeadingToItem()) {
            if (++this.afterChargeTicks >= AFTER_CHARGE_WAIT) {
                this.returnAfterCharge = false;
                this.afterChargeTicks = 0;
                LivingEntity enemy = this.getTarget();
                if (this.isDismissed() && (enemy == null || !enemy.isAlive())) {
                    if (this.getItemCarrier().isCarrying()) {
                        this.returnToFollowing();   // 笛で呼んだのではないので、持っているものは落とさない
                    } else {
                        this.callByWhistle();
                    }
                }
            }
        }

        // ★追加: 水に入っている間、少しずつダメージを受ける(水に強い色は受けない)
        if (!this.level().isClientSide && this.isInWater() && this.isHurtByWater()) {
            if (++this.waterTicks >= WATER_DAMAGE_INTERVAL) {
                this.waterTicks = 0;
                this.hurt(this.damageSources().drown(), WATER_DAMAGE);
            }
        } else {
            this.waterTicks = 0;
        }

        // 投げられたあとの判定(敵に当たる / 地面に着く)
        if (!this.level().isClientSide && !this.thrown) {
            this.lockOnTarget = null;   // 着地したら、ねらいを忘れる
        }
        if (!this.level().isClientSide && this.thrown) {
            this.thrownTicks++;
            this.steerToLockOn();

            // 飛んでいる最中に敵対モブに触れたら、その場で着地扱いにして戦闘開始
            // (中立mob は、持ち主の「ピクミンの設定」しだい)
            LivingEntity hitMonster = null;
            if (this.thrownTicks >= 2) {
                // (クイーンチャッピーは、体の一部(頭・おしりなど)に触れても当たる)
                List<LivingEntity> hits = EmpressBulblaxEntity.hitsIn(this.level(),
                        LivingEntity.class,
                        this.getBoundingBox().inflate(0.1D),
                        m -> this.isThrowOrChargeTarget(m)
                );
                if (!hits.isEmpty()) {
                    hitMonster = hits.get(0);
                }
            }

            if (hitMonster != null) {
                // ウジンコ(♂・♀)に、頭の上から落ちて当たったら、一撃で倒す(地面の下にいるときは、当たらない)
                if (hitMonster instanceof SheargrubMaleEntity grub && !grub.isUntouchable() && this.isFallingOnto(grub)) {
                    this.stompSheargrub(grub);
                }
                // チャッピーの幼生も、頭の上から落ちて当たったら、ウジンコと同じように一撃で倒す
                if (BulborbLarvaEntity.isStompable(hitMonster) && this.wasFallingOnto(hitMonster)) {
                    this.stompOneHit(hitMonster);
                }
                this.onThrownHit(hitMonster);   // ★追加: 当たった瞬間の処理(岩だけが中身を持つ)
                this.thrown = false;
                this.setFollowing(false);
                this.getNavigation().stop();
                boolean latch = this.canLatch() && hitMonster.isAlive()
                        && !(hitMonster instanceof SheargrubMaleEntity buried && buried.isUntouchable())
                        // (ダマグモインフェルノは頭にだけくっつく。足に当たったら落ちる)
                        && !(hitMonster instanceof GroovyLongLegsEntity groovy && !groovy.hitsHead(this.getBoundingBox().inflate(0.1D)));
                if (latch) {
                    // 当たった敵にくっついて、攻撃する(岩ピクミン以外)
                    this.latchOnto(hitMonster);
                } else {
                    // 横の勢いを消して、その場に落ちるようにする(下向きの動きは残す)
                    this.setDeltaMovement(0.0D, Math.min(this.getDeltaMovement().y, 0.0D), 0.0D);
                    this.hurtMarked = true;
                }
                this.setTarget(hitMonster);
            } else if (this.thrownTicks >= 3 && this.onGround()) {
                this.thrown = false;
                this.setFollowing(false);
                this.getNavigation().stop();
                this.spawnLandingDust();
            } else if (this.thrownTicks > 200) {
                this.thrown = false;   // 10秒たっても着地しない場合は、目印だけ消す
            }
        }

        // 解散中に持ち主が近づいたら連れ歩きに戻す(パニック中は戻らない。ピクミンホイッスルで呼ぶ)
        // (アイテムを拾っている・運んでいる間も戻らない。運び終わったら、そのまま解散状態で、また拾いに行く)
        // (電気でしびれている間も戻らない。ピクミンホイッスルで呼ぶと治る。ユーザーの指定)
        // (ダマグモインフェルノのスプレーで興奮している間も戻らない。ユーザーの指定)
        // (整地でブロックを壊している間も戻らない。LevelingDigGoal)
        if (this.level().isClientSide || this.following || this.isPanicking() || this.getItemCarrier().isBusy() || this.isShocked()
                || this.isDancing() || this.levelingDigPos != null || this.isHomeBound()) {
            return;
        }

        Player owner = this.getOwner();
        if (owner == null || owner.isSpectator()) {
            return;
        }

        // 当たり判定の外側から1ブロック以内にいるか
        boolean near = this.getBoundingBox().inflate(AUTO_FOLLOW_RANGE)
                .intersects(owner.getBoundingBox());

        if (this.waitForOwnerToLeave) {
            boolean left = this.waitAfterDeliver
                    ? !this.getBoundingBox().inflate(DELIVER_LEAVE_RANGE).intersects(owner.getBoundingBox())
                    : !near;
            if (left) {
                this.waitForOwnerToLeave = false;   // 離れたので、次に近づいたら戻る
                this.waitAfterDeliver = false;
            }
            return;
        }

        if (near) {
            this.setFollowing(true);
            owner.displayClientMessage(PikminText.msg("pikmin_following",
                    PikminText.pikminName(this.getPikminColor())), true);
        }
    }

    // 右クリックの処理(解散・ペレットを使う)。持ち主のいないピクミンと、解散中のピクミンは、何も起きない
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        // 名札: マイクラの名札の処理で名前をつける(ここで解散などをしない)
        if (player.getItemInHand(hand).is(net.minecraft.world.item.Items.NAME_TAG)) {
            return InteractionResult.PASS;
        }

        // 持ち主のいないピクミンは、右クリックしても何も起きない
        if (this.ownerUUID == null) {
            return InteractionResult.PASS;
        }

        // 埋まっている: 持ち主が右クリックで引っこ抜く(ユーザーの指定)
        if (this.isBuried()) {
            if (!this.level().isClientSide) {
                if (this.ownerUUID.equals(player.getUUID())) {
                    this.popOutOfGround(player);
                    player.swing(hand, true);
                } else {
                    player.displayClientMessage(PikminText.msg("pikmin_not_yours"), true);
                }
            }
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }

        if (!this.level().isClientSide) {
            Component name = PikminText.pikminName(this.getPikminColor());

            // ペレットを持って、自分のピクミンを右クリック: オニヨンの中のピクミンが増える
            ItemStack held = player.getItemInHand(hand);

            // 拠点の杭を持って、自分のピクミンを右クリック: 住人にする / 住人・係なら外して連れ歩きに
            if (held.getItem() instanceof HomeStakeItem && player.getUUID().equals(this.ownerUUID)) {
                ResidentAssign.toggle(player, this);
                return InteractionResult.sidedSuccess(this.level().isClientSide);
            }

            // 畑・牧場・木こりの杭を持って、自分のピクミンを右クリック: 近くの畑・牧場・木こりの範囲の係にする(係ならやめる)
            if ((held.getItem() instanceof FarmStakeItem || held.getItem() instanceof PastureStakeItem
                    || held.getItem() instanceof LumberStakeItem)
                    && player.getUUID().equals(this.ownerUUID)) {
                WorkerAssign.toggle(player, this, held.getItem() instanceof FarmStakeItem ? WORK_FARM
                        : held.getItem() instanceof PastureStakeItem ? WORK_PASTURE : WORK_LUMBER);
                return InteractionResult.sidedSuccess(this.level().isClientSide);
            }

            // ゲキカラスプレーを持って、自分のピクミンを右クリック: 花になって、10秒間強くなる
            if (held.getItem() instanceof SpicySprayItem
                    && player.getUUID().equals(this.ownerUUID)
                    && player instanceof ServerPlayer sprayUser) {
                SpicySprayItem.apply(sprayUser, this, held);
                return InteractionResult.sidedSuccess(this.level().isClientSide);
            }
            // 大地のエキスを持って、自分のピクミンを右クリック: 近くのピクミンが花になる
            if (held.getItem() instanceof NectarItem
                    && player.getUUID().equals(this.ownerUUID)
                    && player instanceof ServerPlayer nectarUser) {
                NectarItem.apply(nectarUser, this, held);
                return InteractionResult.sidedSuccess(this.level().isClientSide);
            }

            if (held.getItem() instanceof PikminPelletItem pellet
                    && player.getUUID().equals(this.ownerUUID)) {
                this.usePellet(player, held, pellet);
                return InteractionResult.sidedSuccess(this.level().isClientSide);
            }

            // チャッピーの肉を持って、自分のピクミンを右クリック: オニヨンの中のピクミンが増える
            if ((held.is(Bulborbs.BULBORB_MEAT.get()) || held.is(Bulborbs.ORANGE_BULBORB_MEAT.get())
                    || held.is(Sheargrubs.SHEARGRUB_MEAT.get())
                    || held.is(Sheargrubs.SHEARGRUB_FEMALE_MEAT.get())
                    || held.is(Wollyhops.YELLOW_WOLLYHOP_MEAT.get())   // イモガエルの肉
                    || held.is(EmpressBulblaxes.EMPRESS_BULBLAX_CORPSE.get()))   // クイーンチャッピーの死骸も同じ
                    && player.getUUID().equals(this.ownerUUID)) {
                this.useMeat(player, held);
                return InteractionResult.sidedSuccess(this.level().isClientSide);
            }

            if (this.ownerUUID.equals(player.getUUID())) {
                // 素手で、連れ歩き中でない自分のピクミンを右クリック: なでる(ユーザーの指定)
                if (!this.following && held.isEmpty() && !this.isThrown() && !this.isLatched() && !this.isDowned()) {
                    this.pet(player);
                    return InteractionResult.sidedSuccess(this.level().isClientSide);
                }
                // ★変更: 連れ歩き中のときだけ反応する。解散中は何も起きない
                if (this.following) {
                    if (player.isShiftKeyDown()) {
                        // 連れ歩き → 解散(持ち主はそのまま)
                        this.setFollowing(false);
                        this.getNavigation().stop();
                        player.displayClientMessage(PikminText.msg("pikmin_dismissed", name), true);
                    } else {
                        player.displayClientMessage(PikminText.msg("pikmin_hint"), true);
                    }
                }
            } else {
                player.displayClientMessage(PikminText.msg("pikmin_not_yours"), true);
            }
        }
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    // ペレットを使う。近くのオニヨンの中の、このピクミンの色が増える(その色の合計が100匹まで)
    private void usePellet(Player player, ItemStack held, PikminPelletItem pellet) {
        if (!this.following) {
            player.displayClientMessage(PikminText.msg("pellet_need_following"), true);
            return;
        }
        if (!(this.level() instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        PikminColor color = this.getPikminColor();

        // ヒカリピクミンは、ヒカリペレットだけ。ヒカリペレットは、ヒカリピクミンだけ
        boolean glowPikmin = color == PikminColor.GLOW;
        boolean glowPellet = pellet.getColor() == PikminColor.GLOW;
        if (glowPikmin && !glowPellet) {
            player.displayClientMessage(PikminText.msg("glow_pellet_only"), true);
            return;
        }
        if (!glowPikmin && glowPellet) {
            player.displayClientMessage(PikminText.msg("glow_pellet_wrong"), true);
            return;
        }

        BlockPos onionPos = this.findOnionNearby(color);
        if (onionPos == null) {
            player.displayClientMessage(glowPikmin
                    ? PikminText.msg("no_lumiknoll")
                    : PikminText.msg("no_onion", PikminText.colorName(color)), true);
            return;
        }

        // ヒカリペレットは3匹。ほかは、ペレットの大きさ(1・5・10)と、色が同じかで決まる(PelletSize で変えられる)
        int amount = glowPikmin ? 3 : pellet.getSize().getAmount(pellet.getColor() == color);

        // ★変更: この色の「オニヨンの中 + 外にいる数」が、100匹を超えないようにする
        OnionStorage storage = OnionStorage.get(serverLevel);
        int population = storage.getCount(player.getUUID(), color)
                + OnionActions.countFollowingByColor(serverPlayer).getOrDefault(color, 0);
        int room = OnionStorage.MAX_PER_COLOR - population;
        if (room <= 0) {
            // いっぱいのときは、ペレットを消費しない
            player.displayClientMessage(PikminText.msg("pellet_max",
                    PikminText.colorName(color), OnionStorage.MAX_PER_COLOR), true);
            return;
        }
        amount = Math.min(amount, room);

        int added = this.multiply(serverLevel, serverPlayer, onionPos, color, amount);
        if (added <= 0) {
            player.displayClientMessage(PikminText.msg("pellet_full",
                    PikminText.colorName(color)), true);
            return;
        }

        if (!player.getAbilities().instabuild) {
            held.shrink(1);
        }
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                MultiplySounds.PIKMIN_MULTIPLY.get(),
                net.minecraft.sounds.SoundSource.NEUTRAL, 1.0F, 1.0F);
        // ペレットを使ったとき、手を振る(種を植えるときと同じ動き)
        player.swing(InteractionHand.MAIN_HAND, true);
        player.displayClientMessage(PikminText.msg(this.lastSprouts > 0 ? "pellet_sprouted" : "pellet_added",
                PikminText.colorName(color), added, PikminText.colorName(color),
                population + added, OnionStorage.MAX_PER_COLOR), true);
    }

    // チャッピーの肉(テンテンチャッピーの肉も)を1個使ったとき、増えるピクミンの数(肉の説明文にもこの数が出る、MultiplyMeatItem)
    public static final int MEAT_AMOUNT = 1;   // ユーザーの指定(前は2)

    // ウジンコの肉を1個使ったとき、増えるピクミンの数
    public static final int SHEARGRUB_MEAT_AMOUNT = 1;

    // ウジンコ♀の肉を1個使ったとき、増えるピクミンの数
    public static final int SHEARGRUB_FEMALE_MEAT_AMOUNT = 1;

    // イモガエルの肉を1個使ったとき、増えるピクミンの数(説明文にもこの数が出る)
    public static final int WOLLYHOP_MEAT_AMOUNT = 1;

    // クイーンチャッピーの死骸を1個使ったとき、増えるピクミンの数(説明文にもこの数が出る)
    public static final int CORPSE_AMOUNT = 1;

    // チャッピーの肉を使う。近くのオニヨンの中の、このピクミンの色が増える(ヒカリピクミンには使えない)
    private void useMeat(Player player, ItemStack held) {
        if (!this.following) {
            player.displayClientMessage(PikminText.msg("pellet_need_following"), true);
            return;
        }
        if (!(this.level() instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        PikminColor color = this.getPikminColor();
        if (color == PikminColor.GLOW) {
            player.displayClientMessage(PikminText.msg("glow_pellet_only"), true);
            return;
        }
        BlockPos onionPos = this.findOnionNearby(color);
        if (onionPos == null) {
            player.displayClientMessage(PikminText.msg("no_onion", PikminText.colorName(color)), true);
            return;
        }

        OnionStorage storage = OnionStorage.get(serverLevel);
        int population = storage.getCount(player.getUUID(), color)
                + OnionActions.countFollowingByColor(serverPlayer).getOrDefault(color, 0);
        int room = OnionStorage.MAX_PER_COLOR - population;
        if (room <= 0) {
            player.displayClientMessage(PikminText.msg("pellet_max",
                    PikminText.colorName(color), OnionStorage.MAX_PER_COLOR), true);
            return;
        }

        int amount = held.is(Sheargrubs.SHEARGRUB_MEAT.get()) ? SHEARGRUB_MEAT_AMOUNT
                : held.is(Sheargrubs.SHEARGRUB_FEMALE_MEAT.get()) ? SHEARGRUB_FEMALE_MEAT_AMOUNT
                : held.is(Wollyhops.YELLOW_WOLLYHOP_MEAT.get()) ? WOLLYHOP_MEAT_AMOUNT
                : held.is(EmpressBulblaxes.EMPRESS_BULBLAX_CORPSE.get()) ? CORPSE_AMOUNT
                : MEAT_AMOUNT;
        int added = this.multiply(serverLevel, serverPlayer, onionPos, color, Math.min(amount, room));
        if (added <= 0) {
            player.displayClientMessage(PikminText.msg("pellet_full",
                    PikminText.colorName(color)), true);
            return;
        }

        if (!player.getAbilities().instabuild) {
            held.shrink(1);
        }
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                MultiplySounds.PIKMIN_MULTIPLY.get(),
                net.minecraft.sounds.SoundSource.NEUTRAL, 1.0F, 1.0F);
        player.swing(InteractionHand.MAIN_HAND, true);
        player.displayClientMessage(PikminText.msg(this.lastSprouts > 0 ? "pellet_sprouted" : "pellet_added",
                PikminText.colorName(color), added, PikminText.colorName(color),
                population + added, OnionStorage.MAX_PER_COLOR), true);
    }

    // 増やす(ユーザーの指定): 連れ歩きの上限までの空きの数だけ、芽がオニヨンから吹き出して地面に埋まる(PikminSprouts)。
    // あまりは今までどおりオニヨンの中へ。増えた数(芽 + オニヨンに入った数)を返す
    private int lastSprouts;   // いま吹き出した芽の数(メッセージを変えるため)

    private int multiply(ServerLevel level, ServerPlayer player, BlockPos onionPos, PikminColor color, int amount) {
        int followRoom = OnionActions.followLimit(player) - OnionActions.countFollowing(player);
        int sprouts = Mth.clamp(followRoom, 0, amount);
        if (color == PikminColor.GLOW) {
            // ヒカリピクミンは芽にならず、ヒカリヅカから出したときと同じように出てくる(ユーザーの指定)。
            // いったん中に入れて、出す分を取り出し画面と同じ順番待ちの列へ(日光が当たっていれば中に入れたまま)
            OnionStorage storage = OnionStorage.get(level);
            int added = storage.addPikmin(player.getUUID(), color, amount);
            if (sprouts > 0 && !GlowPikminEntity.isSunlit(level, onionPos.above())) {
                int removed = storage.removePikmin(player.getUUID(), color, Math.min(sprouts, added));
                OnionSpawnQueue.enqueue(player, level, onionPos, color, removed);
            }
            this.lastSprouts = 0;
            return added;
        }
        // 芽が落ちられる場所がないときなどは、吹き出せなかった分もオニヨンの中へ
        int launched = PikminSprouts.launch(level, player, onionPos, color, sprouts);
        int stored = amount - launched > 0 ? OnionStorage.get(level).addPikmin(player.getUUID(), color, amount - launched) : 0;
        this.lastSprouts = launched;
        return launched + stored;
    }

    // ★追加: 近く(10ブロック以内)に、指定した色が使えるオニヨンがあれば、その位置(なければ null)
    @Nullable
    private BlockPos findOnionNearby(PikminColor color) {
        BlockPos center = this.blockPosition();
        int r = ONION_SEARCH_RANGE;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-r, -r, -r), center.offset(r, r, r))) {
            if (pos.distSqr(center) > (double) (r * r)) {
                continue;
            }
            // ヒカリは、オニヨンではなく、ヒカリヅカを探す
            if (color == PikminColor.GLOW) {
                if (this.level().getBlockState(pos).is(PikminOnions.LUMIKNOLL.get())) {
                    return pos.immutable();
                }
                continue;
            }
            if (this.level().getBlockState(pos).is(PikminOnions.ONION.get())) {
                BlockEntity be = this.level().getBlockEntity(pos);
                if (be instanceof OnionBlockEntity onion && onion.hasColor(color)) {
                    return pos.immutable();
                }
            }
        }
        return null;
    }

    // アニメーション名は、色ごとの getAnimationPrefix() で決まる(標準は、全色で赤のものを共有)
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        String prefix = "animation." + this.getAnimationPrefix() + ".";
        RawAnimation walk = RawAnimation.begin().thenLoop(prefix + "walk");
        RawAnimation idle = RawAnimation.begin().thenLoop(prefix + "idle");
        RawAnimation attack = RawAnimation.begin().thenPlay(prefix + "attack");   // 攻撃は1回だけ再生
        RawAnimation swim = RawAnimation.begin().thenLoop(prefix + "swim");       // isSwimAnimActive の色だけ使う

        controllers.add(new AnimationController<>(this, "move_controller", 5, state -> {
            if (this.isSpecialAnimActive()) {
                return PlayState.STOP;
            }
            if (this.isSwimAnimActive()) {
                state.setAnimation(swim);   // 水の中: 泳ぐ(浮かんでいる間も)
                return PlayState.CONTINUE;
            }
            if (state.isMoving() && !this.isLatched()) {   // くっついている間は、敵といっしょに動いても歩かない
                state.setAnimation(walk);
            } else {
                state.setAnimation(idle);
            }
            return PlayState.CONTINUE;
        }));

        // 攻撃専用のコントローラー(合図 "attack" が来たときだけ再生)
        controllers.add(new AnimationController<>(this, "attack_controller", 2, state -> PlayState.STOP)
                .triggerableAnim("attack", attack));

        // 羽専用のコントローラー(羽ピクミンだけ。ずっと羽ばたく)
        if (this.hasWings()) {
            RawAnimation flap = RawAnimation.begin().thenLoop(prefix + "flap");
            controllers.add(new AnimationController<>(this, "wing", 0, state -> {
                // 倒れている間・寝ている間は、羽ばたきも止める
                if (this.isDowned() || this.isOnGroundPose()) {
                    return PlayState.STOP;
                }
                return state.setAndContinue(flap);
            }));
        }
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    // 水の中で水面に浮かぶGoal。色によっては、浮かばない(潜る)ようにできる
    private static class PikminFloatGoal extends FloatGoal {
        private final PikminEntity pikmin;

        public PikminFloatGoal(PikminEntity pikmin) {
            super(pikmin);
            this.pikmin = pikmin;
        }

        @Override
        public boolean canUse() {
            return this.pikmin.shouldFloatAtSurface() && super.canUse();
        }
    }

    // パニック中に、あたりを走り回るGoal(いちばん優先。戦う・ついていく動きより先)
    private static class PanicRunGoal extends Goal {
        private final PikminEntity pikmin;
        private int repathTimer;

        public PanicRunGoal(PikminEntity pikmin) {
            this.pikmin = pikmin;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return this.pikmin.isPanicking() && !this.pikmin.isPassenger();
        }

        @Override
        public void start() {
            this.repathTimer = 0;
        }

        @Override
        public void stop() {
            this.pikmin.getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            if (--this.repathTimer > 0 && !this.pikmin.getNavigation().isDone()) {
                return;
            }
            this.repathTimer = PANIC_REPATH_TICKS;
            Vec3 to = LandRandomPos.getPos(this.pikmin, PANIC_RANGE_XZ, PANIC_RANGE_Y);
            if (to != null) {
                this.pikmin.getNavigation().moveTo(to.x, to.y, to.z, PANIC_SPEED);
            }
        }
    }

    // 持ち主がいないときだけ、ふらふら歩くGoal
    private static class WildStrollGoal extends WaterAvoidingRandomStrollGoal {
        private final PikminEntity pikmin;

        public WildStrollGoal(PikminEntity pikmin, double speedModifier) {
            super(pikmin, speedModifier);
            this.pikmin = pikmin;
        }

        @Override
        public boolean canUse() {
            if (this.pikmin.getOwnerUUID() != null) {
                return false;
            }
            return super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            if (this.pikmin.getOwnerUUID() != null) {
                return false;
            }
            return super.canContinueToUse();
        }
    }

    // 解散中だけ、近くの敵対モブをターゲットにするGoal
    private static class DismissedTargetGoal extends NearestAttackableTargetGoal<LivingEntity> {
        private final PikminEntity pikmin;

        public DismissedTargetGoal(PikminEntity pikmin) {
            // 引数: 自分, 対象の種類, 探す間隔(tick), 見える相手だけか, 道が通じる相手だけか, 追加条件
            // (ふつうの敵と、持ち主の「ピクミンの設定」が on なら中立mob も。PikminSettings.isAttackTarget)
            // (壊す壁・電気の壁・火や毒の穴もねらう。得意でない色も、自分からねらう(ユーザーの指定)。
            //  壊せない壁は、はじかれる音が鳴る。電気の壁ではしびれ、火の穴では燃え、毒の穴では毒になる)
            super(pikmin, LivingEntity.class, 10, true, false, target -> PikminSettings.isAttackTarget(pikmin, target)
                    || (target instanceof PikminObstacle obstacle && obstacle.isAlive()));
            this.pikmin = pikmin;
            this.enemyConditions = TargetingConditions.forCombat().range(this.getFollowDistance())
                    .selector(target -> PikminSettings.isAttackTarget(pikmin, target));
        }

        // 敵だけをさがす条件(壁より、近くの敵を先にねらうため)
        private final TargetingConditions enemyConditions;

        // いちばん近い相手をさがす。壁になったときは、近くに敵がいれば敵を先にする
        @Override
        protected void findTarget() {
            super.findTarget();
            if (this.target instanceof PikminObstacle) {
                LivingEntity enemy = this.mob.level().getNearestEntity(
                        this.mob.level().getEntitiesOfClass(LivingEntity.class,
                                this.getTargetSearchArea(this.getFollowDistance()), e -> true),
                        this.enemyConditions, this.mob, this.mob.getX(), this.mob.getEyeY(), this.mob.getZ());
                if (enemy != null) {
                    this.target = enemy;
                }
            }
        }

        @Override
        public boolean canUse() {
            // アイテムを拾っている間(向かう・運ぶ)は、敵をねらわない
            // 係は、敵をねらわない(ユーザーの指定)
            if (!(this.pikmin.isDismissed() && !this.pikmin.isWorker() && !this.pikmin.getItemCarrier().isBusy()
                    && super.canUse())) {
                return false;
            }
            // 住人は、拠点(+HomeBase.GUARD_MARGIN)に入ってきた敵だけ(遠くまで追いかけない。ユーザーの指定)
            if (this.pikmin.isResident() && !HomeLifeGoals.inGuardArea(this.pikmin, this.target)) {
                this.target = null;
                return false;
            }
            return true;
        }

        @Override
        public boolean canContinueToUse() {
            return this.pikmin.isDismissed() && !this.pikmin.isWorker() && !this.pikmin.getItemCarrier().isBusy()
                    && (!this.pikmin.isResident() || HomeLifeGoals.inGuardArea(this.pikmin, this.pikmin.getTarget()))
                    && super.canContinueToUse();
        }

        // 敵を探す範囲(ブロック)
        @Override
        protected double getFollowDistance() {
            return 10.0D;
        }
    }

    // 解散中だけ、ターゲットに近づいて殴るGoal
    private static class DismissedAttackGoal extends Goal {
        // 攻撃間隔(tick)。20tick = 1秒
        private static final int ATTACK_INTERVAL = 20;

        private final PikminEntity pikmin;
        private final double speedModifier;
        private int attackCooldown;
        private int recalcTimer;

        public DismissedAttackGoal(PikminEntity pikmin, double speedModifier) {
            this.pikmin = pikmin;
            this.speedModifier = speedModifier;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (!this.pikmin.isDismissed() || this.pikmin.usesCustomAttack()) {
                return false;
            }
            LivingEntity target = this.pikmin.getTarget();
            return target != null && target.isAlive();
        }

        @Override
        public boolean canContinueToUse() {
            if (!this.pikmin.isDismissed() || this.pikmin.usesCustomAttack()) {
                return false;
            }
            LivingEntity target = this.pikmin.getTarget();
            return target != null && target.isAlive();
        }

        @Override
        public void start() {
            this.attackCooldown = 0;
            this.recalcTimer = 0;
            this.pikmin.setAggressive(true);
        }

        @Override
        public void stop() {
            this.pikmin.setAggressive(false);
            this.pikmin.getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity target = this.pikmin.getTarget();
            if (target == null) {
                return;
            }

            this.pikmin.getLookControl().setLookAt(target, 30.0F, 30.0F);

            // (ダマグモインフェルノは、頭の下には当たり判定がないので、いちばん近い足先へ向かう)
            Vec3 foot = target instanceof GroovyLongLegsEntity groovy ? groovy.nearestFoot(this.pikmin.position()) : null;

            // 止まっている(道が終わっている)ときは、すぐ道探しをやり直す
            if (--this.recalcTimer <= 0 || this.pikmin.getNavigation().isDone()) {
                this.recalcTimer = 4 + this.pikmin.getRandom().nextInt(7);
                if (foot != null) {
                    this.pikmin.getNavigation().moveTo(foot.x, foot.y, foot.z, this.speedModifier);
                } else {
                    this.pikmin.getNavigation().moveTo(target, this.speedModifier);
                }
            }

            if (this.attackCooldown > 0) {
                this.attackCooldown--;
            }

            // 殴れる距離: 体の当たり判定どうしが、横0.9・縦0.5ブロック以内なら殴れる
            // (クイーンチャッピーは、体の一部(頭・おしりなど)も殴れる)
            boolean inReach = EmpressBulblaxEntity.touches(target,
                    this.pikmin.getBoundingBox().inflate(0.9D, 0.5D, 0.9D));

            // ★追加: 道探しが終わっているのに、まだ殴れる距離に届かないときは、
            //        敵の方へ直接歩く(近くにいるときだけ)
            Vec3 goal = foot != null ? foot : target.position();
            if (!inReach
                    && this.pikmin.getNavigation().isDone()
                    && this.pikmin.distanceToSqr(goal) <= 16.0D) {
                this.pikmin.getMoveControl().setWantedPosition(
                        goal.x, goal.y, goal.z, this.speedModifier);
            }

            if (this.attackCooldown <= 0 && inReach) {
                this.attackCooldown = ATTACK_INTERVAL;
                this.pikmin.triggerAnim("attack_controller", "attack");
                this.pikmin.swing(InteractionHand.MAIN_HAND);
                this.pikmin.doHurtTarget(target);
            }
        }
    }

    // 遠くに行っても、消えない(オッチンと同じ)。
    // マイクラの決まりのままだと、プレイヤーから32ブロックより遠くで しばらくたつと ときどき消え、
    // 128ブロックより遠いとすぐ消えていた(整地・木こり・拠点の住人が、いつの間にかいなくなっていた)
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    // オッチンに乗っている間と、敵にくっついている間は、壁に近づいても、窒息・圧死しない
    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        // 埋まっている間は、攻撃を受けない(奈落・/kill などはのぞく)
        if (this.isBuried() && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return true;
        }
        if ((this.getVehicle() instanceof OatchiEntity || this.isLatched())
                && (source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.CRAMMING))) {
            return true;
        }
        // 仕切弁ボックスで移った直後・オッチンから降りた直後などは、圧死・窒息しない
        if (this.crowdProtectTicks > 0 && (source.is(DamageTypes.CRAMMING) || source.is(DamageTypes.IN_WALL))) {
            return true;
        }
        // 係(畑・牧場・木こり)は、押し合いで死なない(大勢の木こりが木のまわりに集まり、入り直すと何匹か圧死していた)
        if (this.isHomeBound() && source.is(DamageTypes.CRAMMING)) {
            return true;
        }
        // 状態異常(燃えている・毒・ウィザー)の、時間ごとのダメージは受けない(ユーザーの指定。かわりにパニックになり、
        // PANIC_DEATH_TICKS のうちにピクミンホイッスルで呼ばないと死ぬ)
        if (source.is(DamageTypes.ON_FIRE) || source.is(DamageTypes.WITHER)
                || (source.is(DamageTypes.MAGIC) && this.hasEffect(MobEffects.POISON))) {
            return true;
        }
        return super.isInvulnerableTo(source);
    }

    // マイクラの普通の死亡音は鳴らさない(色ごとの死亡の声を、下の die で鳴らす)
    @Override
    protected net.minecraft.sounds.SoundEvent getDeathSound() {
        return null;
    }

    // 死んだとき、色ごとの死亡の声を出して、色に応じた魂を出す
    @Override
    public void die(DamageSource source) {
        if (!this.level().isClientSide) {
            this.getItemCarrier().dropAll();   // 運んでいたアイテムを、その場に落とす
        }
        super.die(source);
        if (!this.level().isClientSide && this.hasCustomName() && this.getCustomName() != null) {
            // 名前のついた「なかま」が倒れたら、持ち主に知らせる
            Player owner = this.getOwner();
            if (owner != null) {
                owner.sendSystemMessage(PikminText.msg("named_died", this.getCustomName(), PikminText.pikminName(this.getPikminColor())));
            }
        }
        if (!this.level().isClientSide) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    PikminSounds.DEATH.get(this.getPikminColor()).get(),
                    net.minecraft.sounds.SoundSource.NEUTRAL, 1.0F, 1.0F);
        }
        if (this.level() instanceof ServerLevel serverLevel) {
            PikminSoulEntity.spawn(serverLevel,
                    this.getX(), this.getY() + 0.2D, this.getZ(),
                    this.getPikminColor().getOnionRgb());
        }
    }
}