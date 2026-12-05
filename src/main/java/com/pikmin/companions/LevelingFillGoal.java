package com.pikmin.companions;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

// 整地の埋め立て(ユーザーの指定。LevelingArea.Mode.FILL): 持ち主の作業中の範囲が埋め立てのとき、そのそばで解散しているピクミンが、
// 届け先のチェストから埋め立て用のブロック(タグ fill_materials)を1個取って運び、杭の地面より低いくぼみ・穴に、下から置いていく。
// ・届け先のチェストを決めていなければ埋めない(お知らせを出す)。チェストに使えるブロックがなければ、お知らせを出して待つ
// ・水・溶岩の中は埋めない(ピクミンがおぼれるので。水・溶岩の始末はあとで)
// ・置いたブロックは「プレイヤーが置いた」にはしない
public class LevelingFillGoal extends Goal {

    // ★範囲から、この距離(ブロック)以内で解散しているピクミンが手伝う(LevelingDigGoal と同じ)
    private static final double WORK_MARGIN = 8.0D;
    // ★埋める場所を探す間かく(tick)。なかったときは長めに待つ
    private static final int SEARCH_INTERVAL = 20;
    private static final int SEARCH_INTERVAL_IDLE = 40;
    // ★チェストから取れる距離(ピクミンの真ん中からチェストの真ん中まで)
    private static final double CHEST_REACH = 2.0D;
    // ★チェストが範囲から離れていても取りに行く、いちばん遠い距離(ブロック。これより遠いチェストは、ここまでしか追わない)
    private static final double MAX_CHEST_DISTANCE = 64.0D;
    // ★チェストへ取りに行くとき、この時間(tick)たっても着かなければ、あきらめる(600 = 30秒。離れたチェストでも着けるように長め)
    private static final int CHEST_GIVE_UP_TICKS = 600;
    // ★置ける距離: ピクミンの体の箱を、横・下・上にこれだけ広げて、置く場所に触れたら
    private static final double REACH_SIDE = 0.8D;
    private static final double REACH_DOWN = 1.2D;
    private static final double REACH_UP = 1.6D;
    // ★歩く速さと、道を探し直す間かく
    private static final double MOVE_SPEED = 1.2D;
    private static final int REPATH_TICKS = 10;
    // ★チェスト・置く場所に、この時間(tick)たっても着かなければ、あきらめる(200 = 10秒)。置く場所は60秒あきらめる
    private static final int GIVE_UP_TICKS = 200;
    private static final int IGNORE_TICKS = 1200;
    // ★1回の探しで道を調べる候補の数
    private static final int PATH_CANDIDATES = 8;
    // ★置く場所にいる手が空いたピクミンに「どいて」と言う間かく(tick)と、跳ねる強さ(横・上)
    private static final int SHOO_INTERVAL = 10;
    private static final double SHOO_HOP_SIDE = 0.25D;
    private static final double SHOO_HOP_UP = 0.45D;

    private final PikminEntity pikmin;
    // 運んでいる埋め立て用のブロック(空ならチェストへ取りに行く)
    private ItemStack held = ItemStack.EMPTY;
    // 置く場所(ほかのピクミンと取り合わないように PikminEntity.levelingDigPos にも入れる)
    @Nullable
    private BlockPos target;
    private long nextSearchTime;
    private int repathTimer;
    private int walkTicks;
    private boolean nothingLeft;
    private final Map<Long, Long> ignored = new HashMap<>();
    private int shooTimer;

