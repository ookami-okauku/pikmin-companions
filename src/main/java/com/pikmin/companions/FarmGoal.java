package com.pikmin.companions;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.items.IItemHandler;

// 畑の仕事(ユーザーの指定: 収穫と植え直し)。持ち主の畑(FarmArea)のそばで解散しているピクミンが、実った作物を収穫する。
// ・小麦・ニンジン・ジャガイモ・ビートルートなど(CropBlock)・ネザーウォート: 実ったら収穫して、取れた種で植え直す
// ・スイカ・カボチャ: 茎についた実だけ取る(茎は残る)。サトウキビ: いちばん下の1段を残して取る(上から)。
// ・スイートベリー: 実だけ摘む(木は残る)
// 収穫したものはそのピクミンが持って、畑のチェスト(なければ持ち主)へ運ぶ(ItemCarrier.carryHarvest)。運んだあとは畑に戻る。
// 何も植わっていない耕地(ソウルサンド)には、畑のチェストの種・作物を取ってきて植える(ユーザーの指定。収穫のほうが先。
// となりと同じ作物を優先。チェストがない・植えられるものがないときは植えない)
public class FarmGoal extends Goal {

    // ★畑から、この距離(ブロック)以内で解散しているピクミンが手伝う
    private static final double WORK_MARGIN = 8.0D;
    // ★探す間かく(tick)。見つからなかったときは長めに待つ
    private static final int SEARCH_INTERVAL = 20;
    private static final int SEARCH_INTERVAL_IDLE = 60;
    // ★最後に収穫してから、この時間(tick)以内なら、畑から離れても(チェストへ運んだあとなど)畑へ戻る(600 = 30秒)
    private static final int RETURN_TICKS = 600;
    // ★収穫するまでの間(tick。着いてから、この時間たって収穫する)
    private static final int HARVEST_DELAY = 8;
    // ★届く距離(LevelingDigGoal と同じ)・立つ場所の高さの限り
    private static final double REACH_SIDE = 0.8D;
    private static final double REACH_DOWN = 0.6D;
    private static final double REACH_UP = 1.6D;
    private static final int REACH_HEIGHT = 2;
    // ★歩く速さ・道を探し直す間かく・あきらめるまで(tick)・あきらめた場所を忘れるまで(tick)
    private static final double MOVE_SPEED = 1.2D;
    private static final int REPATH_TICKS = 10;
    private static final int GIVE_UP_TICKS = 100;
    private static final int IGNORE_TICKS = 1200;
    // ★1回の探しで道を調べる候補の数
    private static final int PATH_CANDIDATES = 8;
    // ★スイートベリーの、摘んだときの数(育ちきり: 2〜3、その手前: 1〜2)
    private static final int BERRY_RIPE_MIN = 2;
    private static final int BERRY_HALF_MIN = 1;
    // ★チェストから取れる距離(ピクミンの真ん中からチェストの真ん中まで)
    private static final double CHEST_REACH = 2.0D;
    // 植える場所は、収穫のあと(並べる順に足す数)
    private static final double PLANT_ORDER_OFFSET = 1.0E7D;

    private enum Job { REPLANT, BREAK, PICK }

    private final PikminEntity pikmin;
    @Nullable
    private BlockPos target;
    @Nullable
    private FarmArea.Farm targetFarm;
    // 畑へ戻る途中の行き先(畑の真ん中)
    @Nullable
    private BlockPos returnTo;
    private long lastWorkTime = -1000000L;
    @Nullable
    private FarmArea.Farm lastFarm;
    private long nextSearchTime;
    private int repathTimer;
    private int walkTicks;
    private int harvestTimer;
    private final Map<Long, Long> ignored = new HashMap<>();
    // 植える仕事か(target は植える空いたマス)と、持っている種(空ならチェストへ取りに行く)
    private boolean planting;
    private boolean foundPlant;
    private ItemStack held = ItemStack.EMPTY;

