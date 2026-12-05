package com.pikmin.companions;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

// 牧場の世話(ユーザーの指定: エサをあげて増やす)。持ち主の牧場(PastureArea)のそばで解散しているピクミンが、
// 牧場のチェストからその動物のエサを1個取って運び、上限より少ない種類の大人の動物にあげる(つがいになって子どもが生まれる)。
// ・1匹だけでは生まれないので、同じ種類で、ほかにエサをもらえる・もらった大人がいるときだけ
// ・上限 = その種類の数(子どももふくむ)+ これから生まれる数 が、家畜の設定タブの上限より少ないときだけ
// ・チェストがない・エサがないときは何もしない
// ・毛が生えた大人の羊の毛を刈る(ハサミはいらない。刈った毛は ItemCarrier が牧場のチェストへ運ぶ)
// ・「肉にする」がオンの牧場では、上限より多い分の大人を倒す(名札・リードのある動物はのぞく。上限0の種類は倒さない)。
//   先に、毛刈り → 肉にする → エサ の順で探す
public class PastureGoal extends Goal {

    // ★牧場から、この距離(ブロック)以内で解散しているピクミンが手伝う
    private static final double WORK_MARGIN = 8.0D;
    // ★探す間かく(tick)。なかったときは長めに待つ
    private static final int SEARCH_INTERVAL = 40;
    private static final int SEARCH_INTERVAL_IDLE = 100;
    // ★チェストから取れる距離・動物にエサをあげられる距離(ピクミンの真ん中から、相手の体の箱まで)
    private static final double CHEST_REACH = 2.0D;
    private static final double FEED_REACH = 1.2D;
    // ★歩く速さ・道を探し直す間かく・あきらめるまで(tick)
    private static final double MOVE_SPEED = 1.2D;
    private static final int REPATH_TICKS = 10;
    private static final int GIVE_UP_TICKS = 300;
    // ★同じ動物に、ほかのピクミンが向かわないように覚えておく時間(tick)
    private static final int CLAIM_TICKS = 300;
    // ★係が牧場へ戻るとき、真ん中からこの距離(ブロック)まで来たら着いたことにする
    private static final double RETURN_ARRIVE = 4.0D;

    // ほかのピクミンが向かっている動物 → いつまで(全部のピクミンで共通)
    private static final Map<UUID, Long> CLAIMS = new HashMap<>();

    private enum Job { FEED, SHEAR, CULL }

    private final PikminEntity pikmin;
    @Nullable
    private Animal target;
    private Job job = Job.FEED;
    @Nullable
    private PastureArea.Pasture pasture;
    private ItemStack held = ItemStack.EMPTY;
    // 係が牧場へ戻る途中の行き先(牧場の真ん中)
    @Nullable
    private net.minecraft.core.BlockPos returnTo;
    private long nextSearchTime;
    private int repathTimer;
    private int walkTicks;