    public LevelingFillGoal(PikminEntity pikmin) {
        this.pikmin = pikmin;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    // 埋め立てを手伝える状態か(作業中の範囲が埋め立てで、そばにいる)。範囲を返す
    @Nullable
    private LevelingArea.Area fillArea() {
        if (!(this.pikmin.level() instanceof ServerLevel level) || CaveTravel.isCave(level)) {
            return null;
        }
        if (!this.pikmin.isDismissed() || this.pikmin.isWorker() || !this.pikmin.canCollectItems()
                || this.pikmin.getTarget() != null || this.pikmin.getItemCarrier().isBusy()) {
            return null;
        }
        Player owner = this.pikmin.getOwner();
        if (owner == null || owner.isSpectator()) {
            return null;
        }
        LevelingArea data = LevelingArea.get(level);
        LevelingArea.Area area = data.getArea(owner.getUUID());
        if (area == null || area.mode() != LevelingArea.Mode.FILL
                || !LevelingArea.canHelp(this.pikmin, level, owner.getUUID(), area)) {   // 係でない住人は、拠点の中の範囲だけ
            return null;
        }
        double margin = WORK_MARGIN;
        if (!this.held.isEmpty() || this.target != null) {
            // 作業中(チェストへ取りに行く・ブロックを運ぶ): チェストが範囲から離れていても、チェストのそばまで行ってよい
            // (前は範囲から WORK_MARGIN より離れると手伝えなくなり、少し離れたチェストだと埋め立てをしなかった)
            BlockPos chest = data.fillChest(level, owner.getUUID());
            if (chest != null) {
                margin = Math.max(margin, Math.min(MAX_CHEST_DISTANCE, distanceToArea(area, chest)) + WORK_MARGIN);
            }
        }
        if (!area.isNear(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), margin)) {
            return null;
        }
        return area;
    }

