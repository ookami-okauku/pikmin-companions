package com.pikmin.companions;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.BlockPathTypes;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.tags.FluidTags;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import com.pikmin.companions.client.ClientJump;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.pathfinder.BlockPathTypes;

// オッチン: 宇宙犬。連れ歩き・解散があり、解散中は近くの敵にかみつく。泳ぎが得意で、少しずつ回復する
public class OatchiEntity extends PathfinderMob implements GeoEntity, ItemCollector {

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    // ---- ステータス ----
    private static final double MAX_HEALTH = 40.0D;       // 体力(ハート20個)
    private static final double MOVE_SPEED = 0.3D;        // 歩く速さ
    private static final double ATTACK_DAMAGE = 4.0D;     // かみつきのダメージ(ハート2個)

    // ---- 音(OatchiSounds)。大きさは 1.0 が普通、高さは 1.0 が元の高さ ----
    private static final float BARK_VOLUME = 0.7F;        // 鳴き声(仲間になる・指示)
    private static final float ORDER_ATTACK_PITCH = 0.9F; // 攻撃を指示したときの、鳴き声の高さ(少し低め)
    private static final float ORDER_MOVE_PITCH = 1.1F;   // 移動を指示したときの、鳴き声の高さ(少し高め)
    private static final float BITE_VOLUME = 1.0F;        // かみつき
    private static final float BITE_BARK_VOLUME = 0.8F;   // かみつくときの「ワンッ!」
    private static final float BITE_BARK_PITCH = 0.95F;   // かみつくときの「ワンッ!」の高さ(少し低めで力強く)
    private static final float RUSH_VOLUME = 0.9F;        // 突進を始める
    private static final float REBOUND_VOLUME = 0.9F;     // はね返る
    private static final float VOICE_VOLUME = 0.7F;       // ダメージ・倒される・ときどき鳴く
    private static final float STEP_VOLUME = 0.3F;        // 足音
    private static final float IMPACT_VOLUME = 1.0F;      // ためた突進で、ウジンコ♂を倒したときの、ぶつかる音
    private static final int PANT_INTERVAL = 240;         // ときどき鳴く間隔の目安(tick。240tick = 12秒)

    // ---- 回復 ----
    private static final int REGEN_INTERVAL = 40;         // 回復する間隔(tick。40tick = 2秒)
    private static final float REGEN_AMOUNT = 1.0F;       // 1回の回復量(ハート半分)
    private static final int REGEN_DELAY_AFTER_HURT = 100; // ダメージを受けてから、回復しない時間(5秒)

    // ---- 行動 ----
    private static final double ENEMY_RANGE = 12.0D;      // 解散中に、敵を探す範囲(ブロック)
    private static final double TELEPORT_DISTANCE = 20.0D; // 連れ歩き中、これ以上離れたら、ワープする

    // この速さ(ブロック/tick)より速く動いているときは、走るアニメーションにする
    private static final double RUN_ANIM_SPEED = 0.2D;

    // ---- アイテム拾い(ピクミンと同じ ItemCarrier。ユーザーの指定) ----
    // 解散中で敵がいないとき、まわりの落ちているアイテムを口にくわえて、持ち主のところまで運ぶ
    // ★1回に運べる量(スタックの数)
    public static final int CARRY_STACKS = ItemCarrier.PURPLE_STACKS;   // 紫ピクミンと同じ(ユーザーの指定)
    // (registerGoals が、この下の初期化より先に呼ばれるので、初期化はしないで getItemCarrier で作る)
    private ItemCarrier itemCarrier;
    // くわえているアイテム(1つめの山を1個ぶん。画面側で、口の位置に描く)
    private static final EntityDataAccessor<net.minecraft.world.item.ItemStack> CARRIED_ITEM =
            SynchedEntityData.defineId(OatchiEntity.class, EntityDataSerializers.ITEM_STACK);

    @Override
    public ItemCarrier getItemCarrier() {
        if (this.itemCarrier == null) {
            this.itemCarrier = new ItemCarrier(this);
        }
        return this.itemCarrier;
    }

    // くわえているアイテム(画面側でも使える。なければ空)
    public net.minecraft.world.item.ItemStack getCarriedDisplay() {
        return this.entityData.get(CARRIED_ITEM);
    }

    @Override
    public void setCarriedDisplay(net.minecraft.world.item.ItemStack stack) {
        this.entityData.set(CARRIED_ITEM, stack);
    }

    // 拾い・運びを続けられる状態か(解散中で、指示の移動・ねらい・乗る・突進をしていない)
    // 運んでいる間と、ピクミンハンドで拾う指示をされたとき(orderFetch)は、連れ歩き状態に変わっても、
    // 落とさずに最後まで持ち主へ運ぶ(ユーザーの指定。ピクミンホイッスルで呼んだときは onWhistle が落とさせる)
    @Override
    public boolean canCollectItems() {
        if (this.getItemCarrier().isOrdered() || this.getItemCarrier().isCarrying()) {
            return this.ownerUUID != null && !this.isVehicle() && !this.isRushing() && this.orderPos == null
                    && !this.isAiming() && !this.isPassenger();
        }
        return this.isDismissed() && this.orderPos == null && !this.isAiming() && !this.isPassenger();
    }

    // 指示されたアイテムを拾った: 連れ歩き状態に戻って、くわえたまま持ち主のところへ(ユーザーの指定)
    @Override
    public void afterPickUp() {
        this.setFollowing(true);
    }

    // まだ何も持たずに、アイテムへ向かっている最中か
    private boolean isHeadingToItem() {
        return this.getItemCarrier().isHeadingToItem();
    }

    // ピクミンハンドで、拾う指示をしたか(拾えずに終わったら、連れ歩き状態に戻すため)
    private boolean fetchOrdered = false;

    // 拾う指示: 解散状態になって、そのアイテムを拾いに行く。拾ったら、連れ歩き状態でくわえたまま戻る
    private void orderFetch(ItemEntity item) {
        this.setFollowing(false);
        this.stopAim();
        this.orderPos = null;
        this.returnAfterMove = false;
        this.returnAfterFight = false;
        this.setTarget(null);
        this.getNavigation().stop();
        this.getItemCarrier().orderFetch(item);
        this.fetchOrdered = true;
    }

    // 毎tick(サーバー側): 拾う指示が、拾えずに終わった(ほかの人が拾った・たどり着けない)ら、連れ歩き状態に戻る
    private void tickFetchOrder() {
        if (!this.fetchOrdered || this.getItemCarrier().isOrdered()) {
            return;
        }
        this.fetchOrdered = false;
        if (this.isDismissed() && this.getTarget() == null) {
            this.setFollowing(true);
        }
    }

    @Override
    public int getCarryStacks() {
        return CARRY_STACKS;
    }

    // 渡したあとは、解散のまま(また拾いに行く)
    @Override
    public void afterDeliver() {
    }

    // ---- 突進 ----

    // jump のアニメーションを流す(サーバーから、まわりのプレイヤー全員に伝わる)
    public void playJumpAnim() {
        this.triggerAnim("action", "jump");
    }

    public boolean isRushing() {
        return this.entityData.get(DATA_RUSHING);
    }

    // 乗っているオッチン(自分のもの)。サーバー側で使う
    @Nullable
    public static OatchiEntity getRidden(Player player) {
        return player.getVehicle() instanceof OatchiEntity o && o.isOwnedBy(player) ? o : null;
    }

    // 笛・ハンドの対象になるオッチン: 乗っているもの。乗っていなければ、近くの連れ歩き中のもの
    public static List<OatchiEntity> findTargets(Player player) {
        OatchiEntity ridden = getRidden(player);
        if (ridden != null) {
            return List.of(ridden);
        }
        return player.level().getEntitiesOfClass(
                OatchiEntity.class,
                player.getBoundingBox().inflate(RUSH_CALL_RANGE),
                o -> o.isAlive() && o.isOwnedBy(player) && o.isFollowing() && !o.isRushing()
                        && o.distanceToSqr(player) <= RUSH_CALL_RANGE * RUSH_CALL_RANGE);
    }

    // 2秒ためて離した: ダメージ・はね返りありの突進(メッセージを返す)
    public static Component chargedRush(ServerPlayer player) {
        List<OatchiEntity> list = findTargets(player);
        if (list.isEmpty()) {
            return PikminText.msg("oatchi_rush_none");
        }
        boolean started = false;
        int cooling = Integer.MAX_VALUE;
        LivingEntity lockTarget = null;
        for (OatchiEntity o : list) {
            if (o.getRushCooldown() > 0) {
                cooling = Math.min(cooling, o.getRushCooldown());   // クールタイム中は、突進しない
                continue;
            }
            o.startRush(player.getYRot(), true);
            // ロックオンレンズ: 乗っていないオッチンは、レティクルの近くの敵を追いかけて突進する(ユーザーの指定)
            if (!o.isVehicle() && LockOnLensItem.hasLens(player)) {
                if (lockTarget == null) {
                    lockTarget = LockOnLensItem.findTarget(player);
                }
                o.rushTarget = lockTarget;
            }
            started = true;
        }
        if (!started) {
            return PikminText.msg("oatchi_rush_cooldown", (cooling + 19) / 20);
        }
        return PikminText.msg("oatchi_rush");
    }

    // ためずに吹いた(乗っていないときだけ): ダメージなしで、一定の距離を走る
    public static Component plainMove(ServerPlayer player) {
        List<OatchiEntity> list = findTargets(player);
        if (list.isEmpty()) {
            return PikminText.msg("oatchi_move_none");
        }
        for (OatchiEntity o : list) {
            o.startRush(player.getYRot(), false);
        }
        return PikminText.msg("oatchi_run");
    }

    // 乗って突進しているときの、キャンセル
    public static Component cancelRush(ServerPlayer player) {
        OatchiEntity ridden = getRidden(player);
        if (ridden != null && ridden.isRushing()) {
            ridden.endRush(false);
            return PikminText.msg("oatchi_rush_cancel");
        }
        return PikminText.msg("oatchi_rush_not");
    }

    private void startRush(float yaw, boolean charged) {
        if (this.isRushing() || !this.isAlive()) {
            return;
        }
        boolean ridden = this.getFirstPassenger() instanceof Player;
        this.rushYaw = yaw;
        this.rushTarget = null;
        this.rushCharged = charged;
        // 走り終わったあと、連れ歩き状態に戻る(ためた突進は、敵がいなければ)
        this.returnAfterRush = !ridden;
        this.afterRushTicks = 0;
        if (!charged) {
            this.rushTicks = RUSH_TICKS_MOVE;
        } else {
            this.rushTicks = ridden ? RUSH_TICKS_RIDDEN : RUSH_TICKS_CHARGED_FREE;
        }
        this.rushElapsed = 0;
        this.rushLastX = this.getX();
        this.rushLastZ = this.getZ();
        this.rushStallTicks = 0;
        this.entityData.set(DATA_AIMING, false);
        this.entityData.set(DATA_FACE_YAW, yaw);
        this.entityData.set(DATA_RUSHING, true);
        this.playSound(OatchiSounds.RUSH.get(), RUSH_VOLUME, 1.0F);
        this.getNavigation().stop();
        this.setTarget(null);
        if (!ridden) {
            this.setFollowing(false);   // ピクミンと同じで、走り出したら、解散状態になる
        }
    }

    // 仕切弁ボックスで、持ち主といっしょに行くか(連れ歩き中か、突進中・突進のすぐあと)
    public boolean goesWithOwnerThroughBox() {
        return this.following || this.isRushing() || this.returnAfterRush;
    }

    // 窒息のダメージを受けない残り時間(tick)。仕切弁ボックスで移った直後に使う
    private int wallProtectTicks = 0;

    // しばらく、窒息のダメージを受けないようにする
    public void protectFromWalls(int ticks) {
        this.wallProtectTicks = Math.max(this.wallProtectTicks, ticks);
    }

    // 仕切弁ボックスで移る直前: 突進をやめて、お尻のピクミンを降ろし、連れ歩き状態にする
    public void prepareForBoxTravel() {
        this.endRush(false);
        this.returnAfterRush = false;
        this.afterRushTicks = 0;
        this.releasePikmin(true);
        this.boarding.clear();
        if (!this.following) {
            this.setFollowing(true);
        }
    }

