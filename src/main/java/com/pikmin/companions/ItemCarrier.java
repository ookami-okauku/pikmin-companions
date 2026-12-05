package com.pikmin.companions;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

// ピクミンのアイテム拾い(ピクミン1匹ごとに1つ)。
// 解散中で戦う相手がいないピクミンが、まわりの落ちているアイテムを拾って、
// 持ち主のところまで運ぶ(着いたら持ち物へ、入らなければ足元に落とす)。
// 拾っている間(アイテムへ向かう・運ぶ)は戦わない。ピクミンホイッスルなどで連れ歩きに戻ると、持っているものはその場に落とす
public class ItemCarrier {

    // ★拾いに行く範囲: ピクミンのまわり、このブロック以内の落ちているアイテム
    private static final double SEARCH_RANGE = 8.0D;
    // ★整地で出たアイテム(整地が終わったあと)は、もっと遠くまで拾いに行く(範囲が最大32×32なので)
    private static final double LEVELING_SEARCH_RANGE = 24.0D;
    // ★回収役(整地・木こり)がアイテムを探す広さ(ブロック。範囲の大きさに合わせて広め)
    private static final double COLLECTOR_SEARCH_RANGE = 48.0D;
    // ★持ち主から、このブロックより遠いアイテムは拾わない
    private static final double OWNER_RANGE = 32.0D;
    // ★1匹が運べる量(スタックの数)。紫ピクミンだけ10倍(ユーザーの指定)
    // (オッチンは OatchiEntity.CARRY_STACKS)
    public static final int NORMAL_STACKS = 1;
    public static final int PURPLE_STACKS = 10;
    // ★アイテムを探す間かく(tick。20 = 1秒)
    private static final int SEARCH_INTERVAL = 20;
    // ★アイテム・持ち主のところまで歩く速さ(歩く速さの何倍か)
    private static final double MOVE_SPEED = 1.2D;
    // ★アイテムを拾える距離(当たり判定をこれだけ広げて、アイテムに触れたら拾う)
    private static final double PICK_REACH = 0.8D;
    // ★持ち主に渡せる距離(ブロック)
    private static final double DELIVER_DISTANCE = 2.0D;
    // ★アイテムへ、この時間(tick)たってもたどり着けなければ、あきらめる(200 = 10秒)
    private static final int GIVE_UP_TICKS = 200;
    // ★道探しが終わっても届かないとき、この距離(ブロック)以内なら、残りを直接歩く
    private static final double DIRECT_WALK_DISTANCE = 4.0D;
    // ★道を探し直す間かく(tick)
    private static final int REPATH_TICKS = 10;
    // ★あきらめたアイテムを、覚えておく数(多すぎないように)
    private static final int MAX_IGNORED = 16;
    // 運んでいる物を保存するときの名前
    private static final String SAVE_KEY = "PikminCarried";
    private static final String SAVE_LEVELING_KEY = "PikminCarriedLeveling";
    // ★チェストに入れられる距離(ピクミンの真ん中からチェストの真ん中まで、ブロック)
    private static final double CHEST_DELIVER_DISTANCE = 2.0D;
    // ★この時間(tick)たってもチェストにたどり着けなければ、その場に置く(600 = 30秒)
    private static final int CHEST_GIVE_UP_TICKS = 600;
    // チェストに入りきらなかった・たどり着けなかったアイテムのしるし(ピクミンがまた拾って持ち主へ運ばないように)
    public static final String CHEST_SPILL_KEY = "PikminLevelingSpill";

