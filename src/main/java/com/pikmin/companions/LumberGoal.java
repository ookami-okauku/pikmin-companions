package com.pikmin.companions;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;

// 木こり(ユーザーの指定: 木の根元を切ると上がまとめて壊れるのではなく、原木をよじ登って上から壊す)。
// 木こりの係(ユーザーの指定: 係だけが切る)が、自分の範囲の中に根元がある木を切る:
// 根元へ歩く → 幹をよじ登る(壁や葉をすりぬけ、うまっても窒息しない) → いちばん上の原木から順にたたいて壊す →
// 原木がなくなったら下りて、切った原木を範囲のチェスト(なければ持ち主)へ運ぶ(ItemCarrier.carryHarvest)。
// 1本の木に MAX_CLIMBERS 匹まで登り、同じ原木をみんなでたたく(たたいた量はみんなで合わせる SHARED_PROGRESS。
// ユーザーの指定: 大勢でやらないと遅いくらいの速さ)。葉は壊さない(原木がなくなると自然に消える)。
// 苗木を植える(範囲ごと、初めはオフ): 切った木の根元に、範囲のチェストの苗木を取ってきて植える(同じ種類を優先)
public class LumberGoal extends Goal {

    // ★範囲から、この距離(ブロック)以内で解散しているピクミンが手伝う
    private static final double WORK_MARGIN = 8.0D;
    // ★探す間かく(tick)。なかったときは長めに待つ
    private static final int SEARCH_INTERVAL = 20;
    private static final int SEARCH_INTERVAL_IDLE = 60;
    // ★最後に切ってから、この時間(tick)以内なら、範囲から離れても(チェストへ運んだあとなど)戻る(600 = 30秒)
    private static final int RETURN_TICKS = 600;
    // ★よじ登る・下りる速さ(ブロック/tick)と、幹からの離れ方(ブロック)
    private static final double CLIMB_SPEED = 0.15D;
    private static final double DESCEND_SPEED = 0.25D;
    private static final double SIDE_OFFSET = 0.8D;
    // ★根元のこの距離(横、ブロック)まで来たら登り始める
    private static final double CLIMB_START_REACH = 1.4D;
    // ★根元のそばで、ほかのピクミンに押されるなどして STUCK_TICKS 着けないときは、この距離(横)からでも登り始める
    private static final double CLIMB_START_REACH_STUCK = 10.0D;   // ユーザーの指定: 大勢だと根元に近づけず、さぼって見えた(3 → 6 → 10。8ブロック離れて止まる子がいた)
    // ★押されて着けないとき、根元との高さの差がこれ以内なら登り始める(ふつうは 1.5)
    private static final double CLIMB_START_HEIGHT_STUCK = 3.0D;
    // ★登る前に、地面の高さのまま幹のすぐ横(SIDE_OFFSET)まで寄る速さ(ブロック/tick。ユーザーの指定: 離れたまま浮いて登り始めていた)
    private static final double TRUNK_WALK_SPEED = 0.12D;
    private static final int STUCK_TICKS = 30;
    // ★木から下りた・やめたとき: 地面よりこの高さ(ブロック)より上にいたら、地面へ下ろす。そのあと窒息しない時間(tick)
    private static final double END_CLIMB_MAX_DROP = 1.5D;
    private static final int END_CLIMB_PROTECT_TICKS = 40;
    // ★たたく間かく(tick)と、壊すのに必要な量 = かたさ × これ(原木2 → 320)。1回で進む量 = 攻撃力。
    //   (ユーザーの指定: 整地の石ブロックと同じ仕様 = LevelingArea の WORK_PER_HARDNESS 160・攻撃力 × 1。
    //    赤ピクミン1匹で原木1つ約107秒、10匹で約11秒、20匹で約5秒。前は 22.5)
    private static final int HIT_INTERVAL = 10;
    private static final float WORK_PER_HARDNESS = 160.0F;
    // ★1本の木に、いっしょに登れる数(ユーザーの指定: 大勢で登って壊す。10 → 20 → 50)
    private static final int MAX_CLIMBERS = 50;
    // ★大勢で登るときの並び方(ユーザーの指定: 空中に浮かず、木につかまる): 原木の、横が空いている面にはりつく。
    //   上の原木から順に、1つの面に高さをかえて ANCHORS_PER_FACE 匹ずつ。原木の面から離れる量(ブロック、体の半分の幅に足す)
    private static final int ANCHORS_PER_FACE = 2;
    private static final double ANCHOR_GAP = 0.03D;
    // ★この時間(tick)だれもたたかないと、壊れかけは元に戻る
    private static final int PROGRESS_RESET_TICKS = 200;
    private static final float MIN_WORK = 1.0F;
    // ★歩く速さ・道を探し直す間かく・あきらめるまで(tick)
    private static final double MOVE_SPEED = 1.2D;
    private static final int REPATH_TICKS = 10;
    private static final int GIVE_UP_TICKS = 200;
    // ★着けなかった木・道がなかった木を、もう一度ねらうまで(tick)。(前は60秒で、木があるのに止まっているピクミンがいた)
    private static final int RETRY_TICKS = 100;
    private static final int NO_PATH_RETRY_TICKS = 200;
    // ★1本の木に登るのを、ほかのピクミンが待つ時間(tick。登っている間は毎tick延ばす)
    private static final int CLAIM_TICKS = 100;
    // ★チェストから取れる距離・苗木を植えられる距離・植えるまでの間(tick)
    private static final double CHEST_REACH = 2.0D;
    private static final double PLANT_REACH = 1.0D;
    private static final int PLANT_DELAY = 8;
    // ★1回の探しで道を調べる候補の数
    private static final int PATH_CANDIDATES = 6;
    // ★これより遠い木は、道を調べずにねらう(マイクラの道探しは、ついていく範囲 16 ブロックまでしか調べられない。
    //   遠い木が全部「道がない」になって、範囲の外で立っている子がいた。ユーザーの指定)
    private static final double PATH_CHECK_RANGE = 14.0D;