    // 突進を終える(rebound が true なら、後ろにはね返る)
    private void endRush(boolean rebound) {
        if (!this.isRushing()) {
            return;
        }
        this.entityData.set(DATA_RUSHING, false);
        this.rushTicks = 0;
        this.rushTarget = null;
        if (this.rushCharged) {
            this.entityData.set(DATA_RUSH_COOLDOWN, RUSH_COOLDOWN_TICKS);   // ためた突進が終わった: クールタイム開始
        }
        if (rebound) {
            Vec3 fwd = Vec3.directionFromRotation(0.0F, this.rushYaw);
            this.setDeltaMovement(-fwd.x * REBOUND_POWER, 0.4D, -fwd.z * REBOUND_POWER);
            this.hurtMarked = true;   // 勢いを、画面側にも伝える
            this.triggerAnim("action", "rebound");
            this.playSound(OatchiSounds.REBOUND.get(), REBOUND_VOLUME, 1.0F);
        }
    }

    // 毎tick(サーバー側): 突進中の、あたり判定・終わり
    private void tickRush() {
        if (!this.isRushing()) {
            return;
        }
        this.rushElapsed++;
        if (--this.rushTicks <= 0) {
            this.endRush(false);
            return;
        }

        // 乗っているときは、プレイヤーの向きに合わせて、曲がれる
        boolean ridden = false;
        if (this.getFirstPassenger() instanceof Player rider) {
            this.rushYaw = rider.getYRot();
            this.rushTarget = null;
            ridden = true;
        }
        // ロックオンした敵へ、毎tick向きを合わせる(追いかける)
        LivingEntity locked = this.rushTarget;
        if (locked != null) {
            if (!locked.isAlive() || locked.level() != this.level()
                    || this.distanceToSqr(locked) > RUSH_LOCK_GIVE_UP * RUSH_LOCK_GIVE_UP) {
                this.rushTarget = null;
            } else {
                double tx = locked.getX() - this.getX();
                double tz = locked.getZ() - this.getZ();
                if (tx * tx + tz * tz > 1.0E-4D) {
                    this.rushYaw = (float) (Math.atan2(-tx, tz) * (180.0D / Math.PI));
                    this.entityData.set(DATA_FACE_YAW, this.rushYaw);
                }
                // 真ん中まで来ても当たらなかった(体の一部だけに当たる敵など): 突進をやめて、その敵と戦う
                if (tx * tx + tz * tz < 0.36D) {
                    this.endRush(false);
                    this.setTarget(locked);
                    return;
                }
            }
        }

        // 前のtickから、どれだけ進んだか
        double dx = this.getX() - this.rushLastX;
        double dz = this.getZ() - this.rushLastZ;
        double moved = Math.sqrt(dx * dx + dz * dz);
        this.rushLastX = this.getX();
        this.rushLastZ = this.getZ();

        // 壁に止められたか(乗っているときは、5tick続けて進めなかったかで判断。乗っていないときは、ぶつかったかで判断)
        if (ridden) {
            this.rushStallTicks = (this.rushElapsed > 10 && moved < RUSH_STALL_SPEED)
                    ? this.rushStallTicks + 1 : 0;
        }
        boolean blocked = ridden
                ? this.rushStallTicks >= 5
                : (this.rushElapsed > 3 && this.horizontalCollision);

        // ためていない(ただ走る)ときは、敵に当たらず、壁で止まるだけ
        if (!this.rushCharged) {
            if (blocked) {
                this.endRush(false);
            }
            return;
        }

        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.rushYaw);

        // 正面の敵に、ぶつかったか
        AABB box = this.getBoundingBox().inflate(0.3D).move(fwd.scale(0.8D));
        // (クイーンチャッピーは、体の一部(頭・おしりなど)に触れても当たる)
        List<LivingEntity> targets = EmpressBulblaxEntity.hitsIn(this.level(), LivingEntity.class, box,
                e -> PikminSettings.isTargetFor(this.getOwner(), e, true) && e != this && !this.hasPassenger(e));   // 中立mob は、持ち主の「ピクミンの設定」しだい

        // ウジンコ♂は、止まらずに突き抜けて、一撃で倒す(地面の下にいるものには当たらない)
        // ※乗っているとき・乗っていないとき、どちらのためた突進でも同じ
        targets.removeIf(e -> {
            if (!(e instanceof SheargrubMaleEntity grub)) return false;
            if (!grub.isUntouchable()) {
                grub.invulnerableTime = 0;   // 無敵時間を無視して、必ず当てる
                if (grub.hurt(this.damageSources().mobAttack(this), RUSH_ONE_HIT_DAMAGE)) {
                    // ぶつかった、鈍い音(ウジンコ♂の場所で鳴らす)
                    this.level().playSound(null, grub.getX(), grub.getY(), grub.getZ(),
                            OatchiSounds.IMPACT.get(), net.minecraft.sounds.SoundSource.NEUTRAL,
                            IMPACT_VOLUME, 0.9F + this.random.nextFloat() * 0.2F);
                }
            }
            return true;   // 止まる・はね返る相手には、数えない
        });

        if (!targets.isEmpty()) {
            for (LivingEntity target : targets) {
                target.hurt(this.damageSources().mobAttack(this), RUSH_DAMAGE);
                target.knockback(RUSH_KNOCKBACK, -fwd.x, -fwd.z);
                // 当たった敵は、しばらく動けず・攻撃できない(輪郭が光る)
                if (this.level() instanceof ServerLevel serverLevel && target.isAlive()) {
                    PurpleShockwave.stunAndGlow(serverLevel, target, RUSH_STUN_TICKS);
                }
            }
            // 乗っているときは、お尻のピクミンを前へ投げ出して、解散させる
            if (ridden) {
                this.scatterPikminForward(fwd);
            }
            this.endRush(true);
            return;
        }