    // 拾う生き物(ピクミン・オッチン)。mob と collector は同じもの
    private final PathfinderMob mob;
    private final ItemCollector collector;
    // 運んでいるアイテム(サーバー側)
    private final List<ItemStack> carried = new ArrayList<>();
    // 拾いに向かっているアイテム(ほかのピクミンと取り合わないための目印にもなる)
    @Nullable
    private ItemEntity target = null;
    private int targetTicks = 0;
    private int searchCooldown = 0;
    // 指示されて拾いに行っている(ピクミンハンドでオッチンに指示)。拾ったら、近くの次のアイテムは探さずに戻る
    private boolean ordered = false;
    // たどり着けなかったアイテム(もう拾いに行かない)
    private final Set<UUID> ignored = new HashSet<>();
    // 整地で出たアイテムを運んでいる(届け先は、運んでいる間ずっと、持ち主の今の設定で決める。
    // ユーザーの指定: 杭で届け先を切りかえたら、運んでいる途中のピクミンも新しい届け先へ)
    private boolean levelingLoad = false;
    // 畑・牧場・木こりのものを運んでいる: 運ぶ先(つながっている倉庫か、前のしくみのチェスト。StorageData.Target)。
    // 倉庫なら、いちばん近いチェストへ歩き、倉庫全部のどこかに入れる。使えなくなっていたら持ち主へ
    @Nullable
    private StorageData.Target farmStore = null;
    private boolean farmLoad = false;
    // いま向かっているチェスト(null = 持ち主へ)。毎tick levelingLoad と持ち主の設定から決め直す
    @Nullable
    private net.minecraft.core.BlockPos deliverChest = null;
    private int chestTicks = 0;

    public <T extends PathfinderMob & ItemCollector> ItemCarrier(T mob) {
        this.mob = mob;
        this.collector = mob;
    }

    // ---- 状態 ----

    // 拾いに向かっている・運んでいる最中か(この間は戦わない)
    public boolean isBusy() {
        return !this.carried.isEmpty() || this.target != null;
    }

    public boolean isCarrying() {
        return !this.carried.isEmpty();
    }

    // 整地で出たアイテムを運んでいる途中か(回収役を数えるときに使う)
    public boolean isLevelingLoad() {
        return this.levelingLoad && !this.carried.isEmpty();
    }

    // まだ何も持たずに、アイテムへ向かっている最中か(トツゲキ笛のあと、連れ歩きに戻るのを待つときに使う)
    public boolean isHeadingToItem() {
        return this.carried.isEmpty() && this.target != null;
    }

    @Nullable
    public ItemEntity getTarget() {
        return this.target;
    }

    // いま向かっている相手: 運んでいる間は持ち主、拾いに向かっている間はそのアイテム(なければ null)。
    // 青ピクミンが水の中で泳いで向かうときに使う
    @Nullable
    public net.minecraft.world.entity.Entity getDestination() {
        if (!this.canWork()) {
            return null;
        }
        if (this.isCarrying()) {
            return this.deliverChest != null ? null : this.owner();
        }
        return this.target != null && this.target.isAlive() ? this.target : null;
    }

    private int capacity() {
        return this.collector.getCarryStacks();
    }

    // 持ち主(同じ世界にいるとき)
    @Nullable
    private Player owner() {
        return this.collector.getOwner();
    }

    // いま、拾い・運びを続けられる状態か(中身は、それぞれの ItemCollector.canCollectItems)
    private boolean canWork() {
        return this.mob.isAlive() && this.collector.canCollectItems()
                && (this.owner() != null || this.collector.worksWithoutOwner());   // 係は持ち主がいなくても
    }

    // 新しく拾い始められるか(上に加えて、戦う相手がいない)。
    // (ピクミンバックパックは、ユーザーの指定でなくした)
    private boolean canStart() {
        Player owner = this.owner();
        return this.canWork() && (owner != null ? !owner.isSpectator() : this.collector.worksWithoutOwner())
                && this.mob.getTarget() == null && !this.collector.isResting();
    }

    // いま、近くに拾えるアイテムがあれば、すぐ拾いに向かう(拾い始めたら true)。オッチンの移動の指示のあとに使う
    public boolean startNearbyItem() {
        if (this.isBusy()) {
            return true;
        }
        if (!this.canStart()) {
            return false;
        }
        ItemEntity item = this.findItem();
        if (item == null) {
            return false;
        }
        this.target = item;
        this.targetTicks = 0;
        this.searchCooldown = SEARCH_INTERVAL;
        return true;
    }

    // いま、拾いに行けるアイテムがまわりにあるか(整地で、次の範囲へ行く前に、終わった範囲のアイテムを運ぶため)
    public boolean hasItemToCollect() {
        return this.isBusy() || (this.canStart() && this.findItem() != null);
    }

    // 指示で、このアイテムを拾いに行く(ほかのピクミンが向かっていても、取りに行く)
    public void orderFetch(ItemEntity item) {
        this.dropAll();
        this.target = item;
        this.targetTicks = 0;
        this.ordered = true;
        this.ignored.remove(item.getUUID());
    }