    public PastureGoal(PikminEntity pikmin) {
        this.pikmin = pikmin;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    // 手伝える状態か(持ち主の UUID を返す)。牧場の係は、持ち主がいなくても働く。畑の係は牧場を手伝わない
    @Nullable
    private UUID workOwner() {
        if (!(this.pikmin.level() instanceof ServerLevel level) || CaveTravel.isCave(level)) {
            return null;
        }
        if (!this.pikmin.isDismissed() || !this.pikmin.canCollectItems() || this.pikmin.getTarget() != null
                || this.pikmin.getItemCarrier().isBusy()) {
            return null;
        }
        if (this.pikmin.isWorker()) {
            return this.pikmin.getWorkKind() == PikminEntity.WORK_PASTURE ? this.pikmin.getOwnerUUID() : null;
        }
        if (this.pikmin.isResident()) {
            return null;   // 係でない住人は、拠点で自由に暮らす
        }
        Player owner = this.pikmin.getOwner();
        return owner == null || owner.isSpectator() ? null : owner.getUUID();
    }

    // 呼ばれていなくなった(連れ歩きに戻った・持ち主がいない。係は持ち主がいなくてもよい)
    private boolean calledAway() {
        return !this.pikmin.isDismissed() || (this.pikmin.getOwner() == null && !this.pikmin.isWorker());
    }

    @Override
    public boolean canUse() {
        long now = this.pikmin.level().getGameTime();
        if (this.pikmin.isRestTime()) {
            return false;   // 夕方・夜は仕事をやめて休む(生活リズム。HomeLifeGoals.NightGoal)
        }
        if (now < this.nextSearchTime) {
            return false;
        }
        this.nextSearchTime = now + SEARCH_INTERVAL;
        UUID owner = this.workOwner();
        if (owner == null) {
            if (!this.held.isEmpty() && this.calledAway()) {
                this.dropHeld();   // エサを持ったまま呼ばれた
            }
            return false;
        }
        ServerLevel level = (ServerLevel) this.pikmin.level();
        for (PastureArea.Pasture p : PastureArea.get(level).getPastures(owner)) {
            if (!HomeBase.isActive(level, owner, p.minX(), p.minZ(), p.maxX(), p.maxZ())) {
                continue;   // 拠点の外の牧場は止まる(ユーザーの指定)
            }
            if (this.pikmin.isWorker() && p.id() != this.pikmin.getWorkSite()) {
                continue;   // 係は自分の牧場だけ
            }
            if (!p.isNear(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), WORK_MARGIN)) {
                if (this.pikmin.isWorker()) {
                    // 係: 自分の牧場へ戻る
                    this.returnTo = p.center();
                    return true;
                }
                continue;
            }
            IItemHandler h = this.handler(level, p);
            Animal animal = this.findShearOrCull(level, p);
            this.job = animal != null && animal instanceof net.minecraft.world.entity.animal.Sheep sheep
                    && sheep.readyForShearing() && !(p.cull() && this.isOverLimit(level, p, animal)) ? Job.SHEAR : Job.CULL;
            if (animal == null) {
                animal = this.findAnimal(level, p, h);
                this.job = Job.FEED;
            }
            if (animal != null) {
                this.target = animal;
                this.pasture = p;
                CLAIMS.put(animal.getUUID(), now + CLAIM_TICKS);
                return true;
            }
        }
        this.nextSearchTime = now + SEARCH_INTERVAL_IDLE;
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.pikmin.isRestTime()) {
            return false;   // 夕方・夜は休む
        }
        if (this.returnTo != null) {
            return this.workOwner() != null && this.walkTicks < GIVE_UP_TICKS
                    && this.pikmin.distanceToSqr(this.returnTo.getX() + 0.5D, this.returnTo.getY(), this.returnTo.getZ() + 0.5D)
                    > RETURN_ARRIVE * RETURN_ARRIVE;
        }
        return this.target != null && this.target.isAlive() && this.workOwner() != null && this.walkTicks < GIVE_UP_TICKS;
    }

    @Override
    public void start() {
        this.pikmin.setLevelingDigPos(this.pikmin.blockPosition());   // 作業中のしるし(持ち主にふれても連れ歩きに戻らない)
        this.repathTimer = 0;
        this.walkTicks = 0;
        if (!this.held.isEmpty()) {
            this.pikmin.setCarriedDisplay(this.held.copyWithCount(1));
        }
    }

    @Override
    public void stop() {
        this.pikmin.getNavigation().stop();
        this.pikmin.setLevelingDigPos(null);
        if (this.target != null) {
            CLAIMS.remove(this.target.getUUID());
        }
        this.target = null;
        this.pasture = null;
        this.returnTo = null;
        if (!this.held.isEmpty() && this.calledAway()) {
            this.dropHeld();
        }
    }

    private void dropHeld() {
        if (this.pikmin.level() instanceof ServerLevel) {
            this.pikmin.spawnAtLocation(this.held, 0.3F);
        }
        this.held = ItemStack.EMPTY;
        this.pikmin.setCarriedDisplay(ItemStack.EMPTY);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        ServerLevel level = (ServerLevel) this.pikmin.level();
        if (this.returnTo != null) {
            // 係: 自分の牧場へ戻る
            this.walkTicks++;
            if (--this.repathTimer <= 0 || this.pikmin.getNavigation().isDone()) {
                this.repathTimer = REPATH_TICKS;
                this.pikmin.getNavigation().moveTo(this.returnTo.getX() + 0.5D, this.returnTo.getY(),
                        this.returnTo.getZ() + 0.5D, MOVE_SPEED);
            }
            return;
        }
        Animal animal = this.target;
        PastureArea.Pasture p = this.pasture;
        if (animal == null || p == null) {
            return;
        }
        this.walkTicks++;
        if (this.job != Job.FEED) {
            // 毛を刈る・肉にする: 動物のところへ行くだけ(チェストはいらない)
            this.pikmin.getLookControl().setLookAt(animal, 30.0F, 30.0F);
            if (this.pikmin.getBoundingBox().inflate(FEED_REACH).intersects(animal.getBoundingBox())) {
                if (this.job == Job.SHEAR) {
                    this.shear(level, animal);
                } else {
                    this.cull(level, p, animal);
                }
                return;
            }
            if (--this.repathTimer <= 0 || this.pikmin.getNavigation().isDone()) {
                this.repathTimer = REPATH_TICKS;
                this.pikmin.getNavigation().moveTo(animal, MOVE_SPEED);
            }
            return;
        }
        if (!this.held.isEmpty() && !animal.isFood(this.held)) {
            this.dropHeld();   // ほかの動物のエサを持っていた
        }
        if (this.held.isEmpty()) {
            // 牧場のチェストへ、エサを取りに行く
            IItemHandler h = this.handler(level, p);
            net.minecraft.core.BlockPos chest = this.chestPos(level, p);
            if (h == null || chest == null) {
                this.target = null;
                return;
            }
            double cx = chest.getX() + 0.5D, cy = chest.getY() + 0.5D, cz = chest.getZ() + 0.5D;
            this.pikmin.getLookControl().setLookAt(cx, cy, cz);
            if (this.pikmin.distanceToSqr(cx, cy, cz) <= CHEST_REACH * CHEST_REACH) {
                this.held = takeFood(h, animal);
                if (this.held.isEmpty()) {
                    this.target = null;
                    return;
                }
                this.pikmin.setCarriedDisplay(this.held.copyWithCount(1));
                this.pikmin.swing(InteractionHand.MAIN_HAND);
                this.repathTimer = 0;
                return;
            }
            if (--this.repathTimer <= 0 || this.pikmin.getNavigation().isDone()) {
                this.repathTimer = REPATH_TICKS;
                this.pikmin.getNavigation().moveTo(cx, chest.getY(), cz, MOVE_SPEED);
            }
            return;
        }
        // 動物のところへ
        this.pikmin.getLookControl().setLookAt(animal, 30.0F, 30.0F);
        if (this.pikmin.getBoundingBox().inflate(FEED_REACH).intersects(animal.getBoundingBox())) {
            this.feed(level, animal);
            return;
        }
        if (--this.repathTimer <= 0 || this.pikmin.getNavigation().isDone()) {
            this.repathTimer = REPATH_TICKS;
            this.pikmin.getNavigation().moveTo(animal, MOVE_SPEED);
        }
    }

    // エサをあげる(まだつがいになれるときだけ)
    private void feed(ServerLevel level, Animal animal) {
        Player owner = this.pikmin.getOwner();
        if (animal.getAge() == 0 && animal.canFallInLove()) {
            animal.setInLove(owner);   // ハートが出て、マイクラのしくみでつがいになる(係で持ち主がいないときは null でよい)
            this.pikmin.triggerAnim("attack_controller", "attack");
            this.pikmin.swing(InteractionHand.MAIN_HAND);
            level.playSound(null, animal.blockPosition(), animal.getEatingSound(this.held),
                    net.minecraft.sounds.SoundSource.NEUTRAL, 0.8F, 1.0F);
            this.held.shrink(1);
            if (this.held.isEmpty()) {
                this.held = ItemStack.EMPTY;
                this.pikmin.setCarriedDisplay(ItemStack.EMPTY);
            }
        }
        this.target = null;   // 次は、また探す
        this.nextSearchTime = 0;
    }

    // 羊の毛を刈る(刈った毛は、まわりに落ちる → ItemCarrier が牧場のチェストへ運ぶ)
    private void shear(ServerLevel level, Animal animal) {
        if (animal instanceof net.minecraft.world.entity.animal.Sheep sheep && sheep.readyForShearing()) {
            sheep.shear(net.minecraft.sounds.SoundSource.NEUTRAL);
            this.pikmin.triggerAnim("attack_controller", "attack");
            this.pikmin.swing(InteractionHand.MAIN_HAND);
        }
        this.target = null;
        this.nextSearchTime = 0;
    }

    // 増えすぎた分を肉にする(まだ上限より多いときだけ。落ちた肉などは ItemCarrier が牧場のチェストへ運ぶ)
    private void cull(ServerLevel level, PastureArea.Pasture p, Animal animal) {
        if (p.cull() && this.isOverLimit(level, p, animal) && canCull(animal)) {
            this.pikmin.triggerAnim("attack_controller", "attack");
            this.pikmin.swing(InteractionHand.MAIN_HAND);
            animal.hurt(this.pikmin.damageSources().mobAttack(this.pikmin), Float.MAX_VALUE);
        }
        this.target = null;
        this.nextSearchTime = 0;
    }

    // 倒してよい動物か(親 = 子どもを産んだばかりの大人(つぎにつがいになれるまでの待ち時間 getAge() > 0)・名札なし・リードなし)。
    // 子どもは倒さない(ユーザーの指定: 上限を超えて増やして、親のほうを肉にする)
    private static boolean canCull(Animal animal) {
        return animal.isAlive() && !animal.isBaby() && animal.getAge() > 0 && !animal.hasCustomName() && !animal.isLeashed();
    }

    // その動物の種類が、上限より多いか(上限0の種類は「増やさない」なので、多いことにしない)
    private boolean isOverLimit(ServerLevel level, PastureArea.Pasture p, Animal animal) {
        PastureArea.Kind kind = PastureArea.Kind.of(animal);
        if (kind == null || p.limit(kind) <= 0) {
            return false;
        }
        int count = level.getEntitiesOfClass(Animal.class, p.box(), a -> a.isAlive() && PastureArea.Kind.of(a) == kind).size();
        return count > p.limit(kind);
    }

    // 毛を刈る羊、または(肉にするがオンのとき)上限より多い種類の大人。いちばん近いもの
    @Nullable
    private Animal findShearOrCull(ServerLevel level, PastureArea.Pasture p) {
        long now = level.getGameTime();
        CLAIMS.values().removeIf(until -> until < now);
        List<Animal> animals = level.getEntitiesOfClass(Animal.class, p.box(), a -> a.isAlive() && PastureArea.Kind.of(a) != null);
        // 種類ごとの、上限をこえた数
        int[] over = new int[PastureArea.Kind.values().length];
        if (p.cull()) {
            for (PastureArea.Kind kind : PastureArea.Kind.values()) {
                int limit = p.limit(kind);
                if (limit > 0) {
                    int count = 0;
                    for (Animal a : animals) {
                        if (PastureArea.Kind.of(a) == kind) {
                            count++;
                        }
                    }
                    over[kind.ordinal()] = Math.max(0, count - limit);
                }
            }
        }
        Animal best = null;
        double bestDist = Double.MAX_VALUE;
        for (Animal a : animals) {
            if (CLAIMS.containsKey(a.getUUID())) {
                continue;
            }
            boolean shear = a instanceof net.minecraft.world.entity.animal.Sheep sheep && sheep.readyForShearing();
            boolean cull = over[PastureArea.Kind.of(a).ordinal()] > 0 && canCull(a);
            if (!shear && !cull) {
                continue;
            }
            double d = a.distanceToSqr(this.pikmin);
            if (d < bestDist) {
                best = a;
                bestDist = d;
            }
        }
        return best;
    }

    // ---- 探す ----

    // エサをあげる動物: 上限より少ない種類で、つがいの相手がいる、エサをもらえる大人(ほかのピクミンが向かっていない)
    @Nullable
    private Animal findAnimal(ServerLevel level, PastureArea.Pasture p, @Nullable IItemHandler h) {
        if (h == null) {
            return null;
        }
        long now = level.getGameTime();
        CLAIMS.values().removeIf(until -> until < now);
        List<Animal> animals = level.getEntitiesOfClass(Animal.class, p.box(), a -> a.isAlive() && PastureArea.Kind.of(a) != null);
        Animal best = null;
        double bestDist = Double.MAX_VALUE;
        for (PastureArea.Kind kind : PastureArea.Kind.values()) {
            int limit = p.limit(kind);
            if (limit <= 0) {
                continue;
            }
            int count = 0;
            int inLove = 0;
            int canFeed = 0;
            for (Animal a : animals) {
                if (PastureArea.Kind.of(a) != kind) {
                    continue;
                }
                count++;
                if (a.isInLove()) {
                    inLove++;
                } else if (a.getAge() == 0 && a.canFallInLove()) {
                    canFeed++;
                }
            }
            // 上限: いまの数 + これから生まれる数(つがい1組で1匹)。
            // 「肉にする」が ON なら上限を超えても増やす(増えた分は、親を肉にする。ユーザーの指定)
            if ((!p.cull() && count + (inLove + 1) / 2 >= limit) || canFeed == 0 || inLove + canFeed < 2) {
                continue;
            }
            for (Animal a : animals) {
                if (PastureArea.Kind.of(a) != kind || a.isInLove() || a.getAge() != 0 || !a.canFallInLove()
                        || CLAIMS.containsKey(a.getUUID()) || !hasFood(h, a)) {
                    continue;
                }
                double d = a.distanceToSqr(this.pikmin);
                if (d < bestDist) {
                    best = a;
                    bestDist = d;
                }
            }
            if (best != null) {
                return best;   // 種類ごとに1匹ずつ(上の種類から)
            }
        }
        return null;
    }

    // 牧場の倉庫の中身(倉庫ならチェスト全部をまとめて。前のしくみのチェストなら、そのチェスト)。なければ null
    @Nullable
    private IItemHandler handler(ServerLevel level, PastureArea.Pasture p) {
        StorageData.Target store = StorageData.forPasture(level, this.pikmin.getOwnerUUID(), p);
        return store == null ? null : store.handler(level, this.pikmin.getOwnerUUID());
    }

    // エサを取りに行くチェスト(倉庫のいちばん近いチェスト)。なければ null
    @Nullable
    private net.minecraft.core.BlockPos chestPos(ServerLevel level, PastureArea.Pasture p) {
        StorageData.Target store = StorageData.forPasture(level, this.pikmin.getOwnerUUID(), p);
        return store == null ? null : store.nearest(level, this.pikmin.getOwnerUUID(), this.pikmin.position());
    }

    private static boolean hasFood(IItemHandler h, Animal animal) {
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack stack = h.getStackInSlot(i);
            if (!stack.isEmpty() && animal.isFood(stack)) {
                return true;
            }
        }
        return false;
    }

    private static ItemStack takeFood(IItemHandler h, Animal animal) {
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack stack = h.getStackInSlot(i);
            if (!stack.isEmpty() && animal.isFood(stack)) {
                ItemStack got = h.extractItem(i, 1, false);
                if (!got.isEmpty()) {
                    return got;
                }
            }
        }
        return ItemStack.EMPTY;
    }
}