    private enum Phase { APPROACH, CLIMB, DESCEND, FETCH, PLANT }


    // 登っている木(根元)→ 登っているピクミンの番号 → いつまで / 苗木を植える根元 → いつまで(全部のピクミンで共通)
    private static final Map<Long, Map<Integer, Long>> CLAIMS = new HashMap<>();
    private static final Map<Long, Long> STUMP_CLAIMS = new HashMap<>();
    // はりつく場所の取り合い: 木(根元) → はりつく場所 → ピクミンの番号(ユーザーの指定: 大勢だと場所が入れかわって、原木の中を通って真っ黒になっていた)
    private static final Map<Long, Map<Anchor, Integer>> ANCHOR_CLAIMS = new HashMap<>();

    // はりつく場所: 原木の位置・面(0〜3)・高さの番号
    private record Anchor(long log, int face, int level) {
    }

    // 原木の壊れかけ(みんなで合わせる): 場所 → [たまった量, 最後にたたいた時刻]
    private static final Map<Long, float[]> SHARED_PROGRESS = new HashMap<>();
    // 切った木の根元 → 植えたい苗木(同じ種類。覚えていなければ、チェストのどれでも)
    private static final Map<Long, Item> PREFERRED_SAPLING = new HashMap<>();

    private final PikminEntity pikmin;
    @Nullable
    private Phase phase;
    @Nullable
    private LumberData.Forest forest;
    @Nullable
    private BlockPos base;          // 切っている木の根元 / 苗木を植える根元
    @Nullable
    private BlockPos returnTo;      // 範囲へ戻る途中の行き先
    @Nullable
    private BlockPos ground;        // 登り始めた地面(下りる先)
    private Vec3 sideDir = new Vec3(1.0D, 0.0D, 0.0D);
    // いまはりついている場所(その原木がなくなるまで動かない)
    @Nullable
    private Anchor myAnchor;
    // 登っている間の、ピクミンの位置(動く処理にずらされないように、自分で覚える)
    @Nullable
    private Vec3 climbPos;
    // 幹のすぐ横の地面(登り始める所・下りる先)。まだ寄っていなければ atTrunk = false
    @Nullable
    private Vec3 footPos;
    private boolean atTrunk;
    private float climbYaw;
    @Nullable
    private BlockPos cutting;
    private int hitTimer;
    private int repathTimer;
    private int walkTicks;
    private int plantTimer;
    private final List<ItemStack> pile = new ArrayList<>();   // 切った原木(下りたらまとめて運ぶ)
    private ItemStack held = ItemStack.EMPTY;                  // 植える苗木
    private long nextSearchTime;
    private long lastWorkTime = -1000000L;
    private long lastForestId;
    private final Map<Long, Long> ignored = new HashMap<>();

    // ---- 調べる記録(ユーザーの指定: 登らずに棒立ちの子を調べる。原因が分かったら DEBUG を false にして外す) ----
    // 木こりの係で、この Goal が DEBUG_IDLE_TICKS 動いていない子の様子を、DEBUG_INTERVAL ごとに run/logs/latest.log に書く([LumberDebug])
    public static final boolean DEBUG = false;
    private static final int DEBUG_IDLE_TICKS = 200;
    private static final int DEBUG_INTERVAL = 100;
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private String debugReason = "-";
    private long lastRunTime = 0L;
    private boolean running = false;

    public void debugTick(String runningGoals) {
        if (!DEBUG || !(this.pikmin.level() instanceof ServerLevel level) || this.pikmin.getWorkKind() != PikminEntity.WORK_LUMBER) {
            return;
        }
        long now = level.getGameTime();
        if (this.running) {
            this.lastRunTime = now;
            return;
        }
        if (now - this.lastRunTime < DEBUG_IDLE_TICKS || (now + this.pikmin.getId()) % DEBUG_INTERVAL != 0) {
            return;
        }
        LOGGER.info("[LumberDebug] id={} pos=({}, {}, {}) idle={}s reason={} goals=[{}] nav={} dismissed={} target={} busy={} carrying={} collector={} rest={} ignored={} nextSearch={}",
                this.pikmin.getId(), String.format("%.1f", this.pikmin.getX()), String.format("%.1f", this.pikmin.getY()),
                String.format("%.1f", this.pikmin.getZ()), (now - this.lastRunTime) / 20, this.debugReason, runningGoals,
                this.pikmin.getNavigation().isDone() ? "done" : "moving", this.pikmin.isDismissed(), this.pikmin.getTarget(),
                this.pikmin.getItemCarrier().isBusy(), this.pikmin.getItemCarrier().isCarrying(), this.pikmin.getCollectorRole(),
                this.pikmin.isRestTime(), this.ignored.size(), this.nextSearchTime - now);
    }