    // 指示されて拾いに行っている・運んでいる最中か
    public boolean isOrdered() {
        return this.ordered && this.isBusy();
    }

    // ---- 毎tick(ピクミンの aiStep から、サーバー側で) ----

    public void tick() {
        if (this.isBusy() && !this.canWork()) {
            this.dropAll();   // 連れ歩きに戻った・パニックになった・倒れた など: 持っているものを、その場に落とす
        }
        if (this.target != null && (!this.target.isAlive() || this.target.getItem().isEmpty())) {
            this.target = null;   // ほかの人が拾った・消えた
        }
        if (this.searchCooldown > 0) {
            this.searchCooldown--;
        }
        if (!this.isBusy()) {
            this.ordered = false;   // 渡した・落とした・あきらめた: 指示は終わり
        }
    }

    // ---- 拾う ----

    // まわりの、拾いに行けるアイテムを探す(いちばん近いもの)
    @Nullable
    private ItemEntity findItem() {
        Player owner = this.owner();
        UUID ownerId = this.collector.getOwnerId();
        if (ownerId == null || (owner == null && !this.collector.worksWithoutOwner())) {
            return null;
        }
        ItemEntity best = null;
        double bestDist = Double.MAX_VALUE;
        // 整地で出たアイテムをチェストへ届けるか(届けるなら、持ち主の距離・持ち物の空きは見ない)
        boolean toChest = this.levelingChest(ownerId) != null;
        boolean residentFetch = this.collector.fetchesLevelingDrops();
        List<ItemEntity> items = this.mob.level().getEntitiesOfClass(ItemEntity.class,
                this.mob.getBoundingBox().inflate(Math.max(LEVELING_SEARCH_RANGE, COLLECTOR_SEARCH_RANGE)),
                e -> e.isAlive() && !e.hasPickUpDelay() && !e.getItem().isEmpty()
                        && !this.ignored.contains(e.getUUID())
                        // 整地の途中で出たものは、整地が終わるまで拾わない(回収役はすぐ拾う)
                        && (!LevelingArea.isHeldDrop(e) || this.collector.collectsFromArea(e))
                        && !e.getPersistentData().getBoolean(CHEST_SPILL_KEY)   // チェストのそばに置いたものは拾わない
                        && this.canTake(e.getItem())
                        && this.collector.acceptsItem(e)   // 係は、自分の畑・牧場の中のものだけ
                        && !this.isOtherFarmWork(e, ownerId)   // 畑の中のもの(収穫物)は、その畑の係だけが運ぶ(ユーザーの指定)
                        && ((toChest && isOwnLevelingDrop(e, ownerId))
                            || this.collector.collectsFromArea(e)   // 回収役の受け持ち(持ち主の距離・空きは見ない)
                            || this.areaChest(e, ownerId) != null   // 牧場・畑の中のもの(チェストへ運ぶ)
                            // 住人: 整地で出たもの(チェストへ、か、拠点の中にいる持ち主へ。持ち主の距離は見ない)
                            || (residentFetch && isOwnLevelingDrop(e, ownerId)
                                && (toChest || (owner != null && canReceive(owner, e.getItem()))))
                            || (owner != null && e.distanceToSqr(owner) <= OWNER_RANGE * OWNER_RANGE
                                && canReceive(owner, e.getItem()))));   // 持ち主が受け取れないものは、拾わない
        for (ItemEntity e : items) {
            double d = e.distanceToSqr(this.mob);
            double range = this.collector.collectsFromArea(e) || (residentFetch && isOwnLevelingDrop(e, ownerId))
                    ? COLLECTOR_SEARCH_RANGE   // 住人は拠点のどこからでも来られるように広め
                    : isOwnLevelingDrop(e, ownerId) ? LEVELING_SEARCH_RANGE : SEARCH_RANGE;
            if (d < bestDist && d <= range * range && !this.isClaimedByOther(e)) {
                best = e;
                bestDist = d;
            }
        }
        return best;
    }

