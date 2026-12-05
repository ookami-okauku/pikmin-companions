package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;

// 整地(LevelingArea): 持ち主の整地の範囲のそばで解散しているピクミンが、範囲の中のブロックを自分から壊しに行く。
// 壊れて出たアイテムは、その場に置いておき(LevelingArea.dropHeld)、整地が終わったら、まとめて持ち主に運ぶ
// (ユーザーの指定。運ぶのは ItemCarrier.CollectGoal)。
// 戦う相手・運んでいるもの・拾いに行くアイテムがあれば、そちらが先
public class LevelingDigGoal extends Goal {

    // ★範囲から、この距離(ブロック)以内で解散しているピクミンが手伝う
    private static final double WORK_MARGIN = 8.0D;
    // ★最後にたたいてから、この時間(tick)以内なら、作業中の範囲が遠くに変わっても歩いて行く(600 = 30秒)
    static final int FOLLOW_NEXT_TICKS = 600;
    // ★次の範囲へ歩いて、この時間(tick)たっても着かなければ、あきらめる(1200 = 60秒)
    private static final int TRAVEL_GIVE_UP_TICKS = 1200;
    // ★壊すブロックを探す間かく(tick、世界の時刻で数える)。壊せるブロックが1つもなかったときだけ長めに待つ。
    //   (前は canUse のたびに1ずつ減らしていたが、マイクラは canUse を2tick に1回しか呼ばないので、倍の時間棒立ちしていた)
    private static final int SEARCH_INTERVAL = 20;
    private static final int SEARCH_INTERVAL_IDLE = 40;
    // ★まず自分のまわり、この距離(横、ブロック)を探す。なければ範囲全部
    private static final int NEAR_SEARCH = 10;
    // ★高いブロックから先に壊す(上から平らにする)。高さ1ブロックが、横の距離の何ブロックぶんか
    private static final double HEIGHT_PRIORITY = 3.0D;
    // ★1回の探しで道を調べる候補の数(よい順。道がなければ次。前は4つで、届かない高い葉ばかりだと棒立ちしていた)
    private static final int PATH_CANDIDATES = 12;
    // ★1つのブロックを、同時に何匹まで壊すか
    private static final int MAX_DIGGERS_PER_BLOCK = 3;
    // ★空いているブロックがないとき(手が空いたとき)は、ほかのピクミンが壊しているブロックに、この数まで加わる(ユーザーの指定:
    //   羽ピクミン50匹で、ほとんどが何もしていなかった)
    private static final int MAX_DIGGERS_CROWDED = 10;
    // ★たたく間かく(tick。10 = 0.5秒)
    private static final int HIT_INTERVAL = 10;
    // ★たたける距離: ピクミンの体の箱を、横・下・上にこれだけ広げて、ブロックに触れたら
    private static final double REACH_SIDE = 0.8D;
    private static final double REACH_DOWN = 0.6D;
    private static final double REACH_UP = 1.6D;
    // 立っている地面から、この高さ(ブロック)のブロックまで届く(体の高さ0.6 + REACH_UP 1.6 = 2.2 なので、2段上まで)
    private static final int REACH_HEIGHT = 2;
    // ★歩く速さ(歩く速さの何倍か)と、道を探し直す間かく
    private static final double MOVE_SPEED = 1.2D;
    private static final int REPATH_TICKS = 10;
    // ★この時間(tick)たってもたどり着けなければ、そのブロックはしばらくあきらめる(100 = 5秒、あきらめるのは60秒)
    private static final int GIVE_UP_TICKS = 100;
    private static final int IGNORE_TICKS = 1200;
    // ★住人(拠点の中の範囲だけ手伝う)は、範囲から離れていても、拠点のどこからでも歩いて行く(ユーザーの指定)。
    //   着いても壊すものがなかったときは、この時間(tick)は呼ばれない(600 = 30秒。散歩と行ったり来たりしないように)
    private static final int RESIDENT_IDLE_TICKS = 600;