    public LumberGoal(PikminEntity pikmin) {
        this.pikmin = pikmin;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK, Goal.Flag.JUMP));
    }

    // 手伝える状態か(持ち主の UUID)。木こりの係は持ち主がいなくても働く。ほかの係は手伝わない
    @Nullable
    private UUID workOwner() {
        if (!(this.pikmin.level() instanceof ServerLevel level) || CaveTravel.isCave(level)) {
            return null;
        }
        if (!this.pikmin.isDismissed() || !this.pikmin.canCollectItems() || this.pikmin.getTarget() != null
                || this.pikmin.getItemCarrier().isBusy()) {
            return null;
        }
        // 木こりは、木こりの係だけ(ユーザーの指定)
        return this.pikmin.isWorker() && this.pikmin.getWorkKind() == PikminEntity.WORK_LUMBER ? this.pikmin.getOwnerUUID() : null;
    }

    private boolean calledAway() {
        return !this.pikmin.isDismissed() || (this.pikmin.getOwner() == null && !this.pikmin.isWorker());
    }

    @Override
    public boolean canUse() {
        long now = this.pikmin.level().getGameTime();
        if (this.pikmin.isRestTime()) {
            this.debugReason = "rest";
            return false;   // 夕方・夜は仕事をやめて休む(生活リズム。HomeLifeGoals.NightGoal)
        }
        if (now < this.nextSearchTime) {
            return false;
        }
        this.nextSearchTime = now + SEARCH_INTERVAL;
        UUID owner = this.workOwner();
        if (owner == null) {
            this.debugReason = "workOwner-null";
            if (!this.held.isEmpty() && this.calledAway()) {
                this.dropHeld();
            }
            return false;
        }
        ServerLevel level = (ServerLevel) this.pikmin.level();
        LumberData data = LumberData.get(level);
        LumberData.Forest near = null;
        LumberData.Forest back = null;
        for (LumberData.Forest f : data.getForests(owner)) {
            if (this.pikmin.isWorker() && f.id() != this.pikmin.getWorkSite()) {
                continue;   // 係は自分の範囲だけ
            }
            if (!HomeBase.isActive(level, owner, f.minX(), f.minZ(), f.maxX(), f.maxZ())) {
                continue;   // 拠点の外の範囲は止まる(ユーザーの指定)
            }
            if (f.isNear(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), WORK_MARGIN)) {
                near = f;
                break;
            }
            if (this.pikmin.isWorker() || (f.id() == this.lastForestId && now - this.lastWorkTime <= RETURN_TICKS)) {
                back = f;
            }
        }
        if (near == null) {
            this.debugReason = "not-near(back=" + (back != null) + ", hasItem=" + this.pikmin.getItemCarrier().hasItemToCollect() + ")";
            // 範囲から離れている: 係はいつでも、ほかはさっきまで切っていたら、戻る(運ぶアイテムがあればそちらが先)
            if (back != null && !this.pikmin.getItemCarrier().hasItemToCollect()) {
                this.returnTo = back.center();
                this.forest = back;
                return true;
            }
            return false;
        }
        this.forest = near;
        if (this.pikmin.getCollectorRole() == PikminEntity.COLLECT_LUMBER) {
            this.debugReason = "collector";
            return false;   // 回収役は登らずに、落ちた原木を運ぶ(ItemCarrier)
        }
        // 1. 切る木
        BlockPos tree = this.findTree(level, near);
        if (tree != null) {
            this.base = tree;
            this.phase = Phase.APPROACH;
            this.claim(tree.asLong(), now);
            return true;
        }
        // 2. 苗木を植える(オンの範囲だけ)
        BlockPos stump = this.findStump(level, near);
        if (stump != null) {
            this.base = stump;
            this.phase = this.held.isEmpty() ? Phase.FETCH : Phase.PLANT;
            STUMP_CLAIMS.put(stump.asLong(), now + CLAIM_TICKS);
            return true;
        }
        this.nextSearchTime = now + SEARCH_INTERVAL_IDLE;
        this.debugReason = "no-tree(" + this.debugFind + ")";
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.phase == Phase.CLIMB || this.phase == Phase.DESCEND) {
            return this.pikmin.isAlive() && !this.calledAway() && this.pikmin.getTarget() == null;   // 登っている間は続ける
        }
        if (this.workOwner() == null || this.pikmin.isRestTime()) {
            return false;   // 夕方・夜は休む
        }
        if (this.returnTo != null) {
            return this.walkTicks < GIVE_UP_TICKS * 3 && this.forest != null
                    && !this.forest.isNear(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), WORK_MARGIN);
        }
        return this.phase != null && this.base != null;
    }

    @Override
    public void start() {
        this.running = true;
        this.pikmin.setLevelingDigPos(this.base != null ? this.base : this.pikmin.blockPosition());
        this.repathTimer = 0;
        this.walkTicks = 0;
        this.plantTimer = PLANT_DELAY;
        if (!this.held.isEmpty()) {
            this.pikmin.setCarriedDisplay(this.held.copyWithCount(1));
        }
    }

    @Override
    public void stop() {
        this.running = false;
        this.lastRunTime = this.pikmin.level().getGameTime();
        this.debugReason = "stopped(phase=" + this.phase + ", walk=" + this.walkTicks + ")";
        this.endClimb();
        this.pikmin.getNavigation().stop();
        this.pikmin.setLevelingDigPos(null);
        if (this.base != null) {
            Map<Integer, Long> climbers = CLAIMS.get(this.base.asLong());
            if (climbers != null) {
                climbers.remove(this.pikmin.getId());
            }
            STUMP_CLAIMS.remove(this.base.asLong());
        }
        // 途中でやめた(笛で呼ばれた・敵が来た など): 切った原木はその場に落とす
        if (!this.pile.isEmpty() && this.pikmin.level() instanceof ServerLevel) {
            for (ItemStack stack : this.pile) {
                this.pikmin.spawnAtLocation(stack, 0.3F);
            }
        }
        this.pile.clear();
        if (!this.held.isEmpty() && this.calledAway()) {
            this.dropHeld();
        }
        this.phase = null;
        this.base = null;
        this.returnTo = null;
        this.cutting = null;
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
            this.walkTicks++;
            if (--this.repathTimer <= 0 || this.pikmin.getNavigation().isDone()) {
                this.repathTimer = REPATH_TICKS;
                this.pikmin.getNavigation().moveTo(this.returnTo.getX() + 0.5D, this.returnTo.getY(),
                        this.returnTo.getZ() + 0.5D, MOVE_SPEED);
            }
            return;
        }
        if (this.phase == null || this.base == null) {
            return;
        }
        if (this.phase == Phase.FETCH || this.phase == Phase.PLANT) {
            STUMP_CLAIMS.put(this.base.asLong(), level.getGameTime() + CLAIM_TICKS);
        } else {
            this.claim(this.base.asLong(), level.getGameTime());
        }
        switch (this.phase) {
            case APPROACH -> this.tickApproach(level);
            case CLIMB -> this.tickClimb(level);
            case DESCEND -> this.tickDescend(level);
            case FETCH -> this.tickFetch(level);
            case PLANT -> this.tickPlant(level);
        }
    }

    // 木に登っていることを覚える(いっしょに登れるのは MAX_CLIMBERS 匹まで)
    private void claim(long tree, long now) {
        CLAIMS.computeIfAbsent(tree, k -> new HashMap<>()).put(this.pikmin.getId(), now + CLAIM_TICKS);
    }

    // その木に登っている中での、自分の順番(ピクミンの番号の小さい順。0から)
    private int climbSlot(long now) {
        Map<Integer, Long> climbers = CLAIMS.get(this.base.asLong());
        if (climbers == null) {
            return 0;
        }
        int slot = 0;
        for (Map.Entry<Integer, Long> e : climbers.entrySet()) {
            if (e.getKey() < this.pikmin.getId() && e.getValue() >= now) {
                slot++;
            }
        }
        return slot;
    }

    // その木に、ほかに何匹登っているか
    private int climbers(long tree, long now) {
        Map<Integer, Long> climbers = CLAIMS.get(tree);
        if (climbers == null) {
            return 0;
        }
        climbers.values().removeIf(until -> until < now);
        return (int) climbers.keySet().stream().filter(id -> id != this.pikmin.getId()).count();
    }

    // ---- 木を切る ----

    private void tickApproach(ServerLevel level) {
        BlockPos b = this.base;
        if (LumberData.treeLogs(level, b).isEmpty()) {
            this.phase = null;   // もう切られた
            return;
        }
        double dx = this.pikmin.getX() - (b.getX() + 0.5D);
        double dz = this.pikmin.getZ() - (b.getZ() + 0.5D);
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        boolean stuckNear = this.walkTicks >= STUCK_TICKS && horizontal <= CLIMB_START_REACH_STUCK;
        if ((horizontal <= CLIMB_START_REACH || stuckNear)
                && Math.abs(this.pikmin.getY() - b.getY()) <= (stuckNear ? CLIMB_START_HEIGHT_STUCK : 1.5D)) {
            // 登り始める: 幹の、いま立っている側にはりつく
            this.ground = this.pikmin.blockPosition();
            this.sideDir = horizontal > 0.01D ? new Vec3(dx / horizontal, 0.0D, dz / horizontal) : new Vec3(1.0D, 0.0D, 0.0D);
            this.pikmin.getNavigation().stop();
            this.pikmin.setNoGravity(true);
            this.pikmin.noPhysics = true;
            this.climbPos = this.pikmin.position();
            this.footPos = new Vec3(b.getX() + 0.5D + this.sideDir.x * SIDE_OFFSET, this.pikmin.getY(),
                    b.getZ() + 0.5D + this.sideDir.z * SIDE_OFFSET);
            this.atTrunk = false;
            this.phase = Phase.CLIMB;
            this.cutting = null;
            return;
        }
        this.walkToward(level, b);
    }

    private void tickClimb(ServerLevel level) {
        this.holdStill();
        if (this.pikmin.isRestTime()) {
            this.phase = Phase.DESCEND;   // 夕方: 切るのをやめて下りる(生活リズム。切った原木は運んでから休む)
            return;
        }
        List<BlockPos> logs = LumberData.treeLogs(level, this.base);
        if (logs.isEmpty()) {
            this.phase = Phase.DESCEND;   // 全部切った: 下りる
            return;
        }
        // まず、地面の高さのまま幹のすぐ横へ寄る(そこから真上へ登る)
        if (!this.atTrunk && this.footPos != null) {
            this.face(this.base);
            if (!this.moveToward(this.footPos, TRUNK_WALK_SPEED)) {
                return;
            }
            this.atTrunk = true;
            this.ground = BlockPos.containing(this.footPos);
        }
        // いちばん上の原木(同じ高さなら近いもの)。切っても枝が途中で切れない原木(先っぽ)の中から選ぶ
        List<BlockPos> tips = LumberData.cuttableLogs(level, this.base);
        if (tips.isEmpty()) {
            tips = logs;
        }
        BlockPos top = tips.get(0);
        for (BlockPos p : tips) {
            if (p.getY() > top.getY() || (p.getY() == top.getY()
                    && p.distToCenterSqr(this.pikmin.position()) < top.distToCenterSqr(this.pikmin.position()))) {
                top = p;
            }
        }
        // 大勢で登るとき: 原木の空いている面の、近くて空いている場所にはりつく(空中に浮かない。ユーザーの指定)。
        // その原木があるうちは動かない(場所が入れかわると、原木の中を通って真っ黒に見えた)
        Vec3 desired = this.anchorFor(level, logs, top);
        this.face(top);
        boolean reached = this.moveToward(desired, CLIMB_SPEED);
        if (!reached) {
            return;   // まだ登っている途中
        }
        if (!top.equals(this.cutting)) {
            this.cutting = top;
            this.hitTimer = HIT_INTERVAL;
        }
        if (--this.hitTimer > 0) {
            return;
        }
        this.hitTimer = HIT_INTERVAL;
        BlockState state = level.getBlockState(top);
        this.pikmin.triggerAnim("attack_controller", "attack");
        this.pikmin.swing(InteractionHand.MAIN_HAND);
        // たたいた量は、同じ原木をたたくみんなで合わせる
        long now = level.getGameTime();
        float[] shared = SHARED_PROGRESS.get(top.asLong());
        if (shared == null || now - (long) shared[1] > PROGRESS_RESET_TICKS) {
            shared = new float[]{0.0F, now};
            SHARED_PROGRESS.put(top.asLong(), shared);
        }
        shared[0] += (float) (this.pikmin.getAttributeValue(Attributes.ATTACK_DAMAGE) * this.pikmin.getVeteranWorkMultiplier());   // ベテランは少し速い
        shared[1] = now;
        float need = Math.max(MIN_WORK, state.getDestroySpeed(level, top) * WORK_PER_HARDNESS);
        if (shared[0] < need) {
            level.destroyBlockProgress(crackId(top), top, Math.min(9, (int) (shared[0] / need * 10.0F)));
            level.playSound(null, top, state.getSoundType(level, top, this.pikmin).getHitSound(), SoundSource.NEUTRAL, 0.6F, 1.0F);
            return;
        }
        level.destroyBlockProgress(crackId(top), top, -1);
        SHARED_PROGRESS.remove(top.asLong());
        // 持ち主が壊したのと同じように、土地の保護を守る(持ち主がいないときは見ない)
        Player owner = this.pikmin.getOwner();
        if (owner instanceof ServerPlayer serverOwner && (!level.mayInteract(serverOwner, top)
                || MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, top, state, serverOwner)))) {
            this.phase = Phase.DESCEND;   // 切ってはいけない木: やめて下りる
            this.ignored.put(this.base.asLong(), level.getGameTime() + GIVE_UP_TICKS * 6L);
            return;
        }
        // 植えたい苗木(この原木と同じ種類)を覚える
        Item sapling = saplingFor(state.getBlock());
        if (sapling != null) {
            PREFERRED_SAPLING.put(this.base.asLong(), sapling);
        }
        List<ItemStack> logDrops = Block.getDrops(state, level, top, null, this.pikmin, new ItemStack(Items.IRON_AXE));
        if (this.forest != null && LumberData.get(level).getCollectors(this.forest.id()) > 0) {
            // 回収役がいる: 持たずに、幹の根元(登り始めた地面)へ落とす。回収役が拾って運ぶ。登ったまま次の原木を切る
            Vec3 drop = this.footPos != null ? this.footPos
                    : new Vec3(this.base.getX() + 0.5D, this.base.getY(), this.base.getZ() + 0.5D);
            for (ItemStack stack : logDrops) {
                if (!stack.isEmpty()) {
                    net.minecraft.world.entity.item.ItemEntity item = new net.minecraft.world.entity.item.ItemEntity(
                            level, drop.x, drop.y + 0.3D, drop.z, stack.copy());
                    item.setDeltaMovement(Vec3.ZERO);
                    level.addFreshEntity(item);
                }
            }
        } else {
            addToPile(logDrops);
        }
        level.destroyBlock(top, false, this.pikmin);
        PlacedBlocks.get(level).forget(top);
        this.cutting = null;
        this.lastWorkTime = level.getGameTime();
        this.pikmin.setLevelingWorkTime(this.lastWorkTime);
        if (this.forest != null) {
            this.lastForestId = this.forest.id();
        }
    }

    // はりつく場所: 原木の、横(北・東・南・西)が原木でなく、すりぬけられる面(空気・葉など)に、高さをかえて ANCHORS_PER_FACE か所ずつ。
    // いまの場所の原木が残っていればそのまま。なければ、ほかの子が使っていない、いちばん上の原木に近い場所(全部使われていたら、空いていなくても)
    private Vec3 anchorFor(ServerLevel level, List<BlockPos> logs, BlockPos top) {
        java.util.Set<Long> logSet = new java.util.HashSet<>();
        for (BlockPos p : logs) {
            logSet.add(p.asLong());
        }
        Map<Anchor, Integer> claims = ANCHOR_CLAIMS.computeIfAbsent(this.base.asLong(), k -> new HashMap<>());
        // もう登っていない子・なくなった原木の場所は、空ける
        Map<Integer, Long> climbers = CLAIMS.get(this.base.asLong());
        long now = level.getGameTime();
        claims.entrySet().removeIf(e -> !logSet.contains(e.getKey().log())
                || climbers == null || climbers.getOrDefault(e.getValue(), -1L) < now);
        if (this.myAnchor != null && logSet.contains(this.myAnchor.log())
                && Integer.valueOf(this.pikmin.getId()).equals(claims.get(this.myAnchor))) {
            Vec3 at = this.anchorPos(level, this.myAnchor);
            if (at != null) {
                return at;
            }
        }
        if (this.myAnchor != null) {
            claims.remove(this.myAnchor, this.pikmin.getId());
            this.myAnchor = null;
        }
        Vec3 here = this.climbPos != null ? this.climbPos : this.pikmin.position();
        Vec3 topCenter = Vec3.atCenterOf(top);
        Anchor bestFree = null;
        Vec3 bestFreePos = null;
        double bestFreeDist = Double.MAX_VALUE;
        Anchor bestAny = null;
        Vec3 bestAnyPos = null;
        double bestAnyDist = Double.MAX_VALUE;
        for (BlockPos log : logs) {
            for (int face = 0; face < 4; face++) {
                for (int k = 0; k < ANCHORS_PER_FACE; k++) {
                    Anchor a = new Anchor(log.asLong(), face, k);
                    Vec3 at = this.anchorPos(level, a);
                    if (at == null) {
                        break;   // この面は、はりつけない
                    }
                    // いちばん上の原木(たたく所)に近い場所を先に。同じくらいなら、いまの位置に近い場所
                    double d = at.distanceToSqr(topCenter) + NEAR_ME_WEIGHT * at.distanceToSqr(here);
                    if (d < bestAnyDist) {
                        bestAny = a;
                        bestAnyPos = at;
                        bestAnyDist = d;
                    }
                    if (!claims.containsKey(a) && d < bestFreeDist) {
                        bestFree = a;
                        bestFreePos = at;
                        bestFreeDist = d;
                    }
                }
            }
        }
        Anchor pick = bestFree != null ? bestFree : bestAny;
        if (pick == null) {
            return new Vec3(top.getX() + 0.5D + this.sideDir.x * SIDE_OFFSET, top.getY(), top.getZ() + 0.5D + this.sideDir.z * SIDE_OFFSET);
        }
        this.myAnchor = pick;
        if (bestFree != null) {
            claims.put(pick, this.pikmin.getId());
        }
        return bestFree != null ? bestFreePos : bestAnyPos;
    }

    // ★はりつく場所を選ぶとき、いまの位置の近さをどれくらい見るか(いちばん上の原木の近さに対して)
    private static final double NEAR_ME_WEIGHT = 0.25D;

    private static final Direction[] FACES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    // その場所の位置(はりつけない面なら null)
    @Nullable
    private Vec3 anchorPos(ServerLevel level, Anchor a) {
        BlockPos log = BlockPos.of(a.log());
        Direction dir = FACES[a.face()];
        BlockPos side = log.relative(dir);
        if (LumberData.isLog(level, side) || level.getBlockState(side).isSolidRender(level, side)) {
            return null;   // 原木・ふさがったブロックのとなり(はりつけない)
        }
        double offset = 0.5D + this.pikmin.getBbWidth() / 2.0D + ANCHOR_GAP;
        double h = this.pikmin.getBbHeight();
        double y = log.getY() + (1.0D - h) * (ANCHORS_PER_FACE == 1 ? 0.5D : 1.0D - (double) a.level() / (ANCHORS_PER_FACE - 1));
        return new Vec3(log.getX() + 0.5D + dir.getStepX() * offset, y, log.getZ() + 0.5D + dir.getStepZ() * offset);
    }

    private void tickDescend(ServerLevel level) {
        this.holdStill();
        BlockPos g = this.ground != null ? this.ground : this.base;
        Vec3 down = this.atTrunk && this.footPos != null ? this.footPos : new Vec3(g.getX() + 0.5D, g.getY(), g.getZ() + 0.5D);
        if (!this.moveToward(down, DESCEND_SPEED)) {   // 幹にそって真下へ下りる
            return;
        }
        this.endClimb();
        UUID owner = this.pikmin.getOwnerUUID();
        LumberData.Forest f = this.forest == null || owner == null ? null : LumberData.get(level).getForest(owner, this.forest.id());
        if (!this.pile.isEmpty()) {
            this.pikmin.getItemCarrier().carryHarvest(new ArrayList<>(this.pile),
                    f != null ? StorageData.forForest(level, owner, f) : null);
            this.pile.clear();
        }
        // 苗木を植える(オンの範囲): 根元を覚える
        if (f != null && f.replant() && owner != null && !LumberData.isBamboo(level, this.base)   // 竹は根元を残すので植えない
                && LumberData.treeLogs(level, this.base).isEmpty()) {
            LumberData.get(level).addStump(owner, f.id(), this.base);
        }
        this.phase = null;
        this.nextSearchTime = 0;
    }

    // 下りた・やめた: 重さと当たり判定を元に戻す
    private void endClimb() {
        if (this.myAnchor != null && this.base != null) {
            Map<Anchor, Integer> claims = ANCHOR_CLAIMS.get(this.base.asLong());
            if (claims != null) {
                claims.remove(this.myAnchor, this.pikmin.getId());
                if (claims.isEmpty()) {
                    ANCHOR_CLAIMS.remove(this.base.asLong());
                }
            }
        }
        this.myAnchor = null;
        this.pikmin.setClimbAnchor(null, 0.0F, null);
        this.climbPos = null;
        if (this.pikmin.noPhysics) {
            this.pikmin.noPhysics = false;
            this.pikmin.setNoGravity(false);
            if (this.cutting != null) {
                this.pikmin.level().destroyBlockProgress(crackId(this.cutting), this.cutting, -1);
            }
            // 幹・葉・枝の中や、木の上の空中で終わったら(大きな木で窒息していた・途中でやめると高い所から落ちた)、
            // 登り始めた地面のまわりの、空いている所へ下ろす
            Vec3 groundRef = this.footPos != null ? this.footPos
                    : this.ground != null ? new Vec3(this.ground.getX() + 0.5D, this.ground.getY(), this.ground.getZ() + 0.5D)
                    : null;
            boolean stuck = !this.pikmin.level().noCollision(this.pikmin, this.pikmin.getBoundingBox());
            boolean high = groundRef != null && this.pikmin.getY() > groundRef.y + END_CLIMB_MAX_DROP;
            if (groundRef != null && (stuck || high)) {
                Vec3 spot = this.pikmin.findFreeSpotNear(groundRef);
                this.pikmin.setPos(spot.x, spot.y, spot.z);
                this.pikmin.setDeltaMovement(Vec3.ZERO);
            }
            this.pikmin.fallDistance = 0.0F;
            this.pikmin.protectFromCrowding(END_CLIMB_PROTECT_TICKS);   // 念のため、少しの間は窒息しない
        }
    }

    // 登っている間: その場に止める(自分で動かす)・窒息しない
    private void holdStill() {
        this.pikmin.getNavigation().stop();
        this.pikmin.getMoveControl().setWantedPosition(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), 0.0D);
        this.pikmin.setDeltaMovement(Vec3.ZERO);
        this.pikmin.protectFromCrowding(20);
        this.pikmin.fallDistance = 0.0F;
    }

    // その点へ近づける(壁をすりぬける)。着いたら true。
    // 位置は climbPos で覚え、ピクミンの動く処理が全部終わったあとに、そこへ置き直す(PikminEntity.setClimbAnchor)。
    // (調べる記録で分かった: 動く処理で毎tick上へずらされて、着いた状態が続かず、たたき始めなかった)
    private boolean moveToward(Vec3 to, double speed) {
        Vec3 here = this.climbPos != null ? this.climbPos : this.pikmin.position();
        Vec3 d = to.subtract(here);
        double len = d.length();
        boolean reached = len <= speed;
        this.climbPos = reached ? to : here.add(d.scale(speed / len));
        this.pikmin.setPos(this.climbPos.x, this.climbPos.y, this.climbPos.z);
        BlockPos g = this.ground != null ? this.ground : this.base;
        this.pikmin.setClimbAnchor(this.climbPos, this.climbYaw,
                g == null ? null : new Vec3(g.getX() + 0.5D, g.getY(), g.getZ() + 0.5D));
        return reached;
    }

    // その原木のほうを向く(登っている間は、動く処理のあとにも PikminEntity がこの向きに置き直す)
    private void face(BlockPos pos) {
        Vec3 from = this.climbPos != null ? this.climbPos : this.pikmin.position();
        double dx = pos.getX() + 0.5D - from.x;
        double dz = pos.getZ() + 0.5D - from.z;
        this.climbYaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        this.pikmin.setYRot(this.climbYaw);
        this.pikmin.yBodyRot = this.climbYaw;
        this.pikmin.yHeadRot = this.climbYaw;
    }

    private void addToPile(List<ItemStack> drops) {
        for (ItemStack drop : drops) {
            if (drop.isEmpty()) {
                continue;
            }
            ItemStack stack = drop.copy();
            for (ItemStack held : this.pile) {
                if (ItemStack.isSameItemSameTags(held, stack)) {
                    int move = Math.min(stack.getCount(), held.getMaxStackSize() - held.getCount());
                    held.grow(move);
                    stack.shrink(move);
                }
            }
            if (!stack.isEmpty()) {
                this.pile.add(stack);
            }
        }
    }

    private static int crackId(BlockPos pos) {
        return -1 - (Long.hashCode(pos.asLong() * 31L) & 0x3FFFFFFF);
    }

    // その原木と同じ種類の苗木(なければ null)。マングローブはマングローブの芽
    @Nullable
    private static Item saplingFor(Block log) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(log);
        if (id == null) {
            return null;
        }
        String path = id.getPath().replace("stripped_", "").replace("_log", "").replace("_wood", "");
        String sapling = path.equals("mangrove") ? "mangrove_propagule" : path + "_sapling";
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id.getNamespace(), sapling));
        return item == null || item == Items.AIR ? null : item;
    }

    // ---- 苗木を植える ----

    private void tickFetch(ServerLevel level) {
        LumberData.Forest f = this.currentForest(level);
        UUID storeOwner = this.pikmin.getOwnerUUID();
        StorageData.Target store = f == null ? null : StorageData.forForest(level, storeOwner, f);
        BlockPos chest = store == null ? null : store.nearest(level, storeOwner, this.pikmin.position());
        if (chest == null || !isStumpSpot(level, this.base)) {
            this.phase = null;
            return;
        }
        double cx = chest.getX() + 0.5D, cy = chest.getY() + 0.5D, cz = chest.getZ() + 0.5D;
        this.pikmin.getLookControl().setLookAt(cx, cy, cz);
        if (this.pikmin.distanceToSqr(cx, cy, cz) <= CHEST_REACH * CHEST_REACH) {
            IItemHandler h = store.handler(level, storeOwner);   // 倉庫なら、倉庫全部の中から取れる
            this.held = h == null ? ItemStack.EMPTY : takeSapling(level, h, this.base);
            if (this.held.isEmpty()) {
                this.phase = null;
                return;
            }
            this.pikmin.setCarriedDisplay(this.held.copyWithCount(1));
            this.pikmin.swing(InteractionHand.MAIN_HAND);
            this.phase = Phase.PLANT;
            this.walkTicks = 0;
            this.repathTimer = 0;
            return;
        }
        this.walkToward(level, chest);
    }

    private void tickPlant(ServerLevel level) {
        BlockPos pos = this.base;
        UUID owner = this.pikmin.getOwnerUUID();
        LumberData.Forest f = this.currentForest(level);
        if (f == null || owner == null || !isStumpSpot(level, pos)) {
            if (f != null && owner != null) {
                LumberData.get(level).removeStump(owner, f.id(), pos);
            }
            this.phase = null;
            return;
        }
        if (this.pikmin.getBoundingBox().inflate(PLANT_REACH).intersects(new AABB(pos))) {
            this.pikmin.getNavigation().stop();
            if (--this.plantTimer > 0) {
                return;
            }
            if (this.held.getItem() instanceof BlockItem blockItem && blockItem.getBlock().defaultBlockState().canSurvive(level, pos)) {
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
            }
            LumberData.get(level).removeStump(owner, f.id(), pos);
            PREFERRED_SAPLING.remove(pos.asLong());
            this.phase = null;
            this.nextSearchTime = 0;
            return;
        }
        this.walkToward(level, pos);
    }

    @Nullable
    private LumberData.Forest currentForest(ServerLevel level) {
        UUID owner = this.pikmin.getOwnerUUID();
        return this.forest == null || owner == null ? null : LumberData.get(level).getForest(owner, this.forest.id());
    }

    // 苗木を植えられる根元か(空いていて、下が土など)
    private static boolean isStumpSpot(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).isAir()
                && canHoldSapling(level, pos);
    }

    private static boolean canHoldSapling(ServerLevel level, BlockPos pos) {
        return net.minecraft.world.level.block.Blocks.OAK_SAPLING.defaultBlockState().canSurvive(level, pos)
                || net.minecraft.world.level.block.Blocks.MANGROVE_PROPAGULE.defaultBlockState().canSurvive(level, pos);
    }

    @Nullable
    private static IItemHandler handler(ServerLevel level, BlockPos chest) {
        if (!level.isLoaded(chest)) {
            return null;
        }
        net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(chest);
        return be == null ? null : be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
    }

    // チェストから苗木を1個(同じ種類を優先。そこで育つもの)
    private static ItemStack takeSapling(ServerLevel level, IItemHandler h, BlockPos pos) {
        Item preferred = PREFERRED_SAPLING.get(pos.asLong());
        int fallback = -1;
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack stack = h.getStackInSlot(i);
            if (stack.isEmpty() || !stack.is(ItemTags.SAPLINGS) || !(stack.getItem() instanceof BlockItem blockItem)
                    || !blockItem.getBlock().defaultBlockState().canSurvive(level, pos)) {
                continue;
            }
            if (preferred == null || stack.is(preferred)) {
                return h.extractItem(i, 1, false);
            }
            if (fallback < 0) {
                fallback = i;
            }
        }
        return fallback >= 0 ? h.extractItem(fallback, 1, false) : ItemStack.EMPTY;
    }

    private static boolean hasSapling(ServerLevel level, IItemHandler h, BlockPos pos) {
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack stack = h.getStackInSlot(i);
            if (!stack.isEmpty() && stack.is(ItemTags.SAPLINGS) && stack.getItem() instanceof BlockItem blockItem
                    && blockItem.getBlock().defaultBlockState().canSurvive(level, pos)) {
                return true;
            }
        }
        return false;
    }

    // ---- 探す ----

    // 切る木: 範囲の中の、根元(下が原木でない原木)で、ほかのピクミンが登っていないもの。いちばん近いもの
    @Nullable
    private BlockPos findTree(ServerLevel level, LumberData.Forest f) {
        long now = level.getGameTime();
        STUMP_CLAIMS.values().removeIf(until -> until < now);
        SHARED_PROGRESS.values().removeIf(p -> now - (long) p[1] > PROGRESS_RESET_TICKS);
        this.ignored.values().removeIf(until -> until < now);
        List<BlockPos> found = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = f.minX(); x <= f.maxX(); x++) {
            for (int z = f.minZ(); z <= f.maxZ(); z++) {
                for (int y = f.yMin(); y <= f.yMax(); y++) {
                    // 空気だけの区切りには原木がないので飛ばす(範囲の高さを高くしても重くならないように)
                    if (((y & 15) == 0 || y == f.yMin()) && AreaHeight.sectionOnlyAir(level, x, y, z)) {
                        y |= 15;
                        continue;
                    }
                    m.set(x, y, z);
                    if (!level.isLoaded(m)) {
                        continue;
                    }
                    if (LumberData.isBamboo(level, m)) {
                        // 竹: いちばん下の竹が根元(1本だけの竹は、もう切ったあと = 残しておく)
                        if (!LumberData.isBambooBase(level, m)) {
                            break;
                        }
                    } else if (!LumberData.isLog(level, m) || LumberData.isLog(level, m.below())) {
                        continue;
                    }
                    long key = m.asLong();
                    if (this.climbers(key, now) < MAX_CLIMBERS && !this.ignored.containsKey(key)) {
                        found.add(m.immutable());
                    }
                    break;   // この列は、いちばん下の根元だけ
                }
            }
        }
        found.sort(java.util.Comparator.comparingDouble(p -> p.distToCenterSqr(this.pikmin.position())));
        int noSpot = 0;
        int noPath = 0;
        int tries = PATH_CANDIDATES;
        // 道が見つからない・立つ場所がない木しかないときは、いちばん近い木へ向かう(調べる記録で分かった: 近くの木が全部
        // 「道がない」になって、50匹近くが1分以上棒立ちだった。根元のそばまで来られなければ、APPROACH が離れた所から登り始める)
        BlockPos fallback = null;
        for (BlockPos pos : found) {
            BlockPos spot = this.standSpot(level, pos);
            if (spot == null) {
                noSpot++;
                if (fallback == null) {
                    fallback = pos;
                }
                continue;
            }
            if (this.pikmin.position().distanceTo(Vec3.atBottomCenterOf(spot)) < 1.5D) {
                return pos;
            }
            if (this.pikmin.position().distanceTo(Vec3.atBottomCenterOf(spot)) > PATH_CHECK_RANGE) {
                return pos;   // 遠い: 道は調べずに、歩きながら近づく(近くで着けなければ walkToward があきらめる)
            }
            if (tries-- <= 0) {
                break;
            }
            Path path = this.pikmin.getNavigation().createPath(spot, 1);
            if (path != null && path.canReach()) {
                return pos;
            }
            noPath++;
            if (fallback == null) {
                fallback = pos;
                if (DEBUG) {   // 調べる記録: 道が見つからなかった1本目の様子
                    this.debugPath = " firstNoPath{tree=" + pos.toShortString() + " spot=" + spot.toShortString()
                            + " path=" + (path == null ? "null" : path.getNodeCount() + "nodes end=" + path.getTarget().toShortString()
                            + " last=" + (path.getEndNode() == null ? "-" : path.getEndNode().asBlockPos().toShortString()))
                            + " onGround=" + this.pikmin.onGround() + "}";
                }
            }
        }
        this.debugFind = "trees=" + found.size() + " noSpot=" + noSpot + " noPath=" + noPath + " ignored=" + this.ignored.size()
                + (noPath > 0 ? this.debugPath : "");
        if (DEBUG && fallback != null && noPath + noSpot > 0) {
            LOGGER.info("[LumberDebug] id={} fallback tree={} {}", this.pikmin.getId(), fallback.toShortString(), this.debugFind);
        }
        return fallback;
    }

    private String debugFind = "";
    private String debugPath = "";

    // 苗木を植える根元(植えるのがオン・チェストに苗木があるとき)
    @Nullable
    private BlockPos findStump(ServerLevel level, LumberData.Forest f) {
        if (!f.replant() || f.stumps().isEmpty()) {
            return null;
        }
        if (this.held.isEmpty()) {
            StorageData.Target store = StorageData.forForest(level, this.pikmin.getOwnerUUID(), f);
            IItemHandler h = store == null ? null : store.handler(level, this.pikmin.getOwnerUUID());
            if (h == null) {
                return null;
            }
            for (BlockPos stump : f.stumps()) {
                if (!STUMP_CLAIMS.containsKey(stump.asLong()) && isStumpSpot(level, stump) && hasSapling(level, h, stump)) {
                    return stump;
                }
            }
            return null;
        }
        for (BlockPos stump : f.stumps()) {
            if (!STUMP_CLAIMS.containsKey(stump.asLong()) && isStumpSpot(level, stump)) {
                return stump;
            }
        }
        return null;
    }

    // 根元のそばの立つ場所(横の空いた所で、足もとが固い所。高さは根元の1段下〜1段上)
    @Nullable
    private BlockPos standSpot(ServerLevel level, BlockPos pos) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos side = pos.relative(dir);
            for (int dy = 1; dy >= -1; dy--) {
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

    // そこへ歩く(着かないまま GIVE_UP_TICKS たったら、あきらめる)
    private void walkToward(ServerLevel level, BlockPos pos) {
        if (++this.walkTicks > GIVE_UP_TICKS) {
            if (this.base != null) {
                this.ignored.put(this.base.asLong(), level.getGameTime() + RETRY_TICKS);
            }
            this.phase = null;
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
}