    public FarmGoal(PikminEntity pikmin) {
        this.pikmin = pikmin;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    // 手伝える状態か(持ち主の UUID を返す)。係(畑の係)は、持ち主がいなくても働く。牧場の係は畑を手伝わない
    @Nullable
    private java.util.UUID workOwner() {
        if (!(this.pikmin.level() instanceof ServerLevel level) || CaveTravel.isCave(level)) {
            return null;
        }
        if (!this.pikmin.isDismissed() || !this.pikmin.canCollectItems() || this.pikmin.getTarget() != null
                || this.pikmin.getItemCarrier().isBusy()) {
            return null;
        }
        if (this.pikmin.isWorker()) {
            return this.pikmin.getWorkKind() == PikminEntity.WORK_FARM ? this.pikmin.getOwnerUUID() : null;
        }
        if (!this.pikmin.isWorker()) {
            return null;   // 畑の仕事は係だけ(ユーザーの指定: 解散中のピクミンはしない)
        }
        if (this.pikmin.isResident()) {
            return null;   // 係でない住人は、拠点で自由に暮らす
        }
        Player owner = this.pikmin.getOwner();
        return owner == null || owner.isSpectator() ? null : owner.getUUID();
    }

    // 係の畑(係でなければ null)
    @Nullable
    private FarmArea.Farm workerFarm(ServerLevel level, java.util.UUID owner) {
        if (!this.pikmin.isWorker()) {
            return null;
        }
        long site = this.pikmin.getWorkSite();
        for (FarmArea.Farm f : FarmArea.get(level).getFarms(owner)) {
            if (f.id() == site && HomeBase.isActive(level, owner, f.minX(), f.minZ(), f.maxX(), f.maxZ())) {
                return f;   // 拠点の外の畑は止まる(ユーザーの指定)
            }
        }
        return null;
    }

    // いちばん近い、そばにある畑(係は自分の畑だけ)
    @Nullable
    private FarmArea.Farm nearFarm(ServerLevel level, java.util.UUID owner) {
        if (this.pikmin.isWorker()) {
            FarmArea.Farm mine = this.workerFarm(level, owner);
            return mine != null && mine.isNear(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), WORK_MARGIN)
                    ? mine : null;
        }
        FarmArea.Farm best = null;
        double bestDist = Double.MAX_VALUE;
        for (FarmArea.Farm f : FarmArea.get(level).getFarms(owner)) {
            if (f.isNear(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), WORK_MARGIN)
                    && HomeBase.isActive(level, owner, f.minX(), f.minZ(), f.maxX(), f.maxZ())) {
                double d = f.distanceTo(this.pikmin.getX(), this.pikmin.getZ());
                if (d < bestDist) {
                    best = f;
                    bestDist = d;
                }
            }
        }
        return best;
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
        java.util.UUID owner = this.workOwner();
        if (owner == null) {
            if (!this.held.isEmpty() && this.calledAway()) {
                this.dropHeld();   // 種を持ったまま呼ばれた(笛 など)
            }
            return false;
        }
        ServerLevel level = (ServerLevel) this.pikmin.level();
        FarmArea.Farm farm = this.nearFarm(level, owner);
        if (farm == null) {
            // 係: 自分の畑へ、いつでも戻る
            FarmArea.Farm mine = this.workerFarm(level, owner);
            if (mine != null) {
                this.returnTo = mine.center();
                return true;
            }
            // 畑から離れている: さっきまで収穫していたなら、その畑へ戻る(まわりに運ぶアイテムがあれば、そちらが先)
            if (this.lastFarm != null && now - this.lastWorkTime <= RETURN_TICKS
                    && FarmArea.get(level).getFarms(owner).stream().anyMatch(f -> f.id() == this.lastFarm.id())
                    && !this.pikmin.getItemCarrier().hasItemToCollect()) {
                this.returnTo = this.lastFarm.center();
                return true;
            }
            return false;
        }
        BlockPos pos = this.findTarget(level, farm);
        if (pos == null) {
            this.nextSearchTime = now + SEARCH_INTERVAL_IDLE;
            return false;
        }
        this.target = pos;
        this.targetFarm = farm;
        this.planting = this.foundPlant;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        java.util.UUID owner = this.workOwner();
        if (owner == null || this.pikmin.isRestTime()) {   // 夕方・夜は休む
            return false;
        }
        if (this.returnTo != null) {
            return this.walkTicks < GIVE_UP_TICKS * 6
                    && this.nearFarm((ServerLevel) this.pikmin.level(), owner) == null;
        }
        return this.target != null;
    }

    @Override
    public void start() {
        this.pikmin.setLevelingDigPos(this.target);
        this.repathTimer = 0;
        this.walkTicks = 0;
        this.harvestTimer = HARVEST_DELAY;
        if (!this.held.isEmpty()) {
            this.pikmin.setCarriedDisplay(this.held.copyWithCount(1));   // 運んだあとで消えた表示を戻す
        }
    }

    @Override
    public void stop() {
        this.pikmin.getNavigation().stop();
        this.pikmin.setLevelingDigPos(null);
        this.target = null;
        this.targetFarm = null;
        this.returnTo = null;
        this.planting = false;
        if (!this.held.isEmpty() && this.calledAway()) {
            this.dropHeld();
        }
    }

    // 畑の仕事から呼ばれていなくなった(連れ歩きに戻った・持ち主がいない)。収穫物を運んでいる間などは、ちがう
    private boolean calledAway() {
        return !this.pikmin.isDismissed() || (this.pikmin.getOwner() == null && !this.pikmin.isWorker());
    }

    // 持っている種を、その場に落とす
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
            this.walkTicks++;
            if (--this.repathTimer <= 0 || this.pikmin.getNavigation().isDone()) {
                this.repathTimer = REPATH_TICKS;
                this.pikmin.getNavigation().moveTo(this.returnTo.getX() + 0.5D, this.returnTo.getY(),
                        this.returnTo.getZ() + 0.5D, MOVE_SPEED);
            }
            return;
        }
        BlockPos pos = this.target;
        if (pos == null) {
            return;
        }
        if (this.planting) {
            this.tickPlant(level, pos);
            return;
        }
        if (jobAt(level, pos, level.getBlockState(pos)) == null) {
            this.target = null;   // ほかで収穫された・こわれた
            return;
        }
        this.pikmin.getLookControl().setLookAt(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        if (this.canReach(pos)) {
            this.pikmin.getNavigation().stop();
            if (--this.harvestTimer <= 0) {
                this.harvest(level, pos);
            }
            return;
        }
        this.walkToward(level, pos);
    }

    // そこへ歩く(着かないまま GIVE_UP_TICKS たったら、その場所はあきらめる)
    private void walkToward(ServerLevel level, BlockPos pos) {
        if (++this.walkTicks > GIVE_UP_TICKS) {
            this.ignored.put(pos.asLong(), level.getGameTime() + IGNORE_TICKS);
            this.target = null;
            return;
        }
        if (--this.repathTimer <= 0 || this.pikmin.getNavigation().isDone()) {
            this.repathTimer = REPATH_TICKS;
            BlockPos spot = this.standSpot(level, pos);
            Path path = spot == null ? null : this.pikmin.getNavigation().createPath(spot, 1);
            if (path != null) {
                this.pikmin.getNavigation().moveTo(path, MOVE_SPEED);
            }
            if (this.pikmin.getNavigation().isDone()) {
                BlockPos to = spot != null ? spot : pos;
                this.pikmin.getMoveControl().setWantedPosition(to.getX() + 0.5D, to.getY(), to.getZ() + 0.5D, MOVE_SPEED);
            }
        }
    }

    // ---- 植える ----

    private void tickPlant(ServerLevel level, BlockPos pos) {
        FarmArea.Farm farm = this.targetFarm;
        if (farm == null || !isPlantSpot(level, pos)) {
            this.target = null;   // ほかで植えられた・こわれた
            return;
        }
        if (this.held.isEmpty()) {
            // 畑の倉庫(いちばん近いチェスト)へ、種を取りに行く。倉庫なら、倉庫全部の中から取れる
            java.util.UUID storeOwner = this.pikmin.getOwnerUUID();
            StorageData.Target store = StorageData.forFarm(level, storeOwner, farm);
            BlockPos chest = store == null ? null : store.nearest(level, storeOwner, this.pikmin.position());
            IItemHandler h = chest == null ? null : store.handler(level, storeOwner);
            if (h == null) {
                this.target = null;
                return;
            }
            double cx = chest.getX() + 0.5D, cy = chest.getY() + 0.5D, cz = chest.getZ() + 0.5D;
            this.pikmin.getLookControl().setLookAt(cx, cy, cz);
            if (this.pikmin.distanceToSqr(cx, cy, cz) <= CHEST_REACH * CHEST_REACH) {
                Item seed = chooseSeed(level, pos, seedsFor(farm, seedsIn(h)));
                this.held = seed == null ? ItemStack.EMPTY : take(h, seed);
                if (this.held.isEmpty()) {
                    this.target = null;
                    return;
                }
                this.pikmin.setCarriedDisplay(this.held.copyWithCount(1));
                this.pikmin.swing(InteractionHand.MAIN_HAND);
                this.walkTicks = 0;
                this.repathTimer = 0;
                return;
            }
            this.walkToward(level, chest);
            if (this.target == null) {
                this.ignored.remove(chest.asLong());
            }
            return;
        }
        this.pikmin.getLookControl().setLookAt(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        if (this.canReach(pos)) {
            this.pikmin.getNavigation().stop();
            if (--this.harvestTimer <= 0) {
                this.plant(level, pos);
            }
            return;
        }
        this.walkToward(level, pos);
    }

    // 持っている種を植える(育たない場所なら植えずに、次を探す)
    private void plant(ServerLevel level, BlockPos pos) {
        this.target = null;
        this.harvestTimer = HARVEST_DELAY;
        if (!(this.held.getItem() instanceof net.minecraft.world.item.BlockItem blockItem)) {
            this.dropHeld();
            return;
        }
        BlockState state = blockItem.getBlock().defaultBlockState();
        if (!state.canSurvive(level, pos)) {
            this.ignored.put(pos.asLong(), level.getGameTime() + IGNORE_TICKS);
            return;
        }
        level.setBlock(pos, state, 3);
        level.playSound(null, pos, state.getSoundType(level, pos, this.pikmin).getPlaceSound(), SoundSource.BLOCKS, 0.8F, 1.0F);
        this.pikmin.triggerAnim("attack_controller", "attack");
        this.pikmin.swing(InteractionHand.MAIN_HAND);
        this.held.shrink(1);
        if (this.held.isEmpty()) {
            this.held = ItemStack.EMPTY;
            this.pikmin.setCarriedDisplay(ItemStack.EMPTY);
        }
        this.lastWorkTime = level.getGameTime();
        this.lastFarm = this.targetFarm;
        this.nextSearchTime = 0;
    }

    // 何も植わっていない耕地(ソウルサンド)の上の空いたマスか
    private static boolean isPlantSpot(ServerLevel level, BlockPos pos) {
        if (!level.getBlockState(pos).isAir()) {
            return false;
        }
        BlockState below = level.getBlockState(pos.below());
        return below.is(Blocks.FARMLAND) || below.is(Blocks.SOUL_SAND);
    }

    // 植えられるアイテムか(作物・茎・ネザーウォートになるもの)
    private static boolean isSeed(ItemStack stack) {
        if (!(stack.getItem() instanceof net.minecraft.world.item.BlockItem blockItem)) {
            return false;
        }
        Block block = blockItem.getBlock();
        return block instanceof CropBlock || block instanceof net.minecraft.world.level.block.StemBlock
                || block instanceof NetherWartBlock;
    }

    // チェストの中の、植えられるアイテム(種類ごとに1つ)
    private static List<Item> seedsIn(IItemHandler h) {
        List<Item> list = new ArrayList<>();
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack stack = h.getStackInSlot(i);
            if (isSeed(stack) && !list.contains(stack.getItem())) {
                list.add(stack.getItem());
            }
        }
        return list;
    }

    // 畑で植える作物が決めてあれば、それだけ(なければチェストのもの全部)
    private static List<Item> seedsFor(FarmArea.Farm farm, List<Item> seeds) {
        Item crop = farm.cropItem();
        if (crop == null) {
            return seeds;
        }
        return seeds.contains(crop) ? List.of(crop) : List.of();
    }

    // そのマスに植えるもの: となりに植わっている作物と同じものを優先。なければ、そこで育つもの
    @Nullable
    private static Item chooseSeed(ServerLevel level, BlockPos pos, List<Item> seeds) {
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            Block neighbor = level.getBlockState(pos.relative(dir)).getBlock();
            for (Item seed : seeds) {
                if (((net.minecraft.world.item.BlockItem) seed).getBlock() == neighbor
                        && neighbor.defaultBlockState().canSurvive(level, pos)) {
                    return seed;
                }
            }
        }
        for (Item seed : seeds) {
            if (((net.minecraft.world.item.BlockItem) seed).getBlock().defaultBlockState().canSurvive(level, pos)) {
                return seed;
            }
        }
        return null;
    }

    @Nullable
    private static IItemHandler handler(ServerLevel level, BlockPos chest) {
        if (!level.isLoaded(chest)) {
            return null;
        }
        net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(chest);
        return be == null ? null : be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
    }

    // チェストから、そのアイテムを1個取る
    private static ItemStack take(IItemHandler h, Item item) {
        for (int i = 0; i < h.getSlots(); i++) {
            if (h.getStackInSlot(i).is(item)) {
                ItemStack got = h.extractItem(i, 1, false);
                if (!got.isEmpty()) {
                    return got;
                }
            }
        }
        return ItemStack.EMPTY;
    }

    // ---- 収穫 ----

    private void harvest(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        Job job = jobAt(level, pos, state);
        Player owner = this.pikmin.getOwner();   // 係のときは、いないこともある
        FarmArea.Farm farm = this.targetFarm;
        this.target = null;
        if (job == null || farm == null) {
            return;
        }
        // 持ち主が壊したのと同じように、土地の保護を守る
        if (owner instanceof ServerPlayer serverOwner && (!level.mayInteract(serverOwner, pos)
                || (job != Job.PICK && MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, serverOwner))))) {
            this.ignored.put(pos.asLong(), level.getGameTime() + IGNORE_TICKS);
            return;
        }
        this.pikmin.triggerAnim("attack_controller", "attack");
        this.pikmin.swing(InteractionHand.MAIN_HAND);
        List<ItemStack> drops = new ArrayList<>();
        switch (job) {
            case REPLANT -> {
                drops.addAll(Block.getDrops(state, level, pos, null, this.pikmin, ItemStack.EMPTY));
                Item seed = state.getBlock().getCloneItemStack(level, pos, state).getItem();
                level.destroyBlock(pos, false, this.pikmin);
                // 取れたものから種を1つ使って、植え直す
                for (ItemStack drop : drops) {
                    if (!drop.isEmpty() && drop.is(seed)) {
                        drop.shrink(1);
                        level.setBlock(pos, state.getBlock().defaultBlockState(), 3);
                        level.playSound(null, pos, state.getSoundType(level, pos, this.pikmin).getPlaceSound(),
                                SoundSource.BLOCKS, 0.7F, 1.0F);
                        break;
                    }
                }
            }
            case BREAK -> {
                drops.addAll(Block.getDrops(state, level, pos, null, this.pikmin, ItemStack.EMPTY));
                level.destroyBlock(pos, false, this.pikmin);
            }
            case PICK -> {
                int age = state.getValue(SweetBerryBushBlock.AGE);
                int count = (age >= 3 ? BERRY_RIPE_MIN : BERRY_HALF_MIN) + level.getRandom().nextInt(2);
                drops.add(new ItemStack(net.minecraft.world.item.Items.SWEET_BERRIES, count));
                level.setBlock(pos, state.setValue(SweetBerryBushBlock.AGE, 1), 2);
                level.playSound(null, pos, SoundEvents.SWEET_BERRY_BUSH_PICK_BERRIES, SoundSource.BLOCKS, 1.0F,
                        0.8F + level.getRandom().nextFloat() * 0.4F);
            }
        }
        drops.removeIf(ItemStack::isEmpty);
        this.lastWorkTime = level.getGameTime();
        this.lastFarm = farm;
        if (!drops.isEmpty()) {
            this.pikmin.getItemCarrier().carryHarvest(drops,
                    StorageData.forFarm(level, this.pikmin.getOwnerUUID(), farm));   // 運ぶのは ItemCarrier.CollectGoal
        }
        this.nextSearchTime = 0;
    }

    // その場所の仕事(なければ null)
    @Nullable
    private static Job jobAt(ServerLevel level, BlockPos pos, BlockState state) {
        Block block = state.getBlock();
        if (block instanceof CropBlock crop) {
            return crop.isMaxAge(state) ? Job.REPLANT : null;
        }
        if (block instanceof NetherWartBlock) {
            return state.getValue(NetherWartBlock.AGE) >= NetherWartBlock.MAX_AGE ? Job.REPLANT : null;
        }
        if (block instanceof SweetBerryBushBlock) {
            return state.getValue(SweetBerryBushBlock.AGE) >= 2 ? Job.PICK : null;
        }
        if (state.is(Blocks.SUGAR_CANE)) {
            return level.getBlockState(pos.below()).is(Blocks.SUGAR_CANE) ? Job.BREAK : null;   // いちばん下は残す
        }
        if (state.is(Blocks.MELON) || state.is(Blocks.PUMPKIN)) {
            return hasStemPointing(level, pos) ? Job.BREAK : null;   // 茎についた実だけ(飾りのカボチャはとらない)
        }
        return null;
    }

    // となりに、この実のほうを向いた茎があるか
    private static boolean hasStemPointing(ServerLevel level, BlockPos pos) {
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockState side = level.getBlockState(pos.relative(dir));
            if (side.getBlock() instanceof AttachedStemBlock
                    && side.getValue(AttachedStemBlock.FACING) == dir.getOpposite()) {
                return true;
            }
        }
        return false;
    }

    // ---- 探す ----

    @Nullable
    private BlockPos findTarget(ServerLevel level, FarmArea.Farm farm) {
        long now = level.getGameTime();
        this.ignored.values().removeIf(until -> until < now);
        // ほかのピクミンが向かっている場所(1か所に1匹)
        Set<BlockPos> claimed = new HashSet<>();
        for (PikminEntity other : level.getEntitiesOfClass(PikminEntity.class,
                new AABB(farm.minX(), farm.yMin(), farm.minZ(), farm.maxX() + 1, farm.yMax() + 1, farm.maxZ() + 1).inflate(16.0D),
                p -> p != this.pikmin && p.getLevelingDigPos() != null)) {
            claimed.add(other.getLevelingDigPos());
        }
        List<BlockPos> found = new ArrayList<>();
        Set<BlockPos> plantSpots = new HashSet<>();
        // 植えられるか: 畑のチェストに植えられるものがあるとき(持っていれば、それで)
        List<Item> seeds = new ArrayList<>();
        if (!this.held.isEmpty()) {
            seeds.add(this.held.getItem());
        } else {
            StorageData.Target store = StorageData.forFarm(level, this.pikmin.getOwnerUUID(), farm);
            IItemHandler h = store == null ? null : store.handler(level, this.pikmin.getOwnerUUID());
            if (h != null) {
                seeds = seedsFor(farm, seedsIn(h));
            }
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = farm.minX(); x <= farm.maxX(); x++) {
            for (int z = farm.minZ(); z <= farm.maxZ(); z++) {
                int skipUntil = Integer.MIN_VALUE;
                for (int y = farm.yMin(); y <= farm.yMax(); y++) {
                    // 空気だけの区切りは飛ばす(範囲の高さを高くしても重くならないように)。区切りのいちばん下だけは、
                    // 下の区切りの耕地の上(植える所)かもしれないので調べる
                    if (y <= skipUntil) {
                        continue;
                    }
                    if (((y & 15) == 0 || y == farm.yMin()) && AreaHeight.sectionOnlyAir(level, x, y, z)) {
                        skipUntil = y | 15;
                        if ((y & 15) != 0) {
                            continue;
                        }
                    }
                    m.set(x, y, z);
                    if (!level.isLoaded(m) || this.ignored.containsKey(m.asLong()) || claimed.contains(m)) {
                        continue;
                    }
                    // 種を持っているときは、先に植える(収穫は、植えてから)
                    if (this.held.isEmpty() && jobAt(level, m, level.getBlockState(m)) != null
                            && this.standSpot(level, m) != null) {
                        found.add(m.immutable());
                    } else if (!seeds.isEmpty() && isPlantSpot(level, m) && chooseSeed(level, m, seeds) != null
                            && this.standSpot(level, m) != null) {
                        BlockPos spot = m.immutable();
                        found.add(spot);
                        plantSpots.add(spot);
                    }
                }
            }
        }
        // 高いものから(サトウキビは上から)、近いもの
        found.sort(java.util.Comparator.comparingDouble(p -> (plantSpots.contains(p) ? PLANT_ORDER_OFFSET : 0.0D)
                - p.getY() * 1000.0D + p.distToCenterSqr(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ())));
        int tries = PATH_CANDIDATES;
        for (BlockPos pos : found) {
            this.foundPlant = plantSpots.contains(pos);
            if (this.canReach(pos)) {
                return pos;
            }
            if (tries-- <= 0) {
                break;
            }
            BlockPos spot = this.standSpot(level, pos);
            Path path = spot == null ? null : this.pikmin.getNavigation().createPath(spot, 1);
            if (path != null && path.canReach()) {
                return pos;
            }
            this.ignored.put(pos.asLong(), now + IGNORE_TICKS);
        }
        return null;
    }

    // そこで仕事をするときに立つ場所。作物のように通れるもので、下が固ければ、そのマス。
    // ほかは、横の空いている所の下の地面(高さ REACH_HEIGHT 以内)。いちばん近いもの
    @Nullable
    private BlockPos standSpot(ServerLevel level, BlockPos pos) {
        BlockPos below = pos.below();
        BlockState here = level.getBlockState(pos);
        // スイートベリーの木の中に入るとダメージを受けるので、横から摘む
        if (here.getCollisionShape(level, pos).isEmpty() && !(here.getBlock() instanceof SweetBerryBushBlock)
                && !level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
            return pos;
        }
        int limit = REACH_HEIGHT + (int) Math.ceil(this.pikmin.getLevelingReachExtraDown());
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos.MutableBlockPos m = pos.relative(dir).mutable();
            if (!level.getBlockState(m).getCollisionShape(level, m).isEmpty()) {
                continue;
            }
            for (int i = 0; i <= limit; i++) {
                m.move(Direction.DOWN);
                if (!level.getBlockState(m).getCollisionShape(level, m).isEmpty()) {
                    BlockPos stand = m.above();
                    if (pos.getY() - stand.getY() <= limit) {
                        double d = this.pikmin.distanceToSqr(stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D);
                        if (d < bestDist) {
                            best = stand;
                            bestDist = d;
                        }
                    }
                    break;
                }
            }
        }
        return best;
    }

    private boolean canReach(BlockPos pos) {
        AABB box = this.pikmin.getBoundingBox();
        double down = REACH_DOWN + this.pikmin.getLevelingReachExtraDown();
        AABB reach = new AABB(box.minX - REACH_SIDE, box.minY - down, box.minZ - REACH_SIDE,
                box.maxX + REACH_SIDE, box.maxY + REACH_UP, box.maxZ + REACH_SIDE);
        return reach.intersects(new AABB(pos));
    }
}