    private final PikminEntity pikmin;
    // 住人: この時刻(世界の時刻)までは、離れた範囲へ歩いて行かない
    private long residentIdleUntil;
    @Nullable
    private BlockPos digPos;
    // 次に探してよい時刻(世界の時刻)
    private long nextSearchTime;
    private int hitCooldown;
    private int repathTimer;
    private int walkTicks;
    // あきらめたブロック → いつまで
    private final Map<Long, Long> ignored = new HashMap<>();
    // 次の範囲へ歩いている間の行き先(範囲の真ん中)と、歩いた時間
    @Nullable
    private BlockPos travelTo;
    private int travelTicks;
    // いちばん最近の探しで、範囲全部を見ても壊せるブロックがなかった(整地が終わったかもしれない)
    private boolean nothingLeft = false;

    public LevelingDigGoal(PikminEntity pikmin) {
        this.pikmin = pikmin;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    // いま、整地を手伝える状態か(手伝う範囲も返す)。範囲のそばにいるときだけ
    @Nullable
    private LevelingArea.Area workArea() {
        LevelingArea.Area area = this.ownerArea();
        if (area == null || !area.isNear(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), WORK_MARGIN)) {
            return null;
        }
        return area;
    }

    // 持ち主の作業中の範囲(そばにいるかは見ない)。手伝える状態でなければ null
    @Nullable
    private LevelingArea.Area ownerArea() {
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
        LevelingArea.Area area = LevelingArea.get(level).getArea(owner.getUUID());
        // 係でない住人は、拠点の中の範囲だけ手伝う(ユーザーの指定)
        return area != null && LevelingArea.canHelp(this.pikmin, level, owner.getUUID(), area) ? area : null;
    }