    // 整地で出たアイテムの届け先のチェスト(届け先が持ち主・チェストがなくなったときは null)
    @Nullable
    private net.minecraft.core.BlockPos levelingChest(UUID owner) {
        if (!(this.mob.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return null;
        }
        return LevelingArea.get(level).deliveryChest(level, owner);
    }

    // 整地で出たアイテムを運んでいるとき、いまの届け先のチェストを決め直す(持ち主へなら null)。
    // チェストが変わったら、たどり着くまでの時間も数え直す
    private void updateLevelingChest(@Nullable UUID owner) {
        net.minecraft.core.BlockPos chest = this.levelingLoad && owner != null ? this.levelingChest(owner) : null;
        if (this.farmLoad && this.farmStore != null
                && this.mob.level() instanceof net.minecraft.server.level.ServerLevel level) {
            // 倉庫のチェスト: いま向かっているものがまだ使えればそのまま、なければいちばん近いもの(なくなっていたら持ち主へ)
            List<net.minecraft.core.BlockPos> chests = this.farmStore.chests(level, this.collector.getOwnerId());
            if (this.deliverChest != null && chests.contains(this.deliverChest)) {
                chest = this.deliverChest;
            } else if (!chests.isEmpty()) {
                chest = this.farmStore.nearest(level, this.collector.getOwnerId(), this.mob.position());
            }
        }
        if (!java.util.Objects.equals(chest, this.deliverChest)) {
            this.deliverChest = chest;
            this.chestTicks = 0;
        }
    }

    // そのアイテムが持ち主の牧場・畑・木こりの範囲の中に落ちていれば、その範囲の運ぶ先(倉庫・チェストが使えないときは null)
    @Nullable
    private StorageData.Target areaChest(ItemEntity item, UUID owner) {
        if (!(this.mob.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return null;
        }
        net.minecraft.core.BlockPos pos = item.blockPosition();
        for (PastureArea.Pasture p : PastureArea.get(level).getPastures(owner)) {
            if (p.box().contains(item.position()) && HomeBase.isActive(level, owner, p.minX(), p.minZ(), p.maxX(), p.maxZ())) {
                StorageData.Target t = StorageData.forPasture(level, owner, p);
                if (StorageData.usable(level, owner, t)) {
                    return t;
                }
            }
        }
        for (FarmArea.Farm f : FarmArea.get(level).getFarms(owner)) {
            if (f.contains(pos) && HomeBase.isActive(level, owner, f.minX(), f.minZ(), f.maxX(), f.maxZ())) {
                StorageData.Target t = StorageData.forFarm(level, owner, f);
                if (StorageData.usable(level, owner, t)) {
                    return t;
                }
            }
        }
        // 木こりの範囲(葉が消えて落ちた苗木・リンゴなど)
        for (LumberData.Forest f : LumberData.get(level).getForests(owner)) {
            if (f.box().contains(item.position()) && HomeBase.isActive(level, owner, f.minX(), f.minZ(), f.maxX(), f.maxZ())) {
                StorageData.Target t = StorageData.forForest(level, owner, f);
                if (StorageData.usable(level, owner, t)) {
                    return t;
                }
            }
        }
        return null;
    }

    // そのアイテムが持ち主の畑(動いているもの)の中に落ちていて、自分がその畑の係ではないか。
    // 畑の管理(収穫物を運ぶ)は畑の係だけの仕事なので、ほかのピクミン・オッチンは拾わない(ユーザーの指定)
    private boolean isOtherFarmWork(ItemEntity item, UUID owner) {
        if (!(this.mob.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return false;
        }
        net.minecraft.core.BlockPos pos = item.blockPosition();
        for (FarmArea.Farm f : FarmArea.get(level).getFarms(owner)) {
            if (f.contains(pos) && HomeBase.isActive(level, owner, f.minX(), f.minZ(), f.maxX(), f.maxZ())) {
                boolean myFarm = this.collector instanceof PikminEntity p && p.isWorker()
                        && p.getWorkKind() == PikminEntity.WORK_FARM && p.getWorkSite() == f.id();
                if (!myFarm) {
                    return true;
                }
            }
        }
        return false;
    }

    // 持ち主の整地で出たアイテムか(LevelingArea.HELD_KEY)
    private static boolean isOwnLevelingDrop(ItemEntity item, UUID owner) {
        net.minecraft.nbt.CompoundTag data = item.getPersistentData();
        return data.hasUUID(LevelingArea.HELD_KEY) && owner.equals(data.getUUID(LevelingArea.HELD_KEY));
    }

    // ほかのピクミン・オッチンが、そのアイテムを拾いに向かっているか
    private boolean isClaimedByOther(ItemEntity item) {
        for (PathfinderMob other : this.mob.level().getEntitiesOfClass(PathfinderMob.class,
                item.getBoundingBox().inflate(LEVELING_SEARCH_RANGE * 2.0D), o -> o != this.mob && o instanceof ItemCollector)) {
            if (((ItemCollector) other).getItemCarrier().getTarget() == item) {
                return true;
            }
        }
        return false;
    }

    // 持ち主の持ち物に、そのアイテムが少しでも入るか(マイクラが拾うときと同じ: 持ち物36マスと、同じアイテムが入ったオフハンド)。
    // どこにも入らないのに運ぶと、足元に落とす → また拾う、をくり返すため
    private static boolean canReceive(Player owner, ItemStack stack) {
        Inventory inv = owner.getInventory();
        for (ItemStack slot : inv.items) {
            if (hasRoom(slot, stack)) {
                return true;
            }
        }
        // オフハンドは、同じアイテムが入っているときだけ、拾ったものが足される(空いていても、拾ったものは入らない)
        ItemStack offhand = inv.offhand.get(0);
        return !offhand.isEmpty() && hasRoom(offhand, stack);
    }

    private static boolean hasRoom(ItemStack slot, ItemStack stack) {
        if (slot.isEmpty()) {
            return true;
        }
        return ItemStack.isSameItemSameTags(slot, stack) && slot.isStackable()
                && slot.getCount() < Math.min(slot.getMaxStackSize(), stack.getMaxStackSize());
    }

    // そのアイテムを、少しでも持てるか
    private boolean canTake(ItemStack stack) {
        for (ItemStack held : this.carried) {
            if (ItemStack.isSameItemSameTags(held, stack) && held.getCount() < held.getMaxStackSize()) {
                return true;
            }
        }
        return this.carried.size() < this.capacity();
    }

    // アイテムを拾う(持てる分だけ。残りは地面に残る)
    private void pickUp(ItemEntity item) {
        // 整地で出たアイテム: 届け先(持ち主かチェスト)は、運んでいる間に決める(updateLevelingChest)
        UUID owner = this.collector.getOwnerId();
        if (owner != null && isOwnLevelingDrop(item, owner)) {
            this.levelingLoad = true;
            this.updateLevelingChest(owner);
            this.collector.afterLevelingPickUp();
        } else if (owner != null && !this.levelingLoad) {
            // 持ち主の牧場・畑の中に落ちていたもの(卵・刈った毛・肉など): その牧場・畑のチェストへ(ユーザーの指定)
            StorageData.Target store = this.areaChest(item, owner);
            if (store != null && (!this.farmLoad || this.farmStore == null)) {
                this.farmLoad = true;
                this.farmStore = store;
                this.chestTicks = 0;
            }
        }
        ItemStack stack = item.getItem().copy();
        // まず、同じアイテムの山に足す
        for (ItemStack held : this.carried) {
            if (stack.isEmpty()) {
                break;
            }
            if (ItemStack.isSameItemSameTags(held, stack)) {
                int move = Math.min(stack.getCount(), held.getMaxStackSize() - held.getCount());
                held.grow(move);
                stack.shrink(move);
            }
        }
        // 残りは、新しい山として持つ(持てる山の数まで)
        while (!stack.isEmpty() && this.carried.size() < this.capacity()) {
            int move = Math.min(stack.getCount(), stack.getMaxStackSize());
            this.carried.add(stack.copyWithCount(move));
            stack.shrink(move);
        }
        if (stack.isEmpty()) {
            item.discard();
        } else {
            item.setItem(stack);
        }
        this.mob.level().playSound(null, this.mob.getX(), this.mob.getY(), this.mob.getZ(),
                SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.3F, 1.2F + this.mob.getRandom().nextFloat() * 0.4F);
        this.updateDisplay();
    }

    // 畑で収穫したものを、そのまま持つ(FarmGoal)。運べる量に関係なく全部持つ。
    // 運ぶ先は範囲の倉庫・チェスト(なければ・なくなっていたら持ち主)
    public void carryHarvest(List<ItemStack> drops, @Nullable StorageData.Target store) {
        for (ItemStack drop : drops) {
            if (drop.isEmpty()) {
                continue;
            }
            ItemStack stack = drop.copy();
            for (ItemStack held : this.carried) {
                if (ItemStack.isSameItemSameTags(held, stack)) {
                    int move = Math.min(stack.getCount(), held.getMaxStackSize() - held.getCount());
                    held.grow(move);
                    stack.shrink(move);
                }
            }
            if (!stack.isEmpty()) {
                this.carried.add(stack);
            }
        }
        if (!this.carried.isEmpty()) {
            this.farmLoad = true;
            this.farmStore = store;
            this.chestTicks = 0;
        }
        this.target = null;
        this.updateDisplay();
    }

    // ---- 渡す・落とす ----

    // 持ち主に渡す: 持ち物 → 入らなければ、持ち主の足元に落とす
    private void deliver(Player owner) {
        if (this.mob instanceof PikminEntity p) {
            HomeLog.recordDelivery(p, this.carried);   // きのうの成果(係が運んだもの)
        }
        for (ItemStack stack : this.carried) {
            owner.getInventory().add(stack);
            if (!stack.isEmpty()) {
                owner.drop(stack, false);
            }
        }
        this.carried.clear();
        this.target = null;
        this.deliverChest = null;
        this.levelingLoad = false;
        this.farmLoad = false;
        this.farmStore = null;
        this.mob.level().playSound(null, owner.getX(), owner.getY(), owner.getZ(),
                SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4F, 1.0F + this.mob.getRandom().nextFloat() * 0.4F);
        this.collector.afterDeliver();
        this.updateDisplay();
    }

    // チェストに入れる(入りきらない分は、チェストの上に置く)。チェストがなくなっていたら、その場に置く
    private void deliverToChest(net.minecraft.core.BlockPos pos) {
        net.minecraft.world.level.Level level = this.mob.level();
        net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(pos);
        net.minecraftforge.items.IItemHandler handler = be == null ? null
                : be.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
        // 倉庫へ運んだとき: そのチェストだけでなく、倉庫のチェスト全部のどこかに入れる(全部いっぱいなら、チェストの上に置く)
        if (handler != null && this.farmLoad && this.farmStore != null && this.farmStore.warehouse() != 0L
                && level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            net.minecraftforge.items.IItemHandler all = this.farmStore.handler(serverLevel, this.collector.getOwnerId());
            if (all != null) {
                handler = all;
            }
        }
        boolean spilled = false;
        if (this.mob instanceof PikminEntity p) {
            HomeLog.recordDelivery(p, this.carried);   // きのうの成果(係が運んだもの)
        }
        for (ItemStack stack : this.carried) {
            ItemStack rest = handler == null ? stack
                    : net.minecraftforge.items.ItemHandlerHelper.insertItemStacked(handler, stack, false);
            if (!rest.isEmpty()) {
                spilled = true;
                if (handler == null) {
                    spill(level, this.mob.getX(), this.mob.getY(), this.mob.getZ(), rest);
                } else {
                    spill(level, pos.getX() + 0.5D, pos.getY() + 1.1D, pos.getZ() + 0.5D, rest);
                }
            }
        }
        this.carried.clear();
        this.target = null;
        this.deliverChest = null;
        this.levelingLoad = false;
        this.farmLoad = false;
        this.farmStore = null;
        level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.4F,
                spilled ? 0.7F : 1.0F + this.mob.getRandom().nextFloat() * 0.4F);
        this.collector.afterDeliver();
        this.updateDisplay();
    }

    // チェストに入りきらない・たどり着けなかったものを置く(消えない・ピクミンがまた拾わない)
    private static void spill(net.minecraft.world.level.Level level, double x, double y, double z, ItemStack stack) {
        ItemEntity item = new ItemEntity(level, x, y, z, stack.copy());
        item.setDefaultPickUpDelay();
        item.setUnlimitedLifetime();
        item.getPersistentData().putBoolean(CHEST_SPILL_KEY, true);
        level.addFreshEntity(item);
    }

    // 持っているものを、その場に落とす(ピクミンホイッスル・死んだとき など)
    public void dropAll() {
        if (!this.mob.level().isClientSide) {
            for (ItemStack stack : this.carried) {
                if (!stack.isEmpty()) {
                    this.mob.spawnAtLocation(stack, 0.3F);
                }
            }
        }
        this.carried.clear();
        this.target = null;
        this.deliverChest = null;
        this.levelingLoad = false;
        this.farmLoad = false;
        this.farmStore = null;
        this.updateDisplay();
    }

    // 画面側に、持っているアイテムを知らせる(持つアニメ・アイテムの表示に使う)
    private void updateDisplay() {
        this.collector.setCarriedDisplay(this.carried.isEmpty() ? ItemStack.EMPTY : this.carried.get(0).copyWithCount(1));
    }

    // ---- 保存 ----

    public void save(CompoundTag tag) {
        if (this.carried.isEmpty()) {
            return;
        }
        ListTag list = new ListTag();
        for (ItemStack stack : this.carried) {
            list.add(stack.save(new CompoundTag()));
        }
        tag.put(SAVE_KEY, list);
        if (this.levelingLoad) {
            tag.putBoolean(SAVE_LEVELING_KEY, true);
        }
        if (this.farmLoad) {
            tag.putBoolean("PikminCarriedFarm", true);
            if (this.farmStore != null) {
                this.farmStore.save(tag, "PikminCarriedFarm");   // PikminCarriedFarmWarehouse / PikminCarriedFarmChest(前のセーブと同じ名前)
            }
        }
    }

    public void load(CompoundTag tag) {
        this.carried.clear();
        this.levelingLoad = tag.getBoolean(SAVE_LEVELING_KEY);
        this.farmLoad = tag.getBoolean("PikminCarriedFarm");
        this.farmStore = StorageData.Target.load(tag, "PikminCarriedFarm");
        this.deliverChest = null;   // 届け先は、運ぶときに決め直す
        ListTag list = tag.getList(SAVE_KEY, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            ItemStack stack = ItemStack.of(list.getCompound(i));
            if (!stack.isEmpty()) {
                this.carried.add(stack);
            }
        }
        this.updateDisplay();
    }

    // ---- 動き(Goal) ----

    // アイテムへ向かって拾い、持ち主のところへ運ぶ Goal
    public static class CollectGoal extends Goal {
        private final PathfinderMob mob;
        private final ItemCarrier carrier;
        private int repathTimer;

        public <T extends PathfinderMob & ItemCollector> CollectGoal(T mob) {
            this.mob = mob;
            this.carrier = mob.getItemCarrier();
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (this.carrier.isBusy()) {
                return this.carrier.canWork();   // 運んでいる・決まったアイテム(指示・startNearbyItem)へ向かう
            }
            if (this.carrier.searchCooldown > 0 || !this.carrier.canStart()) {
                return false;
            }
            this.carrier.searchCooldown = SEARCH_INTERVAL;
            ItemEntity item = this.carrier.findItem();
            if (item == null) {
                return false;
            }
            this.carrier.target = item;
            this.carrier.targetTicks = 0;
            return true;
        }

        @Override
        public boolean canContinueToUse() {
            return this.carrier.isBusy() && this.carrier.canWork();
        }

        @Override
        public void start() {
            this.repathTimer = 0;
            this.mob.setTarget(null);   // 拾っている間は、戦わない
        }

        @Override
        public void stop() {
            this.mob.getNavigation().stop();
            if (!this.carrier.isCarrying()) {
                this.carrier.target = null;
            }
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            this.mob.setTarget(null);

            // 拾いに向かっているアイテムがあれば、そこへ
            ItemEntity item = this.carrier.target;
            if (item != null && item.isAlive()) {
                this.mob.getLookControl().setLookAt(item, 30.0F, 30.0F);
                if (this.mob.getBoundingBox().inflate(PICK_REACH).intersects(item.getBoundingBox())) {
                    this.carrier.pickUp(item);
                    this.carrier.target = null;
                    if (this.carrier.ordered) {
                        // 指示されたアイテム: ほかは探さずに、持ち主のところへ戻る
                        this.carrier.collector.afterPickUp();
                        this.repathTimer = 0;
                        return;
                    }
                    // まだ持てる(紫ピクミン)なら、近くの次のアイテムへ
                    ItemEntity next = this.carrier.findItem();
                    if (next != null) {
                        this.carrier.target = next;
                        this.carrier.targetTicks = 0;
                    }
                    this.repathTimer = 0;
                    return;
                }
                if (++this.carrier.targetTicks > GIVE_UP_TICKS) {
                    // たどり着けない: あきらめて、もう拾いに行かない
                    if (this.carrier.ignored.size() >= MAX_IGNORED) {
                        this.carrier.ignored.clear();
                    }
                    this.carrier.ignored.add(item.getUUID());
                    this.carrier.target = null;
                    return;
                }
                this.walkTo(item);
                return;
            }
            this.carrier.target = null;

            // 持っていれば、持ち主のところへ運ぶ
            Player owner = this.carrier.owner();
            if (!this.carrier.isCarrying()) {
                return;
            }
            // 整地で出たアイテム(届け先がチェスト)・畑や牧場のもの: チェストへ運ぶ。届け先は毎tick、持ち主の今の設定で決め直す
            this.carrier.updateLevelingChest(this.carrier.collector.getOwnerId());
            if (this.carrier.deliverChest != null) {
                this.carryToChest(this.carrier.deliverChest);
                return;
            }
            if (owner == null) {
                return;   // 係で持ち主がいない: チェストがなければ持ったまま待つ
            }
            this.mob.getLookControl().setLookAt(owner, 30.0F, 30.0F);
            if (this.mob.distanceToSqr(owner) <= DELIVER_DISTANCE * DELIVER_DISTANCE) {
                this.carrier.deliver(owner);
                return;
            }
            this.walkTo(owner);
        }

        // チェストへ運ぶ。着いたら入れる。たどり着けないまま CHEST_GIVE_UP_TICKS たったら、その場に置く
        private void carryToChest(net.minecraft.core.BlockPos chest) {
            double cx = chest.getX() + 0.5D;
            double cy = chest.getY() + 0.5D;
            double cz = chest.getZ() + 0.5D;
            this.mob.getLookControl().setLookAt(cx, cy, cz);
            if (this.mob.distanceToSqr(cx, cy, cz) <= CHEST_DELIVER_DISTANCE * CHEST_DELIVER_DISTANCE) {
                this.carrier.deliverToChest(chest);
                return;
            }
            if (++this.carrier.chestTicks > CHEST_GIVE_UP_TICKS) {
                this.carrier.deliverToChest(this.mob.blockPosition());   // ここにはチェストがないので、その場に置く
                return;
            }
            boolean done = this.mob.getNavigation().isDone();
            if (--this.repathTimer <= 0 || done) {
                this.repathTimer = REPATH_TICKS;
                net.minecraft.world.level.pathfinder.Path path = this.mob.getNavigation().createPath(chest, 1);
                if (path != null) {
                    this.mob.getNavigation().moveTo(path, MOVE_SPEED);
                }
                done = this.mob.getNavigation().isDone();
            }
            if (done && this.mob.distanceToSqr(cx, cy, cz) <= DIRECT_WALK_DISTANCE * DIRECT_WALK_DISTANCE) {
                this.mob.getMoveControl().setWantedPosition(cx, chest.getY(), cz, MOVE_SPEED);
            }
        }

        // そこへ歩く。道探しは「そのブロックの近く(1ブロックくらい)」で着いたことになって止まってしまうので、
        // 道が終わっても届かないときは、残りを直接歩く(DismissedAttackGoal と同じやり方)
        private void walkTo(net.minecraft.world.entity.Entity to) {
            boolean done = this.mob.getNavigation().isDone();
            if (--this.repathTimer <= 0 || done) {
                this.repathTimer = REPATH_TICKS;
                this.mob.getNavigation().moveTo(to, MOVE_SPEED);
                done = this.mob.getNavigation().isDone();
            }
            if (done && this.mob.distanceToSqr(to) <= DIRECT_WALK_DISTANCE * DIRECT_WALK_DISTANCE) {
                this.mob.getMoveControl().setWantedPosition(to.getX(), to.getY(), to.getZ(), MOVE_SPEED);
            }
        }
    }
}