        // 壁に、ぶつかったか
        if (blocked) {
            this.endRush(true);
        }
    }

    // ---- 乗る ----
    private static final float RIDE_SPEED_MULT = 0.8F;     // 乗っているときの、陸の速さの倍率
    private static final float RIDE_WATER_ACCEL = 0.04F;   // 乗っているときの、泳ぐ速さ(大きいほど速い)
    private static final double RIDER_HEIGHT = 1.0D;       // 背中の高さ(足元から。乗った人が、高すぎ・低すぎのとき調整)
    private static final double RIDER_FORWARD = -0.2D;      // 背中の位置(前がプラス、お尻側がマイナス)

    // ---- ジャンプ(乗っているとき) ----
    private static final double JUMP_POWER = 0.6D;   // ジャンプの強さ(0.6 で、約2.4ブロックの高さ)
    private static final double JUMP_POWER_WATER = 0.8D;   // 水の中からのジャンプの強さ(水の抵抗があるので、強め)
    private boolean wasJumpDown = false;             // 前のtickで、ジャンプキーが押されていたか

    // ---- 泳ぐときの浮き方 ----
    // 足元から数えて、水に入る深さ(ブロック)。小さいほど高く浮く(顔が出る)。大きいほど沈む
    private static final double SWIM_DEPTH = 0.6D;

    // ---- 連れ歩きに戻るときのジャンプ ----
    private static final double HOP_POWER = 0.3D;   // ジャンプの強さ(0.3 で、約0.5ブロック)
    private static final int HOP_DELAY = 8;         // ジャンプしてから、動き出すまでの時間(tick)
    private int hopDelay = 0;

    // ---- 突進 ----
    private static final float RUSH_SPEED_MULT = 1.2F;   // 突進の速さ(陸)。大きいほど速い
    private static final int RUSH_TICKS_MOVE = 13;           // ためずに吹いたときの、走る長さ(tick。約10ブロック)
    private static final int RUSH_TICKS_CHARGED_FREE = 19;   // 乗っていないときの、ためた突進の長さ(約15ブロック)
    private static final double RUSH_STALL_SPEED = 0.1D;     // 乗って突進中、これより遅いとき(壁に止められたとき)、止まる(ブロック/tick)

    // ---- 狙う(チャージ中、プレイヤーの前に出て、レティクルの方向を向く) ----
    private static final double AIM_DISTANCE = 3.0D;     // プレイヤーから、どれだけ前に出るか(ブロック)
    private static final float AIM_SPEED_MULT = 1.3F;    // 前に出るときの速さ
    private static final int AIM_TIMEOUT = 10;           // 笛からの合図が、この時間(tick)ないと、やめる

    // ---- 指示(ピクミンハンド) ----
    private static final double ORDER_RANGE = 40.0D;     // 指示が届く距離(ブロック)
    private static final double ITEM_AIM_INFLATE = 0.3D; // ★拾う指示: アイテムの当たり判定を広げる量(ブロック。大きいほど、ねらいやすい)
    private static final int ORDER_TIMEOUT = 600;        // 移動の指示の、最大の時間(tick。30秒)
    private static final double ORDER_ARRIVE = 1.8D;     // 着いたとみなす距離(ブロック)
    private static final double ORDER_DIRECT_WALK = 4.0D; // ★道案内が終わっても着かないとき、この距離以内なら残りを直接歩く
    private static final int ORDER_DIRECT_GIVE_UP = 20;   // ★直接歩いても、この時間(tick)で着かなければ、そこで着いたことにする(1秒)
    @Nullable
    private Vec3 orderPos = null;                        // 移動の指示の、行き先
    private int orderTicks = 0;

    // ---- 水の中への移動の指示(ユーザーの指定: 指定した地点の水面に浮かぶ) ----
    // 前は、着くと連れ歩きに戻り、地上の道探しで岸へ上がっていた。いまは、行き先が水なら水面をめざし、
    // 着いたら解散のまま、その場で浮かんで待つ(笛で呼ぶ・ほかの指示・敵が来たら終わり)
    private static final double WATER_HOLD_RADIUS = 0.8D;   // ★浮かんで待つ場所から、これ(ブロック)より流されたら戻る
    private static final double WATER_HOLD_PULL = 0.03D;    // ★戻る力(ブロック/tick を毎tick足す)
    private static final double WATER_HOLD_DRAG = 0.6D;     // ★待っている間の、横の動きの減り方(小さいほど、すぐ止まる)
    private static final int WATER_SURFACE_SEARCH = 64;     // ★水面を、行き先から上へ何ブロックまで探すか
    private boolean orderInWater = false;                   // いまの移動の指示の行き先が、水の中か
    @Nullable
    private Vec3 waterHoldPos = null;                       // 浮かんで待つ場所(水面)

    // その位置が水の中なら、真上の水面の位置(水でなければ null)
    @Nullable
    private static Vec3 waterSurfaceAbove(Level level, Vec3 pos) {
        BlockPos.MutableBlockPos m = BlockPos.containing(pos).mutable();
        if (!level.getFluidState(m).is(FluidTags.WATER)) {
            return null;
        }
        for (int i = 0; i < WATER_SURFACE_SEARCH && level.getFluidState(m.above()).is(FluidTags.WATER); i++) {
            m.move(Direction.UP);
        }
        double top = m.getY() + level.getFluidState(m).getHeight(level, m);
        return new Vec3(pos.x, top, pos.z);
    }

    // 水の中で浮かんで待っている・水の中への指示で向かっている(岸にぶつかっても上がらない)
    private boolean holdsWaterSpot() {
        return (this.orderPos != null && this.orderInWater) || this.waterHoldPos != null;
    }

    // 毎tick(サーバー側): 水面で浮かんで待つ。流されたら、待つ場所へ戻る
    private void tickWaterHold() {
        Vec3 hold = this.waterHoldPos;
        if (hold == null) {
            return;
        }
        if (!this.isDismissed() || this.orderPos != null || this.getTarget() != null
                || this.getItemCarrier().isBusy() || (!this.isInWater() && this.onGround())) {
            this.waterHoldPos = null;   // 呼ばれた・ほかの指示・敵・アイテム・陸に上がった: 待つのをやめる
            return;
        }
        this.getNavigation().stop();
        double dx = hold.x - this.getX();
        double dz = hold.z - this.getZ();
        double d = Math.sqrt(dx * dx + dz * dz);
        Vec3 v = this.getDeltaMovement();
        double vx = v.x * WATER_HOLD_DRAG;
        double vz = v.z * WATER_HOLD_DRAG;
        if (d > WATER_HOLD_RADIUS) {
            vx += dx / d * WATER_HOLD_PULL;
            vz += dz / d * WATER_HOLD_PULL;
        }
        this.setDeltaMovement(vx, v.y, vz);
    }

    // 狙っているか / サーバーが決めた体の向き(画面側にも伝える)
    private static final EntityDataAccessor<Boolean> DATA_AIMING =
            SynchedEntityData.defineId(OatchiEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_FACE_YAW =
            SynchedEntityData.defineId(OatchiEntity.class, EntityDataSerializers.FLOAT);
    private float aimYaw = 0.0F;
    private int aimRefreshTick = 0;

    private static final int RUSH_TICKS_RIDDEN = Integer.MAX_VALUE;   // 乗っているときは、時間の制限なし
    private static final float RUSH_DAMAGE = 8.0F;       // 敵に当たったときのダメージ(ハート4個)
    private static final float RUSH_ONE_HIT_DAMAGE = 1000.0F; // 一撃で倒す敵(ウジンコ♂)へのダメージ(体力より十分大きい数)
    private static final double RUSH_KNOCKBACK = 1.2D;   // 敵を吹っ飛ばす強さ
    private static final int RUSH_STUN_TICKS = 80;       // ★ためた突進が当たった敵が、動けず・攻撃できない時間(80tick = 4秒。輪郭も光る)
    // ★ためた突進のクールタイム(160tick = 8秒)。突進が終わったときから数える
    public static final int RUSH_COOLDOWN_TICKS = 160;
    // ★クールタイムが終わったときの合図: 「ワンッ」の大きさ・高さ、キラキラの数、持ち主に聞こえる「キラーン」の大きさ
    private static final float READY_BARK_VOLUME = 1.0F;
    private static final float READY_BARK_PITCH = 1.25F;
    private static final int READY_PARTICLES = 12;
    private static final float READY_CHIME_VOLUME = 0.8F;
    // ためた突進のクールタイムの残り(tick。画面側にも伝えて、HUD に出す)
    private static final EntityDataAccessor<Integer> DATA_RUSH_COOLDOWN =
            SynchedEntityData.defineId(OatchiEntity.class, EntityDataSerializers.INT);
    // ★乗って突進して敵に当たったとき、お尻のピクミンを前へ投げ出す勢い(横の速さの最小・最大、上向き、左右へのばらつきの角度)
    private static final double SCATTER_SPEED_MIN = 0.45D;
    private static final double SCATTER_SPEED_MAX = 0.8D;
    private static final double SCATTER_UP = 0.45D;
    private static final double SCATTER_SPREAD_DEG = 45.0D;
    private static final double REBOUND_POWER = 1.0D;    // ぶつかったときの、自分のはね返り(強いほど衝撃が大きい)
    private static final double RUSH_CALL_RANGE = 10.0D; // 乗っていないとき、笛に応える範囲

    // 突進中か(画面側にも伝える)
    private static final EntityDataAccessor<Boolean> DATA_RUSHING =
            SynchedEntityData.defineId(OatchiEntity.class, EntityDataSerializers.BOOLEAN);
    private int rushTicks = 0;       // 残りの時間
    // 突進のあと、敵がいなければ連れ歩き状態に戻すための記録
    private boolean returnAfterRush = false;
    private int afterRushTicks = 0;
    private static final int AFTER_RUSH_WAIT = 25;   // 突進が終わってから、敵を探して待つ時間(tick)
    private boolean returnAfterMove = false;         // 移動の指示が終わったら、連れ歩き状態に戻る
    private boolean returnAfterFight = false;        // 指示・突進で始まった戦いが終わったら、連れ歩き状態に戻る
    private boolean returnAfterCollect = false;      // 移動の指示のあと、近くのアイテムを運び終わったら、連れ歩き状態に戻る
    private int collectIdleTicks = 0;                // そのとき、アイテムを拾っていない時間(tick)
    // ★移動の指示のあと: アイテムを運び終わって、この時間(tick)次のアイテムを拾い始めなければ、連れ歩きに戻る
    //   (アイテムを探す間かく 1秒より長くする。40 = 2秒)
    private static final int COLLECT_IDLE_RETURN_TICKS = 40;
    private int rushElapsed = 0;     // 走り始めてからの時間
    private float rushYaw = 0.0F;    // 走る向き
    // ロックオンレンズで、このためた突進でねらっている敵(乗っていないときだけ。いなければ null)
    @Nullable
    private LivingEntity rushTarget = null;
    // ★ロックオンした敵を追いかけるのをやめる距離(ブロック)
    private static final double RUSH_LOCK_GIVE_UP = 24.0D;
    private boolean rushCharged = false;   // ためた突進か(敵にダメージ・はね返りあり)
    private double rushLastX = 0.0D;       // 前のtickの位置(乗っての突進で、壁に止められたか調べる)
    private double rushLastZ = 0.0D;
    private int rushStallTicks = 0;       // 進めなかった時間(tick)の連続数

    // ---- 前のバッグの中身(バッグの機能は、ユーザーの指定でなくした) ----
    // 前のセーブで、バッグに入っていたアイテム。なくならないように、読みこんだあと、その場に落とす
    private final List<net.minecraft.world.item.ItemStack> oldBagItems = new ArrayList<>();

    // ---- お尻にピクミンが乗る ----
    private static final int MAX_PIKMIN_ON_BOARD = 100;      // 乗れる数
    private static final double BOARD_RANGE = 6.0D;          // この範囲(ブロック)のピクミンが、乗りに来る
    private static final int LEAP_TICKS = 10;                // ジャンプして乗るまでの時間(tick)
    private static final double PIKMIN_SEAT_HEIGHT = 0.85D;  // いちばん下の段の高さ(足元から)

    // 席の並べ方: 横5列 × 前後5列 = 25匹で1段。それを、上に4段重ねる(最大100匹)
    private static final int SEATS_PER_LAYER = 25;
    private static final double SEAT_SPACING_X = 0.17D;      // 横の間隔
    private static final double SEAT_SPACING_Z = 0.13D;      // 前後の間隔
    private static final double SEAT_FIRST_Z = -0.75D;       // いちばん前の列の位置(マイナスがお尻側)
    private static final double SEAT_LAYER_HEIGHT = 0.3D;    // 段の高さ

    // ジャンプ中のピクミン(UUID → 経過tick)
    private final Map<UUID, Integer> boarding = new HashMap<>();

    // ---- アニメーション ----
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.oatchi.idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("animation.oatchi.walk");
    private static final RawAnimation RUN = RawAnimation.begin().thenLoop("animation.oatchi.run");
    private static final RawAnimation SWIM = RawAnimation.begin().thenLoop("animation.oatchi.swim");
    private static final RawAnimation SWIM_IDLE = RawAnimation.begin().thenLoop("animation.oatchi.swim_idle");
    private static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("animation.oatchi.attack");
    private static final RawAnimation REBOUND = RawAnimation.begin().thenPlay("animation.oatchi.rebound");
    private static final RawAnimation CHARGE = RawAnimation.begin().thenLoop("animation.oatchi.charge");
    private static final RawAnimation JUMP = RawAnimation.begin().thenPlay("animation.oatchi.jump");

    // 持ち主(いなければ null)と、連れ歩き中か
    @Nullable
    private UUID ownerUUID;
    private boolean following = false;
    // 持ち主を画面側にも伝える(インベントリの「オッチンのバッグ」タブを、自分のオッチンがいるときだけ出すため)
    private static final EntityDataAccessor<Optional<UUID>> DATA_OWNER =
            SynchedEntityData.defineId(OatchiEntity.class, EntityDataSerializers.OPTIONAL_UUID);

    // 最後にダメージを受けた時刻(tick)
    private int lastHurtTick = -1000;

    public OatchiEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.setMaxUpStep(1.0F);   // 1ブロックの段差を登れる
        this.setPathfindingMalus(BlockPathTypes.WATER, 0.0F);   // 水を避けずに、泳いで渡る
    }

    // PikminEntities.java から呼ばれる
    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, MAX_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, MOVE_SPEED)
                .add(Attributes.ATTACK_DAMAGE, ATTACK_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, 48.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.5D);
    }

    // 名前(メッセージなどに出る)
    @Override
    protected Component getTypeName() {
        return PikminText.oatchiName();
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_RUSHING, false);
        this.entityData.define(DATA_AIMING, false);
        this.entityData.define(DATA_FACE_YAW, 0.0F);
        this.entityData.define(DATA_OWNER, Optional.empty());
        this.entityData.define(DATA_RUSH_COOLDOWN, 0);
        this.entityData.define(CARRIED_ITEM, net.minecraft.world.item.ItemStack.EMPTY);
    }

    // ---- ためた突進のクールタイム ----

    // クールタイムの残り(tick。0 = 使える)。画面側でも使える
    public int getRushCooldown() {
        return this.entityData.get(DATA_RUSH_COOLDOWN);
    }

    // 毎tick(サーバー側): クールタイムを減らす。終わった瞬間に、使えるようになった合図を出す
    private void tickRushCooldown() {
        int left = this.getRushCooldown();
        if (left <= 0) {
            return;
        }
        this.entityData.set(DATA_RUSH_COOLDOWN, left - 1);
        if (left - 1 > 0) {
            return;
        }
        // 合図: 元気な「ワンッ」と、まわりにキラキラ
        this.playSound(OatchiSounds.BARK.get(), READY_BARK_VOLUME, READY_BARK_PITCH);
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                    this.getX(), this.getY() + this.getBbHeight() * 0.6D, this.getZ(),
                    READY_PARTICLES, 0.6D, 0.4D, 0.6D, 0.0D);
        }
        // 持ち主には、「キラーン」の音と、画面の下のメッセージ
        if (this.ownerUUID != null && this.level().getPlayerByUUID(this.ownerUUID) instanceof ServerPlayer owner) {
            owner.playNotifySound(net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_CHIME,
                    net.minecraft.sounds.SoundSource.PLAYERS, READY_CHIME_VOLUME, 1.2F);
            owner.displayClientMessage(PikminText.msg("oatchi_rush_ready"), true);
        }
    }

    // 対象のオッチンの、クールタイムの残りのうち、いちばん短いもの(tick。対象がいなければ 0)
    public static int rushCooldownOf(Player player) {
        int best = Integer.MAX_VALUE;
        for (OatchiEntity o : findTargets(player)) {
            best = Math.min(best, o.getRushCooldown());
        }
        return best == Integer.MAX_VALUE ? 0 : best;
    }

    @Override
    protected void registerGoals() {
        this.setPathfindingMalus(BlockPathTypes.WATER, 0.0F);   // 水の上を通る道でも、遠回りしない
        this.goalSelector.addGoal(1, new OrderMoveGoal(this));                // 指示された場所へ、移動する
        this.goalSelector.addGoal(2, new BiteGoal(this, 1.3D));               // 解散中: 敵にかみつく
        this.goalSelector.addGoal(2, new ItemCarrier.CollectGoal(this));      // 解散中: アイテムを拾って運ぶ(敵がいないときだけ)
        this.goalSelector.addGoal(2, new PluckSproutGoal(this));              // 持ち主の、埋まったピクミンの芽を引き抜く
        this.goalSelector.addGoal(3, new FollowOwnerGoal(this, 1.2D, 6.0F, 3.0F)); // 連れ歩き中: ついていく
        this.goalSelector.addGoal(4, new WildStrollGoal(this, 0.8D));         // 持ち主がいない: うろうろする
        this.goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new DismissedTargetGoal(this));        // 解散中: 敵を探す
    }

    // ---- 持ち主・連れ歩き ----

    @Nullable
    public UUID getOwnerUUID() {
        return this.ownerUUID;
    }

    @Nullable
    public Player getOwner() {
        return this.ownerUUID == null ? null : this.level().getPlayerByUUID(this.ownerUUID);
    }

    public boolean isOwnedBy(Player player) {
        return player.getUUID().equals(this.ownerUUID);
    }

    // 持ち主を決める(画面側にも伝える)
    private void setOwnerUUID(@Nullable UUID owner) {
        this.ownerUUID = owner;
        this.entityData.set(DATA_OWNER, Optional.ofNullable(owner));
    }

    // 画面側でも使える「このプレイヤーのオッチンか」(サーバーから伝えられた持ち主で判断する)
    public boolean isOwnedBySynced(Player player) {
        return this.entityData.get(DATA_OWNER).map(player.getUUID()::equals).orElse(false);
    }

    // ビーグル号に戻るとき: 倒れても、くわえていたアイテムを、落とさない(保存してある)
    private boolean keepBagOnDeath = false;

    public void setKeepBagOnDeath(boolean keep) {
        this.keepBagOnDeath = keep;
    }

    // ビーグル号から出したとき: 持ち主を決めて、連れ歩き状態にする(ビーグル号の目印も付ける)
    public void setupFromBeagle(Player owner) {
        this.setOwnerUUID(owner.getUUID());
        this.getPersistentData().putBoolean(BeagleOatchi.FROM_BEAGLE, true);
        this.setFollowing(true);
    }

    // ビーグル号の処理用: 持ち主のID
    @Nullable
    public UUID getBeagleOwnerId() {
        return this.ownerUUID;
    }

    // 解散状態で、何もしていない(ビーグル号に戻るまでの時間を数える)
    public boolean isWaiting() {
        return this.isDismissed() && this.getTarget() == null && this.orderPos == null
                && !this.getItemCarrier().isBusy();   // アイテムを拾っている・運んでいる間は、待っていない
    }

    public boolean isFollowing() {
        return this.following;
    }

    // 解散中(持ち主がいて、ついてこない。乗られている間・突進中は、解散中として動かない)か
    public boolean isDismissed() {
        return this.ownerUUID != null && !this.following && !this.isVehicle() && !this.isRushing();
    }

    public void setFollowing(boolean following) {
        if (following) {
            // 連れ歩き状態に戻るときは、指示(移動・攻撃)を取り消す
            this.orderPos = null;
            this.waterHoldPos = null;
            this.orderTicks = 0;
            this.returnAfterMove = false;
            this.returnAfterFight = false;
            this.setTarget(null);
            this.getNavigation().stop();
        }
        // 解散 → 連れ歩きに変わったときは、ジャンプしてから動き出す
        if (following && !this.following && this.ownerUUID != null
                && this.onGround() && !this.isVehicle() && !this.isInWater()) {
            this.setDeltaMovement(this.getDeltaMovement().x, HOP_POWER, this.getDeltaMovement().z);
            this.hopDelay = HOP_DELAY;
        }
        this.following = following;
        this.getNavigation().stop();
        if (following) {
            this.setTarget(null);   // 連れ歩きに戻ったら、戦いをやめる
        }
    }

    // ホイッスルから呼ばれる。範囲内の自分のオッチンを、呼ぶ(dismiss が true なら、解散)
    // 状態を変えたオッチンの数を返す
    public static int onWhistle(Player player, double range, boolean dismiss) {
        List<OatchiEntity> list = player.level().getEntitiesOfClass(
                OatchiEntity.class,
                player.getBoundingBox().inflate(range),
                o -> o.isAlive() && o.isOwnedBy(player) && o.distanceToSqr(player) <= range * range);
        int count = 0;
        for (OatchiEntity oatchi : list) {
            if (dismiss && !oatchi.isFollowing()) {
                continue;   // すでに解散している
            }
            if (!dismiss) {
                oatchi.getItemCarrier().dropAll();   // 呼んだとき: アイテム拾いを中断して、くわえているものはその場に落とす
                oatchi.fetchOrdered = false;
            }
            oatchi.setFollowing(!dismiss);
            count++;
        }
        return count;
    }

    // ---- 右クリック ----

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (this.isRushing()) {
            return InteractionResult.PASS;   // 突進中は、乗れない
        }
        if (!this.level().isClientSide) {
            if (this.ownerUUID == null) {
                // 持ち主がいない: 仲間になる
                this.setOwnerUUID(player.getUUID());
                this.setFollowing(true);
                if (this.level() instanceof ServerLevel serverLevel) {
                    serverLevel.sendParticles(ParticleTypes.HEART,
                            this.getX(), this.getY() + this.getBbHeight(), this.getZ(),
                            6, 0.5D, 0.3D, 0.5D, 0.0D);
                }
                this.playSound(OatchiSounds.BARK.get(), BARK_VOLUME, 1.0F);
                player.displayClientMessage(PikminText.msg("oatchi_joined"), true);
            } else if (!this.isOwnedBy(player)) {
                player.displayClientMessage(PikminText.msg("oatchi_not_yours"), true);
            } else if (player.isShiftKeyDown()) {
                // しゃがみ+右クリック: 連れ歩き ⇔ 解散
                this.setFollowing(!this.following);
                player.displayClientMessage(PikminText.msg(
                        this.following ? "oatchi_following" : "oatchi_dismissed"), true);
            } else {
                // 普通の右クリック: 乗る
                player.startRiding(this);
            }
        }
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    // ---- 攻撃(かみつき) ----

    // かみつきは、無敵時間を無視する(ピクミンといっしょに攻撃しても、毎回ダメージが入る)
    @Override
    public boolean doHurtTarget(Entity target) {
        target.invulnerableTime = 0;
        boolean hit = super.doHurtTarget(target);
        this.triggerAnim("action", "attack");
        this.playSound(OatchiSounds.BITE.get(), BITE_VOLUME, 0.95F + this.random.nextFloat() * 0.1F);
        this.playSound(OatchiSounds.BARK.get(), BITE_BARK_VOLUME, BITE_BARK_PITCH); // かみつきながら「ワンッ!」
        return hit;
    }

    // ---- ダメージ・回復 ----

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_FALL)) {
            return false;   // 落下ダメージは受けない
        }
        if (this.wallProtectTicks > 0 && source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL)) {
            return false;   // 仕切弁ボックスで移った直後は、窒息しない
        }
        if (source.getEntity() instanceof Player player && this.isOwnedBy(player)) {
            return false;   // 持ち主の攻撃では、ダメージを受けない
        }
        boolean hurt = super.hurt(source, amount);
        if (hurt) {
            this.lastHurtTick = this.tickCount;
        }
        return hurt;
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false;
    }

    // ---- 鳴き声・足音 ----

    @Override
    protected net.minecraft.sounds.SoundEvent getHurtSound(DamageSource source) {
        return OatchiSounds.HURT.get();
    }

    @Override
    protected net.minecraft.sounds.SoundEvent getDeathSound() {
        return OatchiSounds.DEATH.get();
    }

    // ときどき「ハッハッ」と息をする(突進中・狙っている間は、鳴かない)
    @Override
    protected net.minecraft.sounds.SoundEvent getAmbientSound() {
        if (this.isRushing() || this.isAiming()) {
            return null;
        }
        return OatchiSounds.PANT.get();
    }

    @Override
    public int getAmbientSoundInterval() {
        return PANT_INTERVAL;
    }

    @Override
    protected float getSoundVolume() {
        return VOICE_VOLUME;
    }

    @Override
    protected void playStepSound(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        this.playSound(OatchiSounds.STEP.get(), STEP_VOLUME, 0.9F + this.random.nextFloat() * 0.2F);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        // 画面側: 突進・狙っているあいだは、サーバーが決めた向きを向く
        if (this.level().isClientSide) {
            if (this.getControllingPassenger() == null && (this.isRushing() || this.isAiming())) {
                this.applyClientFacing();
            }
            return;
        }
        if (!this.isAlive()) {
            return;
        }

        // 少しずつ回復する(ダメージを受けた直後は、回復しない)
        if (this.getHealth() < this.getMaxHealth()
                && this.tickCount - this.lastHurtTick >= REGEN_DELAY_AFTER_HURT
                && this.tickCount % REGEN_INTERVAL == 0) {
            this.heal(REGEN_AMOUNT);
        }

        // 連れ歩き中・乗られている間・突進中は、戦わない
        if ((this.following || this.isVehicle() || this.isRushing()) && this.getTarget() != null) {
            this.setTarget(null);
        }
        if (this.isVehicle() || this.isRushing() || this.isAiming()) {
            this.getNavigation().stop();
        }

        // ためた突進のクールタイム
        this.tickRushCooldown();

        // アイテム拾い: 続けられなくなったら(笛で呼ばれた・乗られた など)、くわえているものを落とす
        this.getItemCarrier().tick();
        if (!this.oldBagItems.isEmpty()) {
            this.dropOldBagItems();   // 前のバッグの中身を、その場に落とす(1回だけ)
        }
        this.tickFetchOrder();
        this.tickWaterHold();   // 水の中への移動の指示のあと: 水面で浮かんで待つ

        if (this.wallProtectTicks > 0) {
            this.wallProtectTicks--;
        }

        // 乗っているあいだ、ピクミンをお尻に乗せる
        this.tickPikminBoarding();

        // 突進中のあたり判定
        this.tickRush();

        // 突進が終わって、少し待っても敵がいなければ、連れ歩き状態に戻る
        // (アイテムへ向かっている間は、拾うまで待つ。運んでいるなら、連れ歩きに戻っても最後まで運ぶ)
        if (this.returnAfterRush && !this.isRushing() && !this.isHeadingToItem()) {
            if (++this.afterRushTicks >= AFTER_RUSH_WAIT) {
                this.returnAfterRush = false;
                this.afterRushTicks = 0;
                // 走り終わったあと、近くに敵がいなければ、連れ歩き状態に戻る(敵がいれば、そのまま戦う)
                // (走っている間に、ハンドで別の指示を出していたときは、戻らない)
                if (this.isDismissed() && this.orderPos == null) {
                    // 近くの敵を直接調べる(狙い始めるまでの時間差を、避けるため)
                    LivingEntity enemy = this.findEnemyNearby();
                    if (enemy == null) {
                        this.setFollowing(true);
                    } else {
                        this.setTarget(enemy);   // 敵がいるので、連れ歩きには戻らず、戦う
                        this.returnAfterFight = true;   // 倒したら、連れ歩き状態に戻る
                    }
                }
            }
        }

        // 移動の指示が終わった(着いた・あきらめた・時間切れ)とき
        // 近くに敵がいれば、その敵と戦う(倒したら、連れ歩き状態に戻る)。
        // 敵がいなくて、近くに拾えるアイテムがあれば、先に持ってくる(ユーザーの指定。運び終わったら連れ歩きに戻る)。
        // どちらもなければ、すぐ戻る
        if (this.returnAfterMove && this.orderPos == null) {
            this.returnAfterMove = false;
            if (this.isDismissed()) {
                LivingEntity enemy = this.findEnemyNearby();
                if (enemy == null) {
                    if (this.getItemCarrier().startNearbyItem()) {
                        this.returnAfterCollect = true;
                        this.collectIdleTicks = 0;
                    } else {
                        this.setFollowing(true);
                    }
                } else {
                    this.setTarget(enemy);
                    this.returnAfterFight = true;
                }
            }
        }

        // 移動の指示のあと、アイテムを持ってきている: 運び終わって、しばらく次のアイテムがなければ、連れ歩き状態に戻る
        if (this.returnAfterCollect) {
            if (!this.isDismissed()) {
                this.returnAfterCollect = false;   // 笛・指示などで、もう解散ではない
            } else if (this.getTarget() != null) {
                this.returnAfterCollect = false;   // 敵が来た: 戦って、倒したら連れ歩きに戻る
                this.returnAfterFight = true;
            } else if (this.getItemCarrier().isBusy()) {
                this.collectIdleTicks = 0;
            } else if (++this.collectIdleTicks >= COLLECT_IDLE_RETURN_TICKS) {
                this.returnAfterCollect = false;
                this.setFollowing(true);
            }
        }

        // 戦っていた敵を倒したら、近くの別の敵と戦う。いなければ、連れ歩き状態に戻る
        if (this.returnAfterFight && this.isDismissed()) {
            LivingEntity fightTarget = this.getTarget();
            if (fightTarget == null || !fightTarget.isAlive()) {
                LivingEntity next = this.findEnemyNearby();
                if (next != null) {
                    this.setTarget(next);
                } else {
                    this.returnAfterFight = false;
                    this.setFollowing(true);
                }
            }
        }

        // 狙っている間のチェック
        this.tickAim();

        // ねらっている敵が倒れたら、ねらうのをやめる
        if (this.getTarget() != null && !this.getTarget().isAlive()) {
            this.setTarget(null);
        }
    }

    // 近く(ENEMY_RANGE以内)の、見えている敵対モブのうち、いちばん近いもの。いなければ null
    @Nullable
    private LivingEntity findEnemyNearby() {
        LivingEntity nearest = null;
        double best = ENEMY_RANGE * ENEMY_RANGE;
        for (LivingEntity m : this.level().getEntitiesOfClass(LivingEntity.class,
                this.getBoundingBox().inflate(ENEMY_RANGE),
                e -> PikminSettings.isTargetFor(this.getOwner(), e, false) && this.hasLineOfSight(e))) {   // 中立mob は、持ち主の設定しだい
            double d = this.distanceToSqr(m);
            if (d <= best) {
                best = d;
                nearest = m;
            }
        }
        return nearest;
    }

    // 倒されたとき、くわえていたアイテムを、その場に落とす
    @Override
    protected void dropEquipment() {
        if (this.keepBagOnDeath) {
            return;   // ビーグル号に戻したので、くわえていたアイテムは、保存したまま(落とさない)
        }
        super.dropEquipment();
        this.getItemCarrier().dropAll();
        this.dropOldBagItems();
    }

    // 前のバッグの中身を、その場に落とす(前のセーブから読みこんだオッチンだけ)
    private void dropOldBagItems() {
        for (net.minecraft.world.item.ItemStack stack : this.oldBagItems) {
            this.spawnAtLocation(stack, 0.3F);
        }
        this.oldBagItems.clear();
    }
    // ---- 指示(ピクミンハンド) ----

    // 指示できるオッチン: 自分のもので、近く(10ブロック以内)にいる、連れ歩き中のもの(解散中は、対象にならない)
    public static List<OatchiEntity> findOrderable(Player player) {
        return player.level().getEntitiesOfClass(
                OatchiEntity.class,
                player.getBoundingBox().inflate(RUSH_CALL_RANGE),
                o -> o.isAlive() && o.isOwnedBy(player) && o.isFollowing() && !o.isRushing()
                        && o.distanceToSqr(player) <= RUSH_CALL_RANGE * RUSH_CALL_RANGE);
    }

    // ピクミンハンドの右クリック: レティクルの先に、移動か攻撃を指示する(メッセージを返す)
    public static Component giveOrder(ServerPlayer player) {
        List<OatchiEntity> list = findOrderable(player);
        if (list.isEmpty()) {
            return PikminText.msg("oatchi_no_order");
        }

        Level level = player.level();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 end = eye.add(look.scale(ORDER_RANGE));

        // レティクルの先の、ブロックと、敵
        BlockHitResult blockHit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double blockDist = blockHit.getType() == HitResult.Type.MISS
                ? Double.MAX_VALUE : blockHit.getLocation().distanceToSqr(eye);

        EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(level, player, eye, end,
                player.getBoundingBox().expandTowards(look.scale(ORDER_RANGE)).inflate(1.0D),
                e -> PikminSettings.isTargetFor(player, e, true) && e.isPickable());   // 中立mob は、指示した人の「ピクミンの設定」しだい

        // レティクルの先の、落ちているアイテム(小さいので、当たり判定を ITEM_AIM_INFLATE だけ広げる)
        ItemEntity aimedItem = null;
        double itemDist = Double.MAX_VALUE;
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class,
                player.getBoundingBox().expandTowards(look.scale(ORDER_RANGE)).inflate(1.0D),
                e -> e.isAlive() && !e.getItem().isEmpty())) {
            Optional<Vec3> hit = e.getBoundingBox().inflate(ITEM_AIM_INFLATE).clip(eye, end);
            if (hit.isPresent() && hit.get().distanceToSqr(eye) < itemDist) {
                itemDist = hit.get().distanceToSqr(eye);
                aimedItem = e;
            }
        }
        double enemyDist = entityHit == null ? Double.MAX_VALUE : entityHit.getLocation().distanceToSqr(eye);

        // アイテムが手前にある: いちばん近いオッチン1匹に、拾う指示(ユーザーの指定)
        if (aimedItem != null && itemDist < blockDist && itemDist < enemyDist) {
            final ItemEntity item = aimedItem;
            OatchiEntity fetcher = list.stream()
                    .min(java.util.Comparator.comparingDouble(o -> o.distanceToSqr(item))).orElseThrow();
            fetcher.orderFetch(item);
            fetcher.playSound(OatchiSounds.BARK.get(), BARK_VOLUME, ORDER_MOVE_PITCH);
            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                        item.getX(), item.getY() + 0.3D, item.getZ(), 8, 0.2D, 0.2D, 0.2D, 0.0D);
            }
            return PikminText.msg("oatchi_fetch_order", item.getItem().getHoverName());
        }

        // 敵が手前にいる: 攻撃を指示
        if (entityHit != null && entityHit.getLocation().distanceToSqr(eye) < blockDist
                && entityHit.getEntity() instanceof LivingEntity target) {
            for (OatchiEntity o : list) {
                o.orderAttack(target);
                o.playSound(OatchiSounds.BARK.get(), BARK_VOLUME, ORDER_ATTACK_PITCH);
            }
            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.CRIT,
                        target.getX(), target.getY() + target.getBbHeight() * 0.5D, target.getZ(),
                        12, 0.3D, 0.3D, 0.3D, 0.2D);
            }
            return PikminText.msg("oatchi_attack_order", target.getName());
        }

        // ブロックを見ている: その場所への移動を指示
        if (blockHit.getType() == HitResult.Type.BLOCK) {
            var normal = blockHit.getDirection().getNormal();
            Vec3 dest = blockHit.getLocation().add(normal.getX() * 0.5D, normal.getY() * 0.5D, normal.getZ() * 0.5D);
            // 行き先が水の中(水の底・水の中の壁を見ている。水は見通すので、陸から水面を見ても水の底になる)なら、
            // 真上の水面へ行って、そこで浮かんで待つ(ユーザーの指定)
            Vec3 surface = waterSurfaceAbove(level, dest);
            boolean inWater = surface != null;
            if (inWater) {
                dest = surface;
            }
            for (OatchiEntity o : list) {
                o.orderMove(dest, inWater);
                o.playSound(OatchiSounds.BARK.get(), BARK_VOLUME, ORDER_MOVE_PITCH);
            }
            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.END_ROD,
                        dest.x, dest.y + 0.2D, dest.z, 14, 0.4D, 0.3D, 0.4D, 0.02D);
            }
            return PikminText.msg("oatchi_move_order");
        }

        return PikminText.msg("oatchi_no_place");
    }

    // 移動の指示: 解散状態になって、行き先へ向かう(着いたら、連れ歩き状態に戻る)。
    // 行き先が水の中(inWater)なら、着いても戻らず、その水面で浮かんで待つ(ユーザーの指定)
    private void orderMove(Vec3 dest, boolean inWater) {
        this.setFollowing(false);
        this.setTarget(null);
        this.stopAim();
        this.orderPos = dest;
        this.orderInWater = inWater;
        this.waterHoldPos = null;
        this.orderTicks = ORDER_TIMEOUT;
        this.returnAfterMove = !inWater;
        this.returnAfterFight = false;
        this.getNavigation().stop();
    }

    // 攻撃の指示: 解散状態になって、その敵にかみつきに行く(倒したら、連れ歩き状態に戻る)
    private void orderAttack(LivingEntity target) {
        this.getItemCarrier().dropAll();   // くわえているアイテムは、その場に落として戦う
        this.fetchOrdered = false;
        this.setFollowing(false);
        this.stopAim();
        this.orderPos = null;
        this.returnAfterMove = false;
        this.returnAfterFight = true;
        this.getNavigation().stop();
        this.setTarget(target);
    }

    // ---- 狙う ----

    public boolean isAiming() {
        return this.entityData.get(DATA_AIMING);
    }

    // チャージを始めたとき: 近くの連れ歩き中のオッチンが、プレイヤーの前に出て、狙う
    public static void beginAim(ServerPlayer player) {
        if (getRidden(player) != null) {
            return;
        }
        for (OatchiEntity o : findTargets(player)) {
            o.startAim(player.getYRot());
        }
    }

    // チャージ中、毎tick: 狙う向きを、プレイヤーの向きに合わせる
    public static void updateAim(ServerPlayer player) {
        for (OatchiEntity o : aimingOf(player)) {
            o.aimYaw = player.getYRot();
            o.aimRefreshTick = o.tickCount;
        }
    }

    // 離したとき: 狙うのをやめる(そのあと、突進・移動になる)
    public static void endAim(ServerPlayer player) {
        for (OatchiEntity o : aimingOf(player)) {
            o.stopAim();
        }
    }

    private static List<OatchiEntity> aimingOf(Player player) {
        return player.level().getEntitiesOfClass(
                OatchiEntity.class,
                player.getBoundingBox().inflate(32.0D),
                o -> o.isAlive() && o.isOwnedBy(player) && o.isAiming());
    }

    private void startAim(float yaw) {
        if (this.isRushing() || !this.isAlive()) {
            return;
        }
        this.aimYaw = yaw;
        this.aimRefreshTick = this.tickCount;
        this.entityData.set(DATA_AIMING, true);
        this.entityData.set(DATA_FACE_YAW, yaw);
        this.getNavigation().stop();
        this.setTarget(null);
    }

    private void stopAim() {
        this.entityData.set(DATA_AIMING, false);
    }

    // 毎tick(サーバー側): 狙っている間の、チェックと、向きの伝達
    private void tickAim() {
        if (!this.isAiming()) {
            return;
        }
        if (this.getOwner() == null || this.isRushing() || this.isVehicle() || !this.isFollowing()
                || this.tickCount - this.aimRefreshTick > AIM_TIMEOUT) {
            this.stopAim();
            return;
        }
        this.entityData.set(DATA_FACE_YAW, this.aimYaw);
    }

    // サーバー側: 狙っている間の動き。プレイヤーの前(レティクルの向き)に出て、その向きを向く
    private void travelAiming(Vec3 travelVector) {
        this.setYRot(this.aimYaw);
        this.yRotO = this.aimYaw;
        this.setXRot(0.0F);
        this.yBodyRot = this.aimYaw;
        this.yBodyRotO = this.aimYaw;
        this.yHeadRot = this.aimYaw;
        this.yHeadRotO = this.aimYaw;

        Player owner = this.getOwner();
        if (owner == null) {
            super.travel(Vec3.ZERO);
            return;
        }

        // 行きたい場所: プレイヤーの、レティクル方向の、AIM_DISTANCE ブロック先
        Vec3 f = Vec3.directionFromRotation(0.0F, this.aimYaw);
        double yawRad = this.aimYaw * Mth.DEG_TO_RAD;
        double rx = Math.cos(yawRad);
        double rz = Math.sin(yawRad);
        double dx = owner.getX() + f.x * AIM_DISTANCE - this.getX();
        double dz = owner.getZ() + f.z * AIM_DISTANCE - this.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 0.3D) {
            super.travel(Vec3.ZERO);   // 着いたら、その場で、向きだけ合わせる
            return;
        }

        // 体の向きを変えずに、横歩き・後ろ歩きで、場所へ向かう
        double ux = dx / dist;
        double uz = dz / dist;
        double scale = Math.min(1.0D, dist);
        double forward = (ux * f.x + uz * f.z) * scale;
        double strafe = (ux * rx + uz * rz) * scale;
        if (this.isInWater()) {
            this.moveRelative(RIDE_WATER_ACCEL, new Vec3(strafe, 0.0D, forward));
            this.move(MoverType.SELF, this.getDeltaMovement());
            this.setDeltaMovement(this.getDeltaMovement().scale(0.85D));
            this.calculateEntityAnimation(false);
        } else {
            this.setSpeed((float) this.getAttributeValue(Attributes.MOVEMENT_SPEED) * AIM_SPEED_MULT);
            super.travel(new Vec3(strafe, travelVector.y, forward));
        }
    }

    // 画面側: サーバーが決めた向きを向く(突進・狙っているとき)
    private void applyClientFacing() {
        float target = this.entityData.get(DATA_FACE_YAW);
        float next = Mth.approachDegrees(this.yBodyRot, target, 45.0F);
        this.yBodyRotO = this.yBodyRot;
        this.yBodyRot = next;
        this.yRotO = this.getYRot();
        this.setYRot(next);
        this.yHeadRotO = this.yHeadRot;
        this.yHeadRot = next;
    }

    // ---- 乗る ----

    // 乗っているプレイヤーが、操作する(突進中も、プレイヤーの向きで走る)
    // (乗れるのは持ち主だけ。持ち主の情報はクライアントにないので、ここでは調べない)
    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        Entity first = this.getFirstPassenger();
        return first instanceof Player player ? player : null;
    }

    // 人間が乗れるのは1人だけ(ピクミンは、プログラムが直接乗せる)
    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return passenger instanceof Player && !(this.getFirstPassenger() instanceof Player);
    }

    // 乗った人・ピクミンの位置
    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        if (!this.hasPassenger(passenger)) {
            return;
        }

        if (passenger instanceof PikminEntity) {
            // お尻のどこに乗るか(乗った順番)
            int slot = 0;
            for (Entity e : this.getPassengers()) {
                if (e == passenger) {
                    break;
                }
                if (e instanceof PikminEntity) {
                    slot++;
                }
            }
            Vec3 pos = this.seatPos(slot);
            passenger.setYRot(this.yBodyRot);
            passenger.yRotO = this.yBodyRot;
            if (passenger instanceof LivingEntity living) {
                living.setYBodyRot(this.yBodyRot);
                living.setYHeadRot(this.yBodyRot);
            }
            callback.accept(passenger, pos.x, pos.y, pos.z);
            return;
        }

        // 人間: 背中
        Vec3 offset = new Vec3(0.0D, 0.0D, RIDER_FORWARD).yRot(-this.yBodyRot * Mth.DEG_TO_RAD);
        callback.accept(passenger,
                this.getX() + offset.x,
                this.getY() + RIDER_HEIGHT + passenger.getMyRidingOffset(),
                this.getZ() + offset.z);
    }

    // プレイヤーが降りたら、ピクミンも全員、降ろす
    @Override
    protected void removePassenger(Entity passenger) {
        // 持ち主が降りたとき: 解散状態だったら、連れ歩き状態にする
        if (!this.level().isClientSide && passenger instanceof Player rider
                && this.isOwnedBy(rider) && !this.isFollowing()) {
            this.setFollowing(true);
        }
        super.removePassenger(passenger);
        if (passenger instanceof Player && !this.level().isClientSide) {
            this.endRush(false);
            this.boarding.clear();
            this.releasePikmin(true);
        }
    }

    // 乗っているとき、プレイヤーの操作で動く
    @Override
    public void travel(Vec3 travelVector) {
        if (this.isAlive() && this.isRushing() && this.getControllingPassenger() == null) {
            if (this.level().isClientSide) {
                // 画面側: 動きは、サーバーの情報で決まる(アニメーションの更新だけ)
                super.travel(travelVector);
            } else {
                // 突進(乗っていないとき): サーバーが、決まった向きに、まっすぐ走らせる
                this.setYRot(this.rushYaw);
                this.yRotO = this.rushYaw;
                this.setXRot(0.0F);
                this.yBodyRot = this.rushYaw;
                this.yBodyRotO = this.rushYaw;
                this.yHeadRot = this.rushYaw;
                this.yHeadRotO = this.rushYaw;
                if (this.isInWater()) {
                    this.moveRelative(RIDE_WATER_ACCEL * 1.5F, new Vec3(0.0D, 0.0D, 1.0D));
                    this.move(MoverType.SELF, this.getDeltaMovement());
                    this.setDeltaMovement(this.getDeltaMovement().scale(0.85D));
                    this.calculateEntityAnimation(false);
                } else {
                    this.setSpeed((float) this.getAttributeValue(Attributes.MOVEMENT_SPEED) * RUSH_SPEED_MULT);
                    super.travel(new Vec3(0.0D, travelVector.y, 1.0D));
                }
            }
        } else if (this.isAlive() && this.getControllingPassenger() instanceof Player rider) {
            // プレイヤーが見ている向きを、向く
            this.setYRot(rider.getYRot());
            this.yRotO = this.getYRot();
            this.setXRot(rider.getXRot() * 0.5F);
            this.setRot(this.getYRot(), this.getXRot());
            this.yBodyRot = this.getYRot();
            this.yHeadRot = this.getYRot();

            // 突進中は、いつも前に進む(横には動かない)。向きは、マウスで決まる
            boolean rushing = this.isRushing();
            float strafe = rider.xxa * 0.5F;
            float forward = rider.zza;
            if (forward <= 0.0F) {
                forward *= 0.25F;
            }
            if (rushing) {
                strafe = 0.0F;
                forward = 1.0F;
            }

            // スペースキーで、ジャンプ(乗っている本人の画面で、キーを読む)
            // 地上と、泳いでいるときは、跳べる。空中では、跳べない
            if (this.level().isClientSide && rider.isLocalPlayer()) {
                boolean jumpDown = DistExecutor.unsafeCallWhenOn(Dist.CLIENT, () -> () -> ClientJump.isJumpDown());
                boolean inWater = this.isInWater();
                if (jumpDown && !this.wasJumpDown && (this.onGround() || inWater)) {
                    Vec3 v = this.getDeltaMovement();
                    this.setDeltaMovement(v.x, inWater ? JUMP_POWER_WATER : JUMP_POWER, v.z);
                    this.hasImpulse = true;
                    // サーバーに知らせる(サーバーが、まわりのプレイヤー全員に、アニメーションを流す)
                    PikminNetwork.CHANNEL.sendToServer(new OatchiJumpPacket());
                }
                this.wasJumpDown = jumpDown;
            }

            if (this.isInWater()) {
                // 泳ぐ
                float accel = rushing ? RIDE_WATER_ACCEL * 1.5F : RIDE_WATER_ACCEL;
                this.moveRelative(accel, new Vec3(strafe, 0.0D, forward));
                this.move(MoverType.SELF, this.getDeltaMovement());
                this.setDeltaMovement(this.getDeltaMovement().scale(0.85D));
                this.calculateEntityAnimation(false);
            } else {
                // 陸を走る
                float mult = rushing ? RUSH_SPEED_MULT : RIDE_SPEED_MULT;
                this.setSpeed((float) this.getAttributeValue(Attributes.MOVEMENT_SPEED) * mult);
                super.travel(new Vec3(strafe, travelVector.y, forward));
            }
        } else if (this.isAlive() && this.isAiming()) {
            if (this.level().isClientSide) {
                super.travel(travelVector);   // 画面側: アニメーションの更新だけ
            } else {
                this.travelAiming(travelVector);
            }
        } else if (this.hopDelay > 0) {
            // ジャンプ中は、歩かない(上下だけ動く)
            this.hopDelay--;
            super.travel(Vec3.ZERO);
        } else {
            super.travel(travelVector);
        }
        this.applyBuoyancy();
    }

    // 水面から、顔が出る高さで浮く。岸にぶつかったときは、押し上げて、岸に上がる
    private void applyBuoyancy() {
        Vec3 v = this.getDeltaMovement();
        if (this.isInWater()) {
            double depth = this.getFluidHeight(FluidTags.WATER);   // いま、足元から水面までの高さ
            double push = Mth.clamp((depth - SWIM_DEPTH) * 0.1D, -0.05D, 0.05D);
            double newY = v.y * 0.8D + push;

            // 正面の壁にぶつかっていて、その上(0.9ブロック上)が空いているなら、岸なので、上がる
            // (水の中への移動の指示で向かっている・水面で待っている間は、上がらない)
            if (this.horizontalCollision && !this.holdsWaterSpot()) {
                double yaw = this.getYRot() * Mth.DEG_TO_RAD;
                double fx = -Mth.sin((float) yaw) * 0.4D;
                double fz = Mth.cos((float) yaw) * 0.4D;
                if (this.level().noCollision(this, this.getBoundingBox().move(fx, 0.9D, fz))) {
                    newY = Math.max(newY, 0.3D);
                }
            }
            this.setDeltaMovement(v.x, newY, v.z);
        } else if (this.isInLava()) {
            this.setDeltaMovement(v.x, v.y + 0.04D, v.z);   // 溶岩では、浮かび上がる
        }
    }

    // ---- お尻にピクミンが乗る ----

    // n番目の席の、世界での位置
    private Vec3 seatPos(int slot) {
        int layer = slot / SEATS_PER_LAYER;
        int within = slot % SEATS_PER_LAYER;
        int row = within / 5;
        int col = within % 5;
        double sx = (col - 2) * SEAT_SPACING_X;
        double sz = SEAT_FIRST_Z - row * SEAT_SPACING_Z;
        Vec3 o = new Vec3(sx, 0.0D, sz).yRot(-this.yBodyRot * Mth.DEG_TO_RAD);
        return new Vec3(this.getX() + o.x,
                this.getY() + PIKMIN_SEAT_HEIGHT + layer * SEAT_LAYER_HEIGHT,
                this.getZ() + o.z);
    }

    // 乗っているピクミンの数
    private int pikminOnBoard() {
        int n = 0;
        for (Entity e : this.getPassengers()) {
            if (e instanceof PikminEntity) {
                n++;
            }
        }
        return n;
    }

    // 乗っているピクミンを降ろす(all が false なら、乗り続けられない子だけ)
    // 押し合いのダメージを防ぐために、いつも、オッチンのまわりに広げて降ろす
    private void releasePikmin(boolean all) {
        int index = 0;
        for (Entity e : new ArrayList<>(this.getPassengers())) {
            if (!(e instanceof PikminEntity p)) {
                continue;
            }
            if (!(all || !p.isAlive() || !p.isFollowing() || p.isThrown() || p.isCharging())) {
                continue;
            }
            p.stopRiding();

            // オッチンのまわりに、渦巻き状に並べる(壁の中・壁の向こうはさける)
            Vec3 spot = this.findReleaseSpot(p, index);
            p.moveTo(spot.x, spot.y, spot.z, p.getYRot(), 0.0F);
            p.setDeltaMovement(0.0D, 0.15D, 0.0D);
            p.fallDistance = 0.0F;
            // せまい所では、何匹かが同じ所に重なることがあるので、少しのあいだ、押し合い・窒息で死なないようにする
            p.protectFromCrowding(RELEASE_PROTECT_TICKS);
            index++;
        }
    }

    // 乗っているピクミン1匹だけを、まわりに降ろす(状態異常・興奮スプレーを浴びたとき。PikminEntity.dismountFromOatchi から)
    public void dropOffPikmin(PikminEntity p) {
        if (p.getVehicle() != this) {
            return;
        }
        p.stopRiding();
        Vec3 spot = this.findReleaseSpot(p, Math.floorMod(p.getId(), 16));
        p.moveTo(spot.x, spot.y, spot.z, p.getYRot(), 0.0F);
        p.setDeltaMovement(0.0D, 0.15D, 0.0D);
        p.fallDistance = 0.0F;
        p.protectFromCrowding(RELEASE_PROTECT_TICKS);
    }

    // ★降ろしたピクミン・投げ出したピクミンを、押し合い・窒息から守る時間(tick。40 = 2秒)
    private static final int RELEASE_PROTECT_TICKS = 40;
    // ★降ろす場所を、渦巻きの何か所までためすか
    private static final int RELEASE_SPOT_TRIES = 32;

    // 降ろす場所: オッチンのまわりの渦巻きで、体が入り、オッチンから壁ごしでない所(段差は上下1ブロックまで)。
    // せまくて見つからなければ、オッチンの体の中(オッチンが入れている所なので、壁の中にはならない)。
    // 前は、見つからないとき全員をオッチンの真上の1点に置いていて、せまい所では天井に埋まって窒息死した
    private Vec3 findReleaseSpot(PikminEntity p, int index) {
        Vec3 from = new Vec3(this.getX(), this.getY() + this.getBbHeight() * 0.5D, this.getZ());
        double[] lifts = {0.2D, 1.2D, -0.8D};
        for (int k = 0; k < RELEASE_SPOT_TRIES; k++) {
            int i = index + k;
            double angle = i * 2.4D;
            double radius = 1.5D + 0.25D * Math.sqrt(i);
            double x = this.getX() + Math.cos(angle) * radius;
            double z = this.getZ() + Math.sin(angle) * radius;
            for (double lift : lifts) {
                double y = this.getY() + lift;
                if (!this.level().noCollision(p, p.getBoundingBox().move(
                        x - p.getX(), y - p.getY(), z - p.getZ()))) {
                    continue;
                }
                Vec3 to = new Vec3(x, y + p.getBbHeight() * 0.5D, z);
                boolean clear = this.level().clip(new net.minecraft.world.level.ClipContext(from, to,
                        net.minecraft.world.level.ClipContext.Block.COLLIDER,
                        net.minecraft.world.level.ClipContext.Fluid.NONE, this)).getType()
                        == net.minecraft.world.phys.HitResult.Type.MISS;
                if (clear) {
                    return new Vec3(x, y, z);
                }
            }
        }
        // オッチンの体の中に、少しずつずらして置く
        double half = Math.max(0.0D, (this.getBbWidth() - p.getBbWidth()) * 0.5D);
        double ox = (this.random.nextDouble() * 2.0D - 1.0D) * half;
        double oz = (this.random.nextDouble() * 2.0D - 1.0D) * half;
        return new Vec3(this.getX() + ox, this.getY(), this.getZ() + oz);
    }

    // 乗って突進して敵に当たったとき: お尻のピクミンを、前(fwd)へ散らばるように投げ出して、解散状態にする
    private void scatterPikminForward(Vec3 fwd) {
        double baseYaw = Math.atan2(fwd.z, fwd.x);
        for (Entity e : new ArrayList<>(this.getPassengers())) {
            if (!(e instanceof PikminEntity p)) {
                continue;
            }
            p.stopRiding();
            p.setFollowing(false);   // 解散状態
            p.markScatteredThrow();  // 投げたのと同じあつかい: 飛んでいる間に敵に当たったら、くっつく
            this.boarding.remove(p.getUUID());
            // オッチンの背中の高さから、前の左右に、ばらばらの向きと強さで飛ばす
            double yaw = baseYaw + Math.toRadians((this.random.nextDouble() * 2.0D - 1.0D) * SCATTER_SPREAD_DEG);
            double speed = SCATTER_SPEED_MIN + this.random.nextDouble() * (SCATTER_SPEED_MAX - SCATTER_SPEED_MIN);
            double x = this.getX();
            double y = this.getY() + PIKMIN_SEAT_HEIGHT;
            double z = this.getZ();
            if (!this.level().noCollision(p, p.getBoundingBox().move(x - p.getX(), y - p.getY(), z - p.getZ()))) {
                // 背中が天井などにつかえるときは、オッチンの足元の高さから(オッチンの体の中なので、壁の中にはならない。
                // 前はオッチンの真上からで、天井の低い所では埋まって窒息した)
                y = this.getY();
            }
            p.moveTo(x, y, z, p.getYRot(), 0.0F);
            // 全員を同じ1点から飛ばすので、飛び散るまで押し合いで死なないようにする(前は、ここでダメージの声が出ていた)
            p.protectFromCrowding(RELEASE_PROTECT_TICKS);
            p.getNavigation().stop();
            p.setDeltaMovement(Math.cos(yaw) * speed, SCATTER_UP * (0.8D + this.random.nextDouble() * 0.4D),
                    Math.sin(yaw) * speed);
            p.fallDistance = 0.0F;
            p.hurtMarked = true;   // 勢いを、画面側にも伝える
        }
    }

    // 毎tick(サーバー側): 乗っているあいだ、近くのピクミンを、お尻に乗せる
    private void tickPikminBoarding() {
        if (!(this.getFirstPassenger() instanceof Player rider)
                || !(this.level() instanceof ServerLevel serverLevel)) {
            // 人が乗っていない
            if (!this.boarding.isEmpty()) {
                this.boarding.clear();
            }
            if (this.pikminOnBoard() > 0) {
                this.releasePikmin(true);
            }
            return;
        }

        // 乗り続けられない子(解散・投げられた・突進)は、降ろす
        this.releasePikmin(false);

        // ジャンプ中のピクミン
        Iterator<Map.Entry<UUID, Integer>> it = this.boarding.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> entry = it.next();
            Entity e = serverLevel.getEntity(entry.getKey());
            if (!(e instanceof PikminEntity p) || !p.isAlive() || !p.isFollowing()
                    || p.isThrown() || p.isCharging()
                    || p.distanceToSqr(this) > (BOARD_RANGE + 2.0D) * (BOARD_RANGE + 2.0D)) {
                it.remove();
                continue;
            }
            int ticks = entry.getValue() + 1;
            p.getNavigation().stop();
            if (ticks >= LEAP_TICKS) {
                it.remove();
                if (this.pikminOnBoard() < MAX_PIKMIN_ON_BOARD) {
                    p.setDeltaMovement(Vec3.ZERO);
                    p.startRiding(this, true);   // true: 乗れる条件を、無視して乗せる
                }
            } else {
                entry.setValue(ticks);
            }
        }

        // 新しく乗りに来るピクミンを探す(5tickに1回)
        if (this.tickCount % 5 != 0
                || this.pikminOnBoard() + this.boarding.size() >= MAX_PIKMIN_ON_BOARD) {
            return;
        }
        List<PikminEntity> candidates = this.level().getEntitiesOfClass(
                PikminEntity.class,
                this.getBoundingBox().inflate(BOARD_RANGE),
                p -> p.isAlive() && p.isFollowing() && !p.isThrown() && !p.isCharging()
                        && p.getVehicle() == null
                        && rider.getUUID().equals(p.getOwnerUUID())
                        && !this.boarding.containsKey(p.getUUID()));
        candidates.sort((a, b) -> Double.compare(a.distanceToSqr(this), b.distanceToSqr(this)));

        for (PikminEntity p : candidates) {
            int slot = this.pikminOnBoard() + this.boarding.size();
            if (slot >= MAX_PIKMIN_ON_BOARD) {
                break;
            }
            this.leap(p, slot);
        }
    }

    // ピクミンを、お尻の席に向かって、ジャンプ(浮いている子は、飛んでいく)させる
    private void leap(PikminEntity p, int slot) {
        Vec3 seat = this.seatPos(slot);
        Vec3 d = seat.subtract(p.position());
        double t = LEAP_TICKS;
        // 空気抵抗(0.91)を考えて、水平方向の速さを決める
        double horizontalFactor = (1.0D - Math.pow(0.91D, t)) / 0.09D;
        double vx = d.x / horizontalFactor;
        double vz = d.z / horizontalFactor;

        PikminColor color = p.getPikminColor();
        boolean flyer = p.isNoGravity() || color == PikminColor.WING || color == PikminColor.GLOW;

        p.getNavigation().stop();
        if (flyer) {
            // 浮いている子: 重力がないので、席まで、まっすぐ飛ぶ
            p.setDeltaMovement(vx, d.y / horizontalFactor, vz);
        } else {
            double vy = (d.y + 0.04D * t * t) / t;
            p.setDeltaMovement(vx, Mth.clamp(vy, 0.3D, 0.9D), vz);
        }
        p.hasImpulse = true;
        this.boarding.put(p.getUUID(), 0);
    }

    // ---- 泳ぐ ----

    // 水の中で、ほとんど遅くならない(シロクマと同じ。普通の動物は 0.8)
    @Override
    protected float getWaterSlowDown() {
        return 0.98F;
    }

    // おぼれない
    @Override
    public boolean canBreatheUnderwater() {
        return true;
    }

    // 遠くに行っても、消えない
    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    // ---- 保存 ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (this.ownerUUID != null) {
            tag.putUUID("OatchiOwner", this.ownerUUID);
        }
        tag.putBoolean("OatchiFollowing", this.following);
        if (!this.oldBagItems.isEmpty()) {
            // 前のバッグの中身を、まだ落としていない(ビーグル号に入れたまま など): 消えないように、そのまま保存する
            ListTag old = new ListTag();
            for (net.minecraft.world.item.ItemStack stack : this.oldBagItems) {
                old.add(stack.save(new CompoundTag()));
            }
            tag.put("OatchiBag", old);
        }
        tag.putInt("OatchiRushCooldown", this.getRushCooldown());
        this.getItemCarrier().save(tag);   // くわえているアイテム
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.setOwnerUUID(tag.hasUUID("OatchiOwner") ? tag.getUUID("OatchiOwner") : null);
        this.following = tag.getBoolean("OatchiFollowing");
        // 前のバッグの中身(あれば)。aiStep で、その場に落とす
        this.oldBagItems.clear();
        ListTag old = tag.getList("OatchiBag", 10);
        for (int i = 0; i < old.size(); i++) {
            net.minecraft.world.item.ItemStack stack = net.minecraft.world.item.ItemStack.of(old.getCompound(i));
            if (!stack.isEmpty()) {
                this.oldBagItems.add(stack);
            }
        }
        this.entityData.set(DATA_RUSH_COOLDOWN, Math.max(0, tag.getInt("OatchiRushCooldown")));
        this.getItemCarrier().load(tag);
    }

    // ---- アニメーション ----

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // 体の動き(待機・歩く・走る・泳ぐ)
        controllers.add(new AnimationController<>(this, "move", 5, state -> {
            boolean moving = state.isMoving();
            if ((this.isRushing() || this.isAiming()) && !this.isInWater()) {
                return state.setAndContinue(CHARGE);
            }
            if (this.isInWater()) {
                return state.setAndContinue(moving ? SWIM : SWIM_IDLE);
            }
            if (!moving) {
                return state.setAndContinue(IDLE);
            }
            double dx = this.getX() - this.xo;
            double dz = this.getZ() - this.zo;
            boolean fast = dx * dx + dz * dz > RUN_ANIM_SPEED * RUN_ANIM_SPEED;
            return state.setAndContinue(fast ? RUN : WALK);
        }));

        // 1回だけの動き(かみつき・はね返り)。合図が来たときだけ再生する
        controllers.add(new AnimationController<>(this, "action", 2, state -> PlayState.STOP)
                .triggerableAnim("attack", ATTACK)
                .triggerableAnim("rebound", REBOUND)
                .triggerableAnim("jump", JUMP));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    // ==== Goal(行動) ====

    // 連れ歩き中: 持ち主についていく。遠すぎたら、持ち主の近くにワープする
    // 持ち主の、埋まったピクミンの芽を引き抜く(ユーザーの指定)。連れ歩き中・解散中のどちらでも、
    // 乗られていない・突進やねらいをしていない・移動の指示がない・戦っていない・運んでいないとき、
    // オッチンから PLUCK_SEARCH_RANGE 以内(持ち主から PLUCK_OWNER_RANGE 以内)の芽へ行って、かみついて引き抜く。
    // 引き抜いたピクミンは持ち主の連れ歩きになる(PikminSproutEntity.pluck)。持ち主がいない(ログアウト中)ときはしない
    private static class PluckSproutGoal extends Goal {
        // ★芽を探す広さ(オッチンから・持ち主から、ブロック)
        private static final double PLUCK_SEARCH_RANGE = 10.0D;
        private static final double PLUCK_OWNER_RANGE = 24.0D;
        // ★芽を探す間かく(tick。ゴールを始めるかは1tickおきにしか調べないので奇数、CLAUDE.md の注意)
        private static final int SEARCH_INTERVAL = 11;
        // ★引き抜ける距離(オッチンの体のはしから芽まで、横のブロック。体の半分の幅に足す)
        private static final double PLUCK_REACH_EXTRA = 1.2D;
        // ★芽へ歩く速さ・あきらめるまでの時間(tick)
        private static final double WALK_SPEED = 1.3D;
        private static final int GIVE_UP_TICKS = 100;
        // ★あきらめた芽を、ほかの芽より後回しにする時間(tick)
        private static final int SKIP_TICKS = 200;

        // あきらめた芽 → また選んでよい時刻(世界の時刻)
        private final Map<UUID, Long> skipUntil = new HashMap<>();

        private final OatchiEntity oatchi;
        @Nullable
        private PikminSproutEntity sprout;
        private int searchCooldown;
        private int ticks;

        PluckSproutGoal(OatchiEntity oatchi) {
            this.oatchi = oatchi;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        private boolean free() {
            OatchiEntity o = this.oatchi;
            return o.ownerUUID != null && !o.isVehicle() && !o.isPassenger() && !o.isRushing() && !o.isAiming()
                    && o.orderPos == null && o.getTarget() == null
                    && !o.getItemCarrier().isCarrying() && !o.getItemCarrier().isOrdered();
        }

        @Override
        public boolean canUse() {
            if (--this.searchCooldown > 0 || !this.free()) {
                return false;
            }
            this.searchCooldown = SEARCH_INTERVAL;
            Player owner = this.oatchi.getOwner();
            if (owner == null || owner.isSpectator() || owner.level() != this.oatchi.level()) {
                return false;
            }
            UUID ownerId = this.oatchi.ownerUUID;
            long now = this.oatchi.level().getGameTime();
            this.skipUntil.values().removeIf(t -> t <= now);
            PikminSproutEntity best = null;
            double bestDist = Double.MAX_VALUE;
            for (PikminSproutEntity s : this.oatchi.level().getEntitiesOfClass(PikminSproutEntity.class,
                    this.oatchi.getBoundingBox().inflate(PLUCK_SEARCH_RANGE),
                    s -> s.isAlive() && s.isPlanted() && ownerId.equals(s.getOwnerId()) && !this.skipUntil.containsKey(s.getUUID())
                            && s.distanceToSqr(owner) <= PLUCK_OWNER_RANGE * PLUCK_OWNER_RANGE)) {
                double d = s.distanceToSqr(this.oatchi);
                if (d < bestDist) {
                    bestDist = d;
                    best = s;
                }
            }
            this.sprout = best;
            return best != null;
        }

        @Override
        public boolean canContinueToUse() {
            return this.sprout != null && this.sprout.isAlive() && this.sprout.isPlanted()
                    && this.ticks < GIVE_UP_TICKS && this.free() && this.oatchi.getOwner() != null;
        }

        @Override
        public void start() {
            this.ticks = 0;
            this.oatchi.getNavigation().moveTo(this.sprout, WALK_SPEED);
        }

        @Override
        public void stop() {
            // 着けずにあきらめた芽は、しばらく後回し(同じ芽ばかりねらって、止まって見えないように)
            if (this.sprout != null && this.sprout.isAlive() && this.ticks >= GIVE_UP_TICKS) {
                this.skipUntil.put(this.sprout.getUUID(), this.oatchi.level().getGameTime() + SKIP_TICKS);
            }
            this.sprout = null;
            this.oatchi.getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            this.ticks++;
            PikminSproutEntity s = this.sprout;
            Player owner = this.oatchi.getOwner();
            if (s == null || owner == null) {
                return;
            }
            this.oatchi.getLookControl().setLookAt(s, 30.0F, 30.0F);
            double dx = s.getX() - this.oatchi.getX();
            double dz = s.getZ() - this.oatchi.getZ();
            double reach = this.oatchi.getBbWidth() * 0.5D + PLUCK_REACH_EXTRA;
            if (dx * dx + dz * dz <= reach * reach && Math.abs(s.getY() - this.oatchi.getY()) < 1.5D) {
                if (s.pluck(owner)) {
                    this.oatchi.triggerAnim("action", "attack");
                    this.oatchi.playSound(OatchiSounds.BITE.get(), BITE_VOLUME, 0.95F + this.oatchi.random.nextFloat() * 0.1F);
                }
                this.sprout = null;
                this.oatchi.getNavigation().stop();
                return;
            }
            // 道案内が手前で終わった(芽が壁・オニヨンのそばで、体の大きいオッチンの道が届かない)ときは、まっすぐ歩いて寄る。
            // 前は道案内をくり返すだけで、その場で止まったままになっていた
            if (this.oatchi.getNavigation().isDone()) {
                this.oatchi.getMoveControl().setWantedPosition(s.getX(), s.getY(), s.getZ(), WALK_SPEED);
            } else if (this.ticks % 10 == 0) {
                this.oatchi.getNavigation().moveTo(s.getX(), s.getY(), s.getZ(), WALK_SPEED);
            }
        }
    }

    private static class FollowOwnerGoal extends Goal {
        private final OatchiEntity oatchi;
        private final double speed;
        private final double startDistanceSqr;
        private final double stopDistanceSqr;
        private Player owner;
        private int recalcTimer;

        FollowOwnerGoal(OatchiEntity oatchi, double speed, float startDistance, float stopDistance) {
            this.oatchi = oatchi;
            this.speed = speed;
            this.startDistanceSqr = startDistance * startDistance;
            this.stopDistanceSqr = stopDistance * stopDistance;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (!this.oatchi.isFollowing() || this.oatchi.isVehicle()) {
                return false;
            }
            Player player = this.oatchi.getOwner();
            if (player == null || player.isSpectator()
                    || this.oatchi.distanceToSqr(player) < this.startDistanceSqr) {
                return false;
            }
            this.owner = player;
            return true;
        }

        @Override
        public boolean canContinueToUse() {
            return this.oatchi.isFollowing() && !this.oatchi.isVehicle()
                    && this.owner != null && this.owner.isAlive() && !this.owner.isSpectator()
                    && this.oatchi.distanceToSqr(this.owner) > this.stopDistanceSqr;
        }

        @Override
        public void start() {
            this.recalcTimer = 0;
        }

        @Override
        public void stop() {
            this.owner = null;
            this.oatchi.getNavigation().stop();
        }

        @Override
        public void tick() {
            this.oatchi.getLookControl().setLookAt(this.owner, 10.0F, (float) this.oatchi.getMaxHeadXRot());
            if (--this.recalcTimer > 0) {
                return;
            }
            this.recalcTimer = this.adjustedTickDelay(10);
            if (this.oatchi.distanceToSqr(this.owner) >= TELEPORT_DISTANCE * TELEPORT_DISTANCE) {
                this.teleportNearOwner();
            } else {
                this.oatchi.getNavigation().moveTo(this.owner, this.speed);
            }
        }

        // 持ち主のまわり(2〜3ブロック)で、立てる場所にワープする
        private void teleportNearOwner() {
            BlockPos ownerPos = this.owner.blockPosition();
            for (int i = 0; i < 16; i++) {
                int dx = this.oatchi.getRandom().nextInt(7) - 3;
                int dz = this.oatchi.getRandom().nextInt(7) - 3;
                if (Math.abs(dx) < 2 && Math.abs(dz) < 2) {
                    continue;
                }
                BlockPos feet = ownerPos.offset(dx, 0, dz);
                BlockPos below = feet.below();
                if (!this.oatchi.level().getBlockState(below)
                        .isFaceSturdy(this.oatchi.level(), below, Direction.UP)) {
                    continue;
                }
                double x = feet.getX() + 0.5D;
                double z = feet.getZ() + 0.5D;
                if (this.oatchi.level().noCollision(this.oatchi, this.oatchi.getBoundingBox().move(
                        x - this.oatchi.getX(), feet.getY() - this.oatchi.getY(), z - this.oatchi.getZ()))) {
                    this.oatchi.moveTo(x, feet.getY(), z, this.oatchi.getYRot(), this.oatchi.getXRot());
                    this.oatchi.getNavigation().stop();
                    return;
                }
            }
        }
    }

    // 解散中: 敵に近づいて、かみつく
    private static class BiteGoal extends MeleeAttackGoal {
        private final OatchiEntity oatchi;

        BiteGoal(OatchiEntity oatchi, double speed) {
            super(oatchi, speed, true);
            this.oatchi = oatchi;
        }

        @Override
        public boolean canUse() {
            return this.oatchi.isDismissed() && super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return this.oatchi.isDismissed() && super.canContinueToUse();
        }

        // ダマグモインフェルノ: 頭の下には当たり判定がないので、いちばん近い足先へ向かう
        @Override
        public void tick() {
            super.tick();
            LivingEntity target = this.oatchi.getTarget();
            if (target instanceof GroovyLongLegsEntity groovy) {
                Vec3 foot = groovy.nearestFoot(this.oatchi.position());
                BlockPos want = BlockPos.containing(foot);
                BlockPos now = this.oatchi.getNavigation().getTargetPos();
                if (now == null || !now.equals(want) || this.oatchi.getNavigation().isDone()) {
                    this.oatchi.getNavigation().moveTo(foot.x, foot.y, foot.z, 1.2D);
                }
            }
        }

        // ダマグモインフェルノ: 頭か足の箱に触れたら、かむ(真ん中までの距離では見ない)
        @Override
        protected void checkAndPerformAttack(LivingEntity enemy, double distSqr) {
            if (enemy instanceof GroovyLongLegsEntity groovy) {
                if (this.isTimeToAttack() && groovy.bodyIntersects(this.oatchi.getBoundingBox().inflate(GROOVY_BITE_REACH))) {
                    this.resetAttackCooldown();
                    this.oatchi.swing(InteractionHand.MAIN_HAND);
                    this.oatchi.doHurtTarget(enemy);
                }
                return;
            }
            super.checkAndPerformAttack(enemy, distSqr);
        }
    }

    // ★ダマグモインフェルノをかめる距離(オッチンの体のまわり、ブロック)
    private static final double GROOVY_BITE_REACH = 0.8D;

    // 解散中: 近くの敵対モブを、ねらう
    private static class DismissedTargetGoal extends NearestAttackableTargetGoal<LivingEntity> {
        private final OatchiEntity oatchi;

        DismissedTargetGoal(OatchiEntity oatchi) {
            super(oatchi, LivingEntity.class, 10, true, false,
                    target -> PikminSettings.isTargetFor(oatchi.getOwner(), target, false));   // 中立mob は、持ち主の設定しだい
            this.oatchi = oatchi;
        }

        @Override
        public boolean canUse() {
            // すでに、指示された敵がいるときは、自動で選び直さない。アイテムを拾っている・運んでいる間も、ねらわない
            return this.oatchi.isDismissed() && this.oatchi.getTarget() == null
                    && !this.oatchi.getItemCarrier().isBusy() && super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return this.oatchi.isDismissed() && super.canContinueToUse();
        }

        @Override
        protected double getFollowDistance() {
            return ENEMY_RANGE;
        }
    }

    // 持ち主がいないときだけ、うろうろする
    private static class WildStrollGoal extends WaterAvoidingRandomStrollGoal {
        private final OatchiEntity oatchi;

        WildStrollGoal(OatchiEntity oatchi, double speed) {
            super(oatchi, speed);
            this.oatchi = oatchi;
        }

        @Override
        public boolean canUse() {
            return this.oatchi.getOwnerUUID() == null && super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return this.oatchi.getOwnerUUID() == null && super.canContinueToUse();
        }
    }


    // 指示された場所へ、移動する(敵がいても、先に移動する)
    private static class OrderMoveGoal extends Goal {
        private final OatchiEntity oatchi;
        private int stuck;
        private int retryTimer;
        private int directTicks;

        OrderMoveGoal(OatchiEntity oatchi) {
            this.oatchi = oatchi;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        private double distanceToOrder() {
            Vec3 pos = this.oatchi.orderPos;
            if (pos == null) {
                return 0.0D;
            }
            double dx = pos.x - this.oatchi.getX();
            double dz = pos.z - this.oatchi.getZ();
            return Math.sqrt(dx * dx + dz * dz);
        }

        private boolean available() {
            return this.oatchi.orderPos != null
                    && !this.oatchi.isRushing() && !this.oatchi.isVehicle() && !this.oatchi.isAiming();
        }

        @Override
        public boolean canUse() {
            return this.available();
        }

        @Override
        public boolean canContinueToUse() {
            return this.available() && this.oatchi.orderTicks > 0
                    && this.distanceToOrder() > ORDER_ARRIVE && this.stuck < 4;
        }

        @Override
        public void start() {
            this.stuck = 0;
            this.retryTimer = 0;
            this.directTicks = 0;
            this.moveToOrder();
        }

        private void moveToOrder() {
            Vec3 pos = this.oatchi.orderPos;
            if (pos != null) {
                this.oatchi.getNavigation().moveTo(pos.x, pos.y, pos.z, 1.3D);
            }
        }

        @Override
        public void tick() {
            this.oatchi.orderTicks--;
            Vec3 pos = this.oatchi.orderPos;

            // 水の中: 道案内に頼らず、行き先へ直接泳ぐ
            if (pos != null && this.oatchi.isInWater()) {
                double dx = pos.x - this.oatchi.getX();
                double dz = pos.z - this.oatchi.getZ();
                double len = Math.sqrt(dx * dx + dz * dz);
                // 地上の道案内を止める(動いたままだと、体の向きが道案内の道(岸へ回り道する向き)になって、
                // 行き先と反対を向いたまま進んでいた)
                this.oatchi.getNavigation().stop();
                if (len > 0.001D) {
                    this.oatchi.setDeltaMovement(this.oatchi.getDeltaMovement()
                            .add(dx / len * 0.04D, 0.0D, dz / len * 0.04D));
                    this.oatchi.getMoveControl().setWantedPosition(pos.x, pos.y, pos.z, 1.3D);
                    // 泳ぐ向きに、体を向ける
                    float yaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
                    this.oatchi.setYRot(yaw);
                    this.oatchi.yBodyRot = yaw;
                    this.oatchi.yHeadRot = yaw;
                }
                this.stuck = 0;
                return;
            }

            // 道案内は、行き先の少し手前(1ブロックくらい)で終わって止まってしまうので、
            // 近くまで来ていたら、残りを直接歩く(前は、ここで「進めない」を4回数えるまで約2秒止まっていた)
            if (pos != null && this.oatchi.getNavigation().isDone() && this.distanceToOrder() <= ORDER_DIRECT_WALK) {
                this.oatchi.getMoveControl().setWantedPosition(pos.x, pos.y, pos.z, 1.3D);
                if (++this.directTicks >= ORDER_DIRECT_GIVE_UP) {
                    this.stuck = 4;   // 直接歩いても着かない(かべ など): ここで着いたことにする
                }
                return;
            }
            this.directTicks = 0;

            if (--this.retryTimer > 0) {
                return;
            }
            this.retryTimer = 10;
            // 道が途切れていたら、もう一度さがす(何回も進めなかったら、あきらめる)
            if (this.oatchi.getNavigation().isDone()) {
                this.stuck++;
                this.moveToOrder();
            } else {
                this.stuck = 0;
            }
        }

        @Override
        public void stop() {
            Vec3 pos = this.oatchi.orderPos;
            if (pos != null && this.oatchi.orderInWater) {
                if (this.oatchi.isInWater()) {
                    this.oatchi.waterHoldPos = pos;       // 水の中への指示: その水面で浮かんで待つ
                } else {
                    this.oatchi.returnAfterMove = true;   // 水までたどり着けなかった: 陸の指示と同じく、連れ歩きに戻る
                }
            }
            this.oatchi.orderInWater = false;
            this.oatchi.orderPos = null;   // 着いた・あきらめた・時間切れ
            this.oatchi.getNavigation().stop();
        }
    }
}