    @Override
    public boolean canUse() {
        long now = this.pikmin.level().getGameTime();
        if (now < this.nextSearchTime) {
            return false;
        }
        LevelingArea.Area area = this.ownerArea();
        if (area == null) {
            this.nextSearchTime = now + SEARCH_INTERVAL;
            return false;
        }
        if (!area.isNear(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), WORK_MARGIN)) {
            // 範囲から離れている: さっきまで整地していたピクミンは、次の範囲へ歩いて行く(ユーザーの指定: 1つ終わったら次へ)。
            // 終わった範囲で出たアイテムを運ぶほうが先
            this.nextSearchTime = now + SEARCH_INTERVAL;
            boolean recent = now - this.pikmin.getLevelingWorkTime() <= FOLLOW_NEXT_TICKS;
            // 住人は、拠点の中の範囲なら(ownerArea で確かめ済み)、遠くからでも手伝いに行く
            boolean residentCall = this.pikmin.isResident() && now >= this.residentIdleUntil;
            if (!(recent || residentCall) || this.pikmin.getItemCarrier().hasItemToCollect()) {
                return false;
            }
            this.travelTo = area.center();
            return true;
        }
        if (area.mode() == LevelingArea.Mode.FILL) {
            this.nextSearchTime = now + SEARCH_INTERVAL;
            return false;   // 埋め立ては LevelingFillGoal
        }
        if (this.pikmin.getCollectorRole() == PikminEntity.COLLECT_LEVELING) {
            this.nextSearchTime = now + SEARCH_INTERVAL;
            return false;   // 回収役は掘らずに、落ちたアイテムを運ぶ(ItemCarrier)
        }
        ServerLevel level = (ServerLevel) this.pikmin.level();
        BlockPos pos = this.findBlock(level, area);
        this.nextSearchTime = now + (pos == null && this.nothingLeft ? SEARCH_INTERVAL_IDLE : SEARCH_INTERVAL);
        if (pos == null) {
            if (this.pikmin.isResident()) {
                this.residentIdleUntil = now + RESIDENT_IDLE_TICKS;   // 手伝えることがない: しばらくは呼ばれない
            }
            if (this.nothingLeft) {
                // 範囲の中に、もう壊せるブロックがない: しばらくだれも壊していなければ、整地はおしまい
                LevelingArea.get(level).tryFinish(level, this.pikmin.getOwner(), area);
            }
            return false;
        }
        this.digPos = pos;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.travelTo != null) {
            LevelingArea.Area area = this.ownerArea();
            return area != null && area.center().equals(this.travelTo) && this.travelTicks < TRAVEL_GIVE_UP_TICKS
                    && !area.isNear(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), WORK_MARGIN);
        }
        if (this.digPos == null) {
            return false;
        }
        LevelingArea.Area area = this.workArea();
        if (area == null || !area.contains(this.digPos)) {
            return false;
        }
        ServerLevel level = (ServerLevel) this.pikmin.level();
        return LevelingArea.canDig(level, this.digPos, level.getBlockState(this.digPos));
    }

    @Override
    public void start() {
        this.travelTicks = 0;
        this.pikmin.setLevelingDigPos(this.digPos);
        this.hitCooldown = HIT_INTERVAL;
        this.repathTimer = 0;
        this.walkTicks = 0;
    }

    @Override
    public void stop() {
        this.pikmin.getNavigation().stop();
        this.pikmin.setLevelingDigPos(null);
        this.digPos = null;
        if (this.travelTo != null && this.travelTicks >= TRAVEL_GIVE_UP_TICKS && this.pikmin.isResident()) {
            this.residentIdleUntil = this.pikmin.level().getGameTime() + RESIDENT_IDLE_TICKS;   // 着けなかった住人は、しばらく呼ばれない
        }
        this.travelTo = null;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (this.travelTo != null) {
            // 次の範囲へ歩く(遠いと道は途中までしか作れないので、何度も作り直して近づく)
            this.travelTicks++;
            if (--this.repathTimer <= 0 || this.pikmin.getNavigation().isDone()) {
                this.repathTimer = REPATH_TICKS;
                this.pikmin.getNavigation().moveTo(this.travelTo.getX() + 0.5D, this.travelTo.getY(),
                        this.travelTo.getZ() + 0.5D, MOVE_SPEED);
            }
            return;
        }
        BlockPos pos = this.digPos;
        if (pos == null) {
            return;
        }
        this.pikmin.getLookControl().setLookAt(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        if (this.canReach(pos)) {
            this.pikmin.getNavigation().stop();
            this.walkTicks = 0;
            if (--this.hitCooldown <= 0) {
                this.hitCooldown = HIT_INTERVAL;
                this.hitBlock(pos);
            }
            return;
        }
        if (++this.walkTicks > GIVE_UP_TICKS) {
            this.ignore(pos);
            this.digPos = null;   // canContinueToUse が false になって終わる
            return;
        }
        if (--this.repathTimer <= 0 || this.pikmin.getNavigation().isDone()) {
            this.repathTimer = REPATH_TICKS;
            BlockPos spot = this.approachSpot((ServerLevel) this.pikmin.level(), pos);
            Path path = spot == null ? null : this.pikmin.getNavigation().createPath(spot, 1);
            if (path != null) {
                this.pikmin.getNavigation().moveTo(path, MOVE_SPEED);
            }
            if (this.pikmin.getNavigation().isDone()) {
                // 道が終わっても届かない: 残りを直接歩く(立つ場所へ。なければブロックへ)
                BlockPos to = spot != null ? spot : pos;
                this.pikmin.getMoveControl().setWantedPosition(to.getX() + 0.5D, to.getY(), to.getZ() + 0.5D, MOVE_SPEED);
            }
        }
    }

    private boolean canReach(BlockPos pos) {
        AABB box = this.pikmin.getBoundingBox();
        // 羽ピクミンは浮いているので、浮いている高さのぶん下まで届く(PikminEntity.getLevelingReachExtraDown)
        double down = REACH_DOWN + this.pikmin.getLevelingReachExtraDown();
        AABB reach = new AABB(box.minX - REACH_SIDE, box.minY - down, box.minZ - REACH_SIDE,
                box.maxX + REACH_SIDE, box.maxY + REACH_UP, box.maxZ + REACH_SIDE);
        return reach.intersects(new AABB(pos));
    }

    // 1回たたく。壊れたら、出たアイテムを持つ
    private void hitBlock(BlockPos pos) {
        ServerLevel level = (ServerLevel) this.pikmin.level();
        BlockState state = level.getBlockState(pos);
        if (!LevelingArea.canDig(level, pos, state)
                || !LevelingArea.canHandle(this.pikmin.getPikminColor(), LevelingArea.kindOf(state))) {
            this.digPos = null;
            return;
        }
        this.pikmin.triggerAnim("attack_controller", "attack");
        this.pikmin.swing(InteractionHand.MAIN_HAND);
        this.pikmin.setLevelingWorkTime(level.getGameTime());
        if (LevelingArea.isFluid(LevelingArea.kindOf(state))) {
            this.removeFluid(level, pos, state);
            return;
        }
        if (!LevelingArea.get(level).hit(level, pos, state, this.pikmin)) {
            level.playSound(null, pos, state.getSoundType(level, pos, this.pikmin).getHitSound(),
                    net.minecraft.sounds.SoundSource.NEUTRAL, 0.5F, 1.0F);
            return;
        }
        // 持ち主が壊したのと同じように、ほかの MOD の土地の保護・スポーンの保護を守る
        Player owner = this.pikmin.getOwner();
        if (owner instanceof ServerPlayer serverOwner) {
            if (!level.mayInteract(serverOwner, pos)
                    || RawMaterialDrops.postLevelingCheck(new BlockEvent.BreakEvent(level, pos, state, serverOwner))) {
                this.ignore(pos);
                this.digPos = null;
                return;
            }
        }
        LevelingArea.Kind kind = LevelingArea.kindOf(state);
        ItemStack tool = LevelingArea.dropTool(kind);
        List<ItemStack> drops = new java.util.ArrayList<>(Block.getDrops(state, level, pos, null, this.pikmin, tool));
        // シザイ(手で掘ったときと同じ確率)。整地で出たほかのアイテムといっしょに、終わってから運ぶ
        ItemStack lump = RawMaterialDrops.rollForLeveling(level, pos, state, owner);
        if (!lump.isEmpty()) {
            drops.add(lump);
        }
        level.destroyBlock(pos, false, this.pikmin);
        PlacedBlocks.get(level).forget(pos);   // 壊したので「置いた」の記録も消す
        LevelingArea data = LevelingArea.get(level);
        LevelingArea.Area area = owner != null ? data.getArea(owner.getUUID()) : null;
        data.dropHeld(level, pos, drops, owner != null ? owner.getUUID() : null, area);
        this.digPos = null;
        this.nextSearchTime = 0;   // すぐ次を探す
    }

    // 水・溶岩の水源を消す(青ピクミンが水をかき出す・赤ピクミンが溶岩を冷やす。黒曜石にはしない)
    private void removeFluid(ServerLevel level, BlockPos pos, BlockState state) {
        Player owner = this.pikmin.getOwner();
        if (owner instanceof ServerPlayer serverOwner && !level.mayInteract(serverOwner, pos)) {
            this.ignore(pos);
            this.digPos = null;
            return;
        }
        boolean lava = LevelingArea.kindOf(state) == LevelingArea.Kind.LAVA;
        level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        if (lava) {
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.LAVA_EXTINGUISH,
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.6F, 1.6F);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE,
                    pos.getX() + 0.5D, pos.getY() + 0.8D, pos.getZ() + 0.5D, 4, 0.25D, 0.1D, 0.25D, 0.01D);
        } else {
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.BUCKET_FILL,
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.6F, 1.2F);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                    pos.getX() + 0.5D, pos.getY() + 0.9D, pos.getZ() + 0.5D, 6, 0.3D, 0.1D, 0.3D, 0.05D);
        }
        if (owner != null) {
            LevelingArea.get(level).markWork(owner.getUUID(), level.getGameTime());
        }
        this.digPos = null;
        this.nextSearchTime = 0;
    }

    private void ignore(BlockPos pos) {
        this.ignored.put(pos.asLong(), this.pikmin.level().getGameTime() + IGNORE_TICKS);
        // みんなで数える: 何回もたどり着けなかったブロックは「届かない」として、整地が終わったかの判定からはずす
        if (this.pikmin.level() instanceof ServerLevel level) {
            LevelingArea.get(level).reportUnreachable(level, pos);
        }
    }

    // ---- 壊すブロックを探す ----

    @Nullable
    private BlockPos findBlock(ServerLevel level, LevelingArea.Area area) {
        long now = level.getGameTime();
        this.ignored.values().removeIf(until -> until < now);
        int px = this.pikmin.getBlockX();
        int pz = this.pikmin.getBlockZ();
        this.nothingLeft = false;
        int[] tries = {PATH_CANDIDATES};
        // まず自分のまわり → だめなら範囲全部(まわりの候補に道がなかったときも)
        List<BlockPos> near = this.scan(level, area,
                Math.max(area.minX(), px - NEAR_SEARCH), Math.max(area.minZ(), pz - NEAR_SEARCH),
                Math.min(area.maxX(), px + NEAR_SEARCH), Math.min(area.maxZ(), pz + NEAR_SEARCH), MAX_DIGGERS_PER_BLOCK);
        BlockPos pos = this.pickReachable(near, tries);
        if (pos != null) {
            return pos;
        }
        List<BlockPos> all = this.scan(level, area, area.minX(), area.minZ(), area.maxX(), area.maxZ(), MAX_DIGGERS_PER_BLOCK);
        pos = this.pickReachable(all, tries);
        if (pos != null) {
            return pos;
        }
        // 空いているブロックがない: ほかのピクミンが壊しているブロックに加わる
        List<BlockPos> crowded = this.scan(level, area, area.minX(), area.minZ(), area.maxX(), area.maxZ(), MAX_DIGGERS_CROWDED);
        // 整地が終わったか: 自分があきらめたものも数えて、みんなで届かなかったもの(LevelingArea.isUnreachable)だけを除く。
        // (前は1匹があきらめただけで「終わった」になり、木の根元などが残ったまま範囲が消えることがあった)
        // 水・溶岩は、担当の色(青・赤)のピクミンがそばにいるときだけ「残っている」に数える(いないと終わらないので)
        boolean blueNear = false;
        boolean redNear = false;
        if (crowded.isEmpty()) {
            Player owner = this.pikmin.getOwner();
            for (PikminEntity p : level.getEntitiesOfClass(PikminEntity.class,
                    new AABB(area.minX(), area.yMin(), area.minZ(), area.maxX() + 1, area.yMax() + 1, area.maxZ() + 1)
                            .inflate(WORK_MARGIN),
                    p -> owner != null && owner.getUUID().equals(p.getOwnerUUID()) && p.isDismissed())) {
                blueNear |= p.getPikminColor() == PikminColor.BLUE;
                redNear |= p.getPikminColor() == PikminColor.RED;
            }
        }
        final boolean blue = blueNear;
        final boolean red = redNear;
        this.nothingLeft = crowded.isEmpty() && this.scan(level, area, area.minX(), area.minZ(), area.maxX(), area.maxZ(),
                Integer.MAX_VALUE, false, kind -> kind == LevelingArea.Kind.WATER ? blue
                        : kind != LevelingArea.Kind.LAVA || red).isEmpty();
        tries[0] = Math.max(tries[0], PATH_CANDIDATES / 2);
        return this.pickReachable(crowded, tries);
    }

    // よい順に、届く・道があるものを選ぶ(道を調べるのは、のこり tries[0] 回まで)。道がないものは、しばらくあきらめる
    @Nullable
    private BlockPos pickReachable(List<BlockPos> found, int[] tries) {
        Map<BlockPos, Double> scores = new HashMap<>();
        for (BlockPos pos : found) {
            scores.put(pos, this.score(pos));
        }
        found.sort(Comparator.comparingDouble(scores::get));
        for (BlockPos pos : found) {
            if (this.ignored.containsKey(pos.asLong())) {
                continue;   // まわりで調べて、道がなかったもの
            }
            if (this.canReach(pos)) {
                return pos;
            }
            if (tries[0]-- <= 0) {
                return null;
            }
            BlockPos spot = this.approachSpot((ServerLevel) this.pikmin.level(), pos);
            Path path = spot == null ? null : this.pikmin.getNavigation().createPath(spot, 1);
            if (path != null && path.canReach()) {
                return pos;
            }
            this.ignore(pos);
        }
        return null;
    }

    private List<BlockPos> scan(ServerLevel level, LevelingArea.Area area, int x0, int z0, int x1, int z1, int maxDiggers) {
        return this.scan(level, area, x0, z0, x1, z1, maxDiggers, true);
    }

    // useOwnIgnore: 自分があきらめたものを除くか(false のときは、みんなで届かなかったものだけを除く)
    private List<BlockPos> scan(ServerLevel level, LevelingArea.Area area, int x0, int z0, int x1, int z1, int maxDiggers,
            boolean useOwnIgnore) {
        // ふだん: 自分の色が扱えるものだけ(水は青、溶岩は赤)
        PikminColor color = this.pikmin.getPikminColor();
        return this.scan(level, area, x0, z0, x1, z1, maxDiggers, useOwnIgnore, kind -> LevelingArea.canHandle(color, kind));
    }

    // kindOk: 数える種類(水・溶岩をだれが扱えるか)
    private List<BlockPos> scan(ServerLevel level, LevelingArea.Area area, int x0, int z0, int x1, int z1, int maxDiggers,
            boolean useOwnIgnore, java.util.function.Predicate<LevelingArea.Kind> kindOk) {
        LevelingArea data = LevelingArea.get(level);
        List<BlockPos> found = new ArrayList<>();
        // ほかのピクミンが壊しているブロックと、その数(ブロックごとに数えると重いので、先にまとめて数える)
        Map<BlockPos, Integer> diggers = new HashMap<>();
        for (PikminEntity other : level.getEntitiesOfClass(PikminEntity.class,
                new AABB(x0, area.yMin(), z0, x1 + 1, area.yMax() + 1, z1 + 1).inflate(16.0D),
                p -> p != this.pikmin && p.getLevelingDigPos() != null)) {
            diggers.merge(other.getLevelingDigPos(), 1, Integer::sum);
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = area.yMin(); y <= area.yMax(); y++) {
                    m.set(x, y, z);
                    if (area.keepsRamp(m)) {
                        continue;   // 掘り下げ: 穴から出るための坂は残す
                    }
                    if ((useOwnIgnore ? this.ignored.containsKey(m.asLong()) : data.isUnreachable(level, m))
                            || !level.isLoaded(m)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(m);
                    if (state.isAir() || !LevelingArea.canDig(level, m, state) || !kindOk.test(LevelingArea.kindOf(state))
                            || !isExposed(level, m)
                            || !this.mayReach(level, m)) {
                        continue;
                    }
                    BlockPos pos = m.immutable();
                    if (diggers.getOrDefault(pos, 0) < maxDiggers) {
                        found.add(pos);
                    }
                }
            }
        }
        return found;
    }

    // 届きそうか(道を調べる前の、かんたんな見分け)。立つ場所(approachSpot)があるか。
    // (高い所の葉・幹は届かないのに、高いものから先に選ぶので、木の根元がなかなか選ばれなかった)
    private boolean mayReach(ServerLevel level, BlockPos pos) {
        return this.approachSpot(level, pos) != null;
    }

    // そのブロックをたたくときに立つ場所(足のある空いたマス)。いちばん近いもの。なければ null。
    // 上が空いていれば、上に乗る。上がふさがっていれば、横の空いている所の下の地面
    // (高さ REACH_HEIGHT 以内。羽ピクミンは浮いているぶん高く)。
    // 道探しにはブロックではなくここを渡す: マイクラの地面の道探しは、固いブロックを行き先にすると、
    // 行き先をそのブロックの上の空いた所に変えるので、木の幹では木のてっぺんの上になって、道がないことになっていた
    @Nullable
    private BlockPos approachSpot(ServerLevel level, BlockPos pos) {
        BlockPos above = pos.above();
        if (level.getBlockState(above).getCollisionShape(level, above).isEmpty()) {
            return above;
        }
        int limit = REACH_HEIGHT + (int) Math.ceil(this.pikmin.getLevelingReachExtraDown());
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos.MutableBlockPos m = pos.relative(dir).mutable();
            if (!level.getBlockState(m).getCollisionShape(level, m).isEmpty()) {
                continue;
            }
            // その下の地面(立てる高さ)を探す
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

    // 上か横が空いている(ピクミンがたたける面がある)
    private static boolean isExposed(ServerLevel level, BlockPos pos) {
        for (Direction dir : new Direction[]{Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            BlockPos next = pos.relative(dir);
            if (level.getBlockState(next).getCollisionShape(level, next).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    // 小さいほど先: 近いほど・高いほど
    private double score(BlockPos pos) {
        double dx = pos.getX() + 0.5D - this.pikmin.getX();
        double dz = pos.getZ() + 0.5D - this.pikmin.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        return dist - pos.getY() * HEIGHT_PRIORITY;
    }
}