    // 範囲の四角(横)から、そのブロックまでの距離
    private static double distanceToArea(LevelingArea.Area area, BlockPos pos) {
        double dx = Math.max(0.0D, Math.max(area.minX() - pos.getX(), pos.getX() - area.maxX()));
        double dz = Math.max(0.0D, Math.max(area.minZ() - pos.getZ(), pos.getZ() - area.maxZ()));
        double dy = Math.max(0.0D, Math.max(area.yMin() - pos.getY(), pos.getY() - area.yMax()));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    @Override
    public boolean canUse() {
        if (!this.held.isEmpty() && this.fillArea() == null) {
            this.dropHeld();   // 持ったまま手伝えなくなった(笛で呼ばれた・範囲が終わった など)
        }
        long now = this.pikmin.level().getGameTime();
        if (now < this.nextSearchTime) {
            return false;
        }
        this.nextSearchTime = now + SEARCH_INTERVAL;
        LevelingArea.Area area = this.fillArea();
        if (area == null) {
            return false;
        }
        ServerLevel level = (ServerLevel) this.pikmin.level();
        LevelingArea data = LevelingArea.get(level);
        Player owner = this.pikmin.getOwner();
        BlockPos pos = this.findTarget(level, area);
        if (pos == null) {
            if (this.nothingLeft) {
                this.nextSearchTime = now + SEARCH_INTERVAL_IDLE;
                data.tryFinish(level, owner, area);   // 埋める所がもうない: 整地はおしまい
            }
            return false;
        }
        if (this.held.isEmpty()) {
            BlockPos chest = data.fillChest(level, owner.getUUID());
            if (chest == null) {
                data.warn(level, owner, "leveling_fill_no_chest");
                this.nextSearchTime = now + SEARCH_INTERVAL_IDLE;
                return false;
            }
            if (!hasMaterial(level, chest, data, owner.getUUID())) {
                data.warn(level, owner, "leveling_fill_no_material");
                this.nextSearchTime = now + SEARCH_INTERVAL_IDLE;
                return false;
            }
        }
        this.target = pos;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return this.target != null && this.fillArea() != null;
    }

    @Override
    public void start() {
        this.pikmin.setLevelingDigPos(this.target);
        this.repathTimer = 0;
        this.walkTicks = 0;
    }

    @Override
    public void stop() {
        this.pikmin.getNavigation().stop();
        this.pikmin.setLevelingDigPos(null);
        this.target = null;
        // 運んでいる途中でやめた(笛で呼ばれた・敵が来た・範囲が終わった など): その場に落とす(ふつうのアイテムとして、持ち主へ運ばれる)。
        // まだ埋め立てを手伝える(置く場所を探し直すだけ)なら、持ったまま
        if (!this.held.isEmpty() && this.fillArea() == null) {
            this.dropHeld();
        }
    }

    // 持っているブロックを、その場に落とす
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
        Player owner = this.pikmin.getOwner();
        if (owner == null || this.target == null) {
            return;
        }
        LevelingArea data = LevelingArea.get(level);
        if (this.held.isEmpty()) {
            // チェストへ取りに行く
            BlockPos chest = data.fillChest(level, owner.getUUID());
            if (chest == null) {
                this.target = null;
                return;
            }
            double cx = chest.getX() + 0.5D, cy = chest.getY() + 0.5D, cz = chest.getZ() + 0.5D;
            this.pikmin.getLookControl().setLookAt(cx, cy, cz);
            if (this.pikmin.distanceToSqr(cx, cy, cz) <= CHEST_REACH * CHEST_REACH) {
                this.held = takeMaterial(level, chest, data, owner.getUUID());
                if (this.held.isEmpty()) {
                    data.warn(level, owner, "leveling_fill_no_material");
                    this.target = null;
                    return;
                }
                this.pikmin.setCarriedDisplay(this.held.copyWithCount(1));
                this.pikmin.swing(InteractionHand.MAIN_HAND);
                this.walkTicks = 0;
                this.repathTimer = 0;
                return;
            }
            this.walkToward(level, chest, CHEST_GIVE_UP_TICKS);
            return;
        }
        // 置く場所へ運ぶ
        BlockPos pos = this.target;
        if (!canFill(level, pos)) {
            // ほかで埋まった・置けなくなった: 次の場所を探す(持っているブロックはそのまま)
            LevelingArea.Area area = this.fillArea();
            this.target = area == null ? null : this.findTarget(level, area);
            this.pikmin.setLevelingDigPos(this.target);
            this.walkTicks = 0;
            return;
        }
        this.pikmin.getLookControl().setLookAt(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        if (this.canReach(pos)) {
            this.pikmin.getNavigation().stop();
            if (isObstructed(level, pos)) {
                // だれかがそこにいる: 手が空いているピクミンには、どいてもらう(ほかは、どくまで待つ)。
                // (手が空いたピクミンが穴の中でじっとしていて、いつまでも埋められなかった)
                if (--this.shooTimer <= 0) {
                    this.shooTimer = SHOO_INTERVAL;
                    this.shoo(level, pos);
                }
                return;
            }
            this.place(level, pos, owner);
            return;
        }
        this.walkToward(level, pos, GIVE_UP_TICKS);
    }

    // そこへ歩く(立つ場所へ。着かないまま giveUpTicks たったら、その場所はあきらめる)
    private void walkToward(ServerLevel level, BlockPos pos, int giveUpTicks) {
        if (++this.walkTicks > giveUpTicks) {
            this.ignored.put(pos.asLong(), level.getGameTime() + IGNORE_TICKS);
            this.target = null;
            return;
        }
        if (--this.repathTimer <= 0 || this.pikmin.getNavigation().isDone()) {
            this.repathTimer = REPATH_TICKS;
            BlockPos spot = standSpot(level, pos);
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

    // ブロックを置く
    private void place(ServerLevel level, BlockPos pos, Player owner) {
        if (!(this.held.getItem() instanceof BlockItem blockItem)) {
            this.held = ItemStack.EMPTY;
            this.pikmin.setCarriedDisplay(ItemStack.EMPTY);
            return;
        }
        BlockState state = blockItem.getBlock().defaultBlockState();
        level.setBlock(pos, state, 3);
        level.playSound(null, pos, state.getSoundType(level, pos, this.pikmin).getPlaceSound(), SoundSource.BLOCKS, 0.8F, 1.0F);
        this.pikmin.triggerAnim("attack_controller", "attack");
        this.pikmin.swing(InteractionHand.MAIN_HAND);
        this.held.shrink(1);
        if (this.held.isEmpty()) {
            this.held = ItemStack.EMPTY;
            this.pikmin.setCarriedDisplay(ItemStack.EMPTY);
        }
        long now = level.getGameTime();
        this.pikmin.setLevelingWorkTime(now);
        LevelingArea.get(level).markWork(owner.getUUID(), now);
        this.target = null;   // 次は、また探してチェストへ
        this.nextSearchTime = 0;
    }

    // ---- 埋める場所 ----

    // 埋める場所: 範囲の中の、空いている(水・溶岩でない)マスで、すぐ下が固い所。いちばん低いものから、近いもの
    @Nullable
    private BlockPos findTarget(ServerLevel level, LevelingArea.Area area) {
        long now = level.getGameTime();
        this.ignored.values().removeIf(until -> until < now);
        this.nothingLeft = false;
        // ほかのピクミンが埋めに行っている場所(1か所に1匹)
        java.util.Set<BlockPos> claimed = new java.util.HashSet<>();
        for (PikminEntity other : level.getEntitiesOfClass(PikminEntity.class,
                new AABB(area.minX(), area.yMin(), area.minZ(), area.maxX() + 1, area.yMax() + 1, area.maxZ() + 1).inflate(16.0D),
                p -> p != this.pikmin && p.getLevelingDigPos() != null)) {
            claimed.add(other.getLevelingDigPos());
        }
        // 生き物がいるマス(後回しにする。1匹ずつ調べると重いので、先にまとめて)
        java.util.Set<BlockPos> occupied = new java.util.HashSet<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class,
                new AABB(area.minX(), area.yMin(), area.minZ(), area.maxX() + 1, area.yMax() + 1, area.maxZ() + 1))) {
            AABB b = e.getBoundingBox();
            for (int bx = (int) Math.floor(b.minX); bx <= (int) Math.floor(b.maxX - 1.0E-4D); bx++) {
                for (int by = (int) Math.floor(b.minY); by <= (int) Math.floor(b.maxY - 1.0E-4D); by++) {
                    for (int bz = (int) Math.floor(b.minZ); bz <= (int) Math.floor(b.maxZ - 1.0E-4D); bz++) {
                        occupied.add(new BlockPos(bx, by, bz));
                    }
                }
            }
        }
        java.util.List<BlockPos> found = new java.util.ArrayList<>();
        java.util.List<BlockPos> later = new java.util.ArrayList<>();
        boolean any = false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                for (int y = area.yMin(); y <= area.yMax(); y++) {
                    m.set(x, y, z);
                    if (!level.isLoaded(m) || !canFill(level, m)) {
                        continue;
                    }
                    any = true;
                    BlockPos pos = m.immutable();
                    if (!claimed.contains(pos) && !this.ignored.containsKey(pos.asLong())) {
                        (occupied.contains(pos) ? later : found).add(pos);
                    }
                    break;   // この列は、いちばん下だけ(下から埋める)
                }
            }
        }
        this.nothingLeft = !any;
        java.util.Comparator<BlockPos> order = java.util.Comparator.comparingDouble(p -> p.getY() * 1000.0D
                + p.distToCenterSqr(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ()));
        found.sort(order);
        later.sort(order);
        found.addAll(later);   // 生き物がいるマスは、空いているマスのあと
        int tries = PATH_CANDIDATES;
        for (BlockPos pos : found) {
            if (this.canReach(pos)) {
                return pos;
            }
            if (tries-- <= 0) {
                break;
            }
            BlockPos spot = standSpot(level, pos);
            Path path = spot == null ? null : this.pikmin.getNavigation().createPath(spot, 1);
            if (path != null && path.canReach()) {
                return pos;
            }
            this.ignored.put(pos.asLong(), now + IGNORE_TICKS);
        }
        return null;
    }

    // 埋められるマスか: 空いている(草など置きかえられるものもよい、水・溶岩はだめ)・すぐ下が固い
    private static boolean canFill(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.canBeReplaced() || !state.getFluidState().isEmpty() || state.hasBlockEntity()) {
            return false;
        }
        BlockPos below = pos.below();
        return !level.getBlockState(below).getCollisionShape(level, below).isEmpty();
    }

    // 置く場所にいる、手が空いている(整地の作業をしていない)ピクミンに、となりの立てる所へどいてもらう(ぴょんと跳ねる)
    private void shoo(ServerLevel level, BlockPos pos) {
        for (PikminEntity other : level.getEntitiesOfClass(PikminEntity.class, new AABB(pos))) {
            if (other == this.pikmin || other.getLevelingDigPos() != null || other.isThrown() || other.isPassenger()
                    || other.isDowned()) {
                continue;
            }
            BlockPos spot = standSpot(level, pos);
            if (spot == null) {
                continue;
            }
            double dx = spot.getX() + 0.5D - other.getX();
            double dz = spot.getZ() + 0.5D - other.getZ();
            double len = Math.max(0.01D, Math.sqrt(dx * dx + dz * dz));
            if (other.onGround()) {
                other.setDeltaMovement(dx / len * SHOO_HOP_SIDE, SHOO_HOP_UP, dz / len * SHOO_HOP_SIDE);
                other.hurtMarked = true;
            }
            other.getNavigation().moveTo(spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D, MOVE_SPEED);
        }
    }

    // そのマスに、生き物がいるか(ブロックを置くと埋まってしまう)
    private static boolean isObstructed(ServerLevel level, BlockPos pos) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(pos)).isEmpty();
    }

    // そこへ行くときに立つ場所: となりのマスの、足もとが固くて空いている所(高さはそのマスの1段下〜2段上)。いちばん近いもの
    @Nullable
    private BlockPos standSpot(ServerLevel level, BlockPos pos) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos side = pos.relative(dir);
            for (int dy = 2; dy >= -1; dy--) {
                BlockPos stand = side.above(dy);
                if (level.getBlockState(stand).getCollisionShape(level, stand).isEmpty()
                        && !level.getBlockState(stand.below()).getCollisionShape(level, stand.below()).isEmpty()) {
                    double d = this.pikmin.distanceToSqr(stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D);
                    if (d < bestDist) {
                        best = stand;
                        bestDist = d;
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
        return reach.intersects(new AABB(pos)) && !box.intersects(new AABB(pos));   // 自分がそのマスにいると置けない
    }

    // ---- チェスト ----

    @Nullable
    private static IItemHandler handler(ServerLevel level, BlockPos chest) {
        net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(chest);
        return be == null ? null : be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
    }

    // チェストに、埋め立て用のブロック(持ち主が選んだもの。自動なら一覧のどれでも)があるか
    private static boolean hasMaterial(ServerLevel level, BlockPos chest, LevelingArea data, java.util.UUID owner) {
        IItemHandler h = handler(level, chest);
        if (h == null) {
            return false;
        }
        for (int i = 0; i < h.getSlots(); i++) {
            if (data.isFillMaterial(owner, h.getStackInSlot(i))) {
                return true;
            }
        }
        return false;
    }

    // チェストから、埋め立て用のブロックを1個取る(なければ空)
    private static ItemStack takeMaterial(ServerLevel level, BlockPos chest, LevelingArea data, java.util.UUID owner) {
        IItemHandler h = handler(level, chest);
        if (h == null) {
            return ItemStack.EMPTY;
        }
        for (int i = 0; i < h.getSlots(); i++) {
            if (data.isFillMaterial(owner, h.getStackInSlot(i))) {
                ItemStack got = h.extractItem(i, 1, false);
                if (!got.isEmpty()) {
                    return got;
                }
            }
        }
        return ItemStack.EMPTY;
    }
}
