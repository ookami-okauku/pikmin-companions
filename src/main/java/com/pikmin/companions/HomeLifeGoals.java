package com.pikmin.companions;

import java.util.EnumSet;

import javax.annotation.Nullable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

// 拠点での暮らし(ユーザーの指定。HomeBase):
// ・ResidentStrollGoal: 係でない住人は、拠点の中を自由に歩く。拠点の外にいたら拠点へ戻る
// ・WorkerFleeGoal: 係は、敵が近づいたら逃げまどう(敵がいなくなったら仕事に戻る)
// ・inGuardArea: 住人が攻撃しに行くのは、拠点(+GUARD_MARGIN)に入ってきた敵だけ(PikminEntity.DismissedTargetGoal)
public final class HomeLifeGoals {

    private HomeLifeGoals() {
    }

    @Nullable
    private static HomeBase.Base baseOf(PikminEntity pikmin) {
        if (!(pikmin.level() instanceof ServerLevel level) || pikmin.getOwnerUUID() == null) {
            return null;
        }
        return HomeBase.get(level).getBase(pikmin.getOwnerUUID());
    }

    // 拠点の住人・係が、拠点の外を通らずに歩く(ユーザーの指定: 散歩・遊びでフェンスをくぐって拠点の外へ出て、外の敵にやられていた)。
    // 道が拠点の外へ出るなら、外へ出る手前までにする(拠点の外にいるときは、拠点に入るまでの道はそのまま)。拠点がなければふつうに歩く。
    // 歩き始めたら true
    static boolean moveInsideBase(PikminEntity pikmin, double x, double y, double z, double speed) {
        HomeBase.Base base = baseOf(pikmin);
        if (base == null) {
            return pikmin.getNavigation().moveTo(x, y, z, speed);
        }
        net.minecraft.world.level.pathfinder.Path path = pikmin.getNavigation().createPath(x, y, z, 1);
        if (path == null) {
            return false;
        }
        boolean wasInside = false;
        for (int i = 0; i < path.getNodeCount(); i++) {
            net.minecraft.world.level.pathfinder.Node node = path.getNode(i);
            boolean inside = base.isInside(node.x + 0.5D, node.y, node.z + 0.5D, 0.0D);
            if (inside) {
                wasInside = true;
            } else if (wasInside) {
                if (i <= 1) {
                    return false;   // すぐ外へ出る道しかない: 歩かない
                }
                path.truncateNodes(i);   // 拠点の外へ出る手前で止まる
                break;
            }
        }
        return pikmin.getNavigation().moveTo(path, speed);
    }

    static boolean moveInsideBase(PikminEntity pikmin, net.minecraft.world.entity.Entity target, double speed) {
        return moveInsideBase(pikmin, target.getX(), target.getY(), target.getZ(), speed);
    }

    // ★勇敢な子が、拠点のまわりの敵に向かっていく広さ(GUARD_MARGIN に足す、ブロック)
    private static final double BRAVE_GUARD_EXTRA = 8.0D;

    // その敵が、持ち主の拠点(+GUARD_MARGIN)の中にいるか
    public static boolean inGuardArea(PikminEntity pikmin, @Nullable LivingEntity target) {
        if (pikmin.hasPersonality(PikminEntity.PERSONALITY_TIMID)) {
            return false;   // こわがりは戦わずに逃げる(WorkerFleeGoal)
        }
        HomeBase.Base base = baseOf(pikmin);
        // 勇敢な子は、もっと外の敵にも向かっていく
        double margin = HomeBase.GUARD_MARGIN + (pikmin.hasPersonality(PikminEntity.PERSONALITY_BRAVE) ? BRAVE_GUARD_EXTRA : 0.0D);
        if (target == null || base == null || !base.isInside(target.getX(), target.getY(), target.getZ(), margin)) {
            return false;
        }
        // 夜は、近くの敵だけ(遠くの敵を追いかけ回して、寝ない子がいた)
        return !isNight(pikmin.level()) || target.distanceToSqr(pikmin) <= NIGHT_GUARD_RANGE * NIGHT_GUARD_RANGE;
    }

    // 住人がのんびりしていられるか(戦う・運ぶ・パニックなどをしていない)
    static boolean isIdleResident(PikminEntity p) {
        return p.isResident() && !p.isWorker() && !p.isFollowing() && p.getTarget() == null
                && !p.getItemCarrier().isBusy() && !p.isPanicking() && !p.isDancing() && !p.isDowned()
                && !p.isThrown() && !p.isLatched() && !p.isPassenger() && !p.isShocked();
    }

    // ---- 住人の昼間の自由時間(ユーザーの指定: 散歩・追いかけっこ・花を見る・日なたぼっこ・昼寝) ----
    public static class ResidentStrollGoal extends Goal {
        // ★何かを始める確率(1tick に 1/これ。120 = 平均6秒に1回)・散歩の広さ(ブロック)・速さ・散歩をあきらめるまで(tick)
        private static final int STROLL_CHANCE = 120;
        private static final int STROLL_RANGE = 10;
        private static final double STROLL_SPEED = 0.8D;
        private static final double RETURN_SPEED = 1.1D;
        private static final int GIVE_UP_TICKS = 200;
        // ★遊びのくじの重み(散歩・追いかけっこ・花を見る・日なたぼっこ・昼寝)。追いかけっこはユーザーの指定で多め
        private static final int W_STROLL = 30;
        private static final int W_CHASE = 25;
        private static final int W_FLOWER = 15;
        private static final int W_SUN = 15;
        private static final int W_NAP = 15;
        // ★追いかけっこ: 相手を探す広さ・時間(tick)・走る速さ・つかまえたとみなす距離・はねる強さ
        private static final double CHASE_PARTNER_RANGE = 10.0D;
        private static final int CHASE_TICKS_MIN = 100;
        private static final int CHASE_TICKS_ADD = 80;
        private static final double CHASE_SPEED = 1.2D;
        // ★追いかけっこ: 逃げる子の速さ(追いかける子より少し速い)・追いかける子が待つ時間(相手が先に逃げる)・つかまえられない時間(tick)
        // (ユーザーの指定: 近くの子どうしだと、始まってすぐつかまえていた)
        private static final double FLEE_SPEED = 1.3D;
        private static final int HEAD_START_TICKS = 30;
        private static final int NO_CATCH_TICKS = 80;
        private static final double CATCH_DISTANCE = 1.2D;
        private static final double TAG_HOP = 0.4D;
        // ★花を見る: 花を探す広さ(横・上下)・見ている時間(tick)
        private static final int FLOWER_RANGE = 8;
        private static final int FLOWER_HEIGHT = 2;
        private static final int FLOWER_TICKS_MIN = 120;
        private static final int FLOWER_TICKS_ADD = 120;
        // ★花を見るときに座る子の割合(ユーザーの指定: 一部の子は座る)
        private static final float FLOWER_SIT_RATIO = 0.5F;
        // ★日なたぼっこ・昼寝の時間(tick)
        private static final int SUN_TICKS_MIN = 200;
        private static final int SUN_TICKS_ADD = 200;
        private static final int NAP_TICKS_MIN = 300;
        private static final int NAP_TICKS_ADD = 300;
        // ★色ごとの好み(ユーザーの指定: 青は水辺・赤は焚き火・羽は飛び回る)のくじの重み(この3色だけ。ほかの色は 0)
        private static final int W_FAVORITE = 20;
        // ★好きな場所を探す広さ(横・上下)・いる時間(tick)
        private static final int FAVORITE_RANGE = 12;
        private static final int FAVORITE_HEIGHT = 3;
        private static final int FAVORITE_TICKS_MIN = 240;
        private static final int FAVORITE_TICKS_ADD = 200;
        // ★焚き火: 焚き火からの距離(ブロック)・座る子の割合
        private static final double FIRE_DISTANCE = 1.8D;
        private static final float FIRE_SIT_RATIO = 0.7F;
        // ★水辺: 水しぶきを上げる確率(1tick に 1/これ)
        private static final int SPLASH_CHANCE = 50;
        // ★羽ピクミンが飛び回る: 回る半径・地面からの高さ(最小〜+追加)・回る点の数・速さ
        private static final double FLY_RADIUS = 4.0D;
        private static final double FLY_HEIGHT_MIN = 2.5D;
        private static final double FLY_HEIGHT_ADD = 2.5D;
        private static final int FLY_POINTS = 6;
        private static final double FLY_SPEED = 1.3D;
        // ★雨宿り(ユーザーの指定: 住人だけ。係は雨でも仕事): 屋根の下を探す広さ(横・上下)・見つからなかったら探し直すまで(tick)・
        //   いちばん長くいる時間(tick。雨がやんだら終わり)・着いたら座る子の割合
        private static final int SHELTER_RANGE = 14;
        private static final int SHELTER_HEIGHT = 3;
        private static final int SHELTER_RETRY_TICKS = 200;
        private static final int SHELTER_TICKS = 2400;
        private static final float SHELTER_SIT_RATIO = 0.5F;
        // ★場所に着いたとみなす距離・場所へ向かうのをあきらめるまで(tick)
        private static final double ARRIVE = 1.4D;
        private static final int REACH_GIVE_UP = 160;

        private enum Activity { STROLL, CHASE, CHASED, FLOWER, SUNBATHE, NAP, WATER, FIRE, FLY, SHELTER, NEAR_OWNER, NEAR_FRIEND, TALK, DANCE }

        // ★性格ごとの、遊びを始める確率(1/これ)・歩く速さの倍率
        private static final int STROLL_CHANCE_LIVELY = 70;
        private static final int STROLL_CHANCE_CALM = 170;
        private static final double SPEED_LIVELY = 1.2D;
        private static final double SPEED_CALM = 0.8D;
        // ★持ち主のそばへ行く(なつき度・甘えんぼう): くじの重み(♥1段階ごと・甘えんぼう)・持ち主までの距離(これより遠いとしない)・
        //   そばの距離・時間(tick)
        private static final int W_NEAR_OWNER_PER_LEVEL = 8;
        private static final int W_NEAR_OWNER_CLINGY = 25;
        private static final double NEAR_OWNER_MAX = 24.0D;
        private static final double NEAR_OWNER_RADIUS = 2.2D;
        private static final int NEAR_OWNER_TICKS_MIN = 200;
        private static final int NEAR_OWNER_TICKS_ADD = 200;
        // ★性格の遊び: くじの重み(さみしがり・おしゃべり・踊り好き・水好き)・相手を探す広さ・時間(tick)・
        //   好奇心旺盛の散歩の広さ・いたずらっ子の速さ
        private static final int W_NEAR_FRIEND = 45;
        private static final int W_TALK = 40;
        private static final int W_DANCE = 30;
        private static final int W_WATER_LOVER = 40;
        private static final double FRIEND_RANGE = 12.0D;
        private static final double TALK_DISTANCE = 1.3D;
        private static final int SOCIAL_TICKS_MIN = 160;
        private static final int SOCIAL_TICKS_ADD = 200;
        private static final int DANCE_TICKS_MIN = 100;
        private static final int DANCE_TICKS_ADD = 120;
        private static final float DANCE_TURN_DEGREES = 12.0F;
        private static final int STROLL_RANGE_CURIOUS = 20;
        private static final double SPEED_MISCHIEF = 1.1D;
        @Nullable
        private net.minecraft.world.entity.player.Player nearOwner;

        private final PikminEntity pikmin;
        @Nullable
        private Activity activity;
        @Nullable
        private PikminEntity partner;
        @Nullable
        private net.minecraft.core.BlockPos flower;
        @Nullable
        private Vec3 spot;
        private boolean arrived;
        private boolean sit;
        // 見る場所(水・焚き火)。羽ピクミンが飛び回るときは、回る真ん中
        @Nullable
        private Vec3 lookAt;
        private int flyIndex;
        private double flyHeight;
        // 雨宿りの場所が見つからなかったら、この時刻まで探さない
        private long shelterRetryAt = 0L;
        private int ticks;
        private int duration;
        private int repath;

        public ResidentStrollGoal(PikminEntity pikmin) {
            this.pikmin = pikmin;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (!isIdleResident(this.pikmin)) {
                return false;
            }
            HomeBase.Base base = baseOf(this.pikmin);
            if (base == null) {
                return false;
            }
            this.reset();
            boolean outside = !base.isInside(this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(), 0.0D);
            if (outside) {
                return this.startStroll(base, true);   // 拠点の外にいたら戻る
            }
            if (isRestTime(this.pikmin.level())) {
                return false;   // 夕方・夜は NightGoal
            }
            // 追いかけられていたら、すぐ逃げる
            PikminEntity chaser = this.pikmin.getChaser();
            if (chaser != null) {
                this.activity = Activity.CHASED;
                this.partner = chaser;
                this.duration = CHASE_TICKS_MIN + CHASE_TICKS_ADD;
                return true;
            }
            // 雨: 空の下にいたら、屋根の下へ雨宿り。屋根の下にいたら、雨がやむまでじっとしている
            if (this.pikmin.level().isRaining()) {
                if (!this.isExposed()) {
                    return false;
                }
                long now = this.pikmin.level().getGameTime();
                if (now >= this.shelterRetryAt) {
                    if (this.startShelter(base)) {
                        return true;
                    }
                    this.shelterRetryAt = now + SHELTER_RETRY_TICKS;   // 屋根が見つからない: しばらくふつうに遊ぶ
                }
            }
            byte per = this.pikmin.getPersonality();
            int chance = per == PikminEntity.PERSONALITY_LIVELY ? STROLL_CHANCE_LIVELY
                    : per == PikminEntity.PERSONALITY_CALM ? STROLL_CHANCE_CALM : STROLL_CHANCE;
            if (this.pikmin.getRandom().nextInt(chance) != 0) {
                return false;
            }
            // くじの重み(性格で変わる)
            int wStroll = W_STROLL;
            int wChase = W_CHASE;
            int wFlower = W_FLOWER;
            int wSun = W_SUN;
            int wNap = W_NAP;
            int wFriend = 0;
            int wTalk = 0;
            int wDance = 0;
            int wWater = 0;
            switch (per) {
                case PikminEntity.PERSONALITY_CALM -> { wChase = 5; wSun = 30; wNap = 30; }
                case PikminEntity.PERSONALITY_LIVELY -> { wStroll = 40; wChase = 50; wSun = 5; wNap = 3; }
                case PikminEntity.PERSONALITY_TIMID -> wChase = 15;
                case PikminEntity.PERSONALITY_FLOWER -> wFlower = 60;
                case PikminEntity.PERSONALITY_SLEEPY -> { wNap = 60; wChase = 10; }
                case PikminEntity.PERSONALITY_MISCHIEF -> { wChase = 60; wNap = 5; }
                case PikminEntity.PERSONALITY_LONELY -> { wFriend = W_NEAR_FRIEND; wStroll = 15; }
                case PikminEntity.PERSONALITY_CURIOUS -> { wStroll = 55; wNap = 5; }
                case PikminEntity.PERSONALITY_CHATTY -> wTalk = W_TALK;
                case PikminEntity.PERSONALITY_SUNNY -> wSun = 60;
                case PikminEntity.PERSONALITY_WATER -> wWater = W_WATER_LOVER;
                case PikminEntity.PERSONALITY_DANCER -> wDance = W_DANCE;
                default -> {
                }
            }
            int favorite = this.hasFavorite() ? W_FAVORITE : 0;
            // 持ち主のそばへ(なつき度・甘えんぼう)。マイペース・はずかしがりは来ない
            int nearOwner = this.ownerForNear(base) != null && per != PikminEntity.PERSONALITY_MYPACE && per != PikminEntity.PERSONALITY_SHY
                    ? W_NEAR_OWNER_PER_LEVEL * this.pikmin.getAffectionLevel()
                    + (per == PikminEntity.PERSONALITY_CLINGY ? W_NEAR_OWNER_CLINGY : 0) : 0;
            int roll = this.pikmin.getRandom().nextInt(wStroll + wChase + wFlower + wSun + wNap + favorite + nearOwner
                    + wFriend + wTalk + wDance + wWater);
            if ((roll -= favorite) < 0) {
                return this.startFavorite(base) || this.startStroll(base, false);
            }
            if ((roll -= nearOwner) < 0) {
                return this.startNearOwner(base) || this.startStroll(base, false);
            }
            if ((roll -= wFriend) < 0) {
                return this.startFriend(Activity.NEAR_FRIEND) || this.startStroll(base, false);
            }
            if ((roll -= wTalk) < 0) {
                return this.startFriend(Activity.TALK) || this.startStroll(base, false);
            }
            if ((roll -= wDance) < 0) {
                return this.startDance();
            }
            if ((roll -= wWater) < 0) {
                return this.startWater(base) || this.startStroll(base, false);
            }
            if ((roll -= wStroll) < 0) {
                return this.startStroll(base, false);
            }
            if ((roll -= wChase) < 0) {
                return this.startChase() || this.startStroll(base, false);
            }
            if ((roll -= wFlower) < 0) {
                return this.startFlower(base) || this.startStroll(base, false);
            }
            if ((roll -= wSun) < 0) {
                return this.startSunbathe(base) || this.startStroll(base, false);
            }
            return this.startNap();
        }

        // 性格で変わる歩く速さの倍率
        private double speedMult() {
            byte per = this.pikmin.getPersonality();
            return per == PikminEntity.PERSONALITY_LIVELY ? SPEED_LIVELY : per == PikminEntity.PERSONALITY_CALM ? SPEED_CALM
                    : per == PikminEntity.PERSONALITY_MISCHIEF ? SPEED_MISCHIEF : 1.0D;
        }

        // さみしがり(そばにいる)・おしゃべり(向かい合って話す): 近くの、のんびりしている住人を相手にする
        private boolean startFriend(Activity kind) {
            PikminEntity best = null;
            double bestD = FRIEND_RANGE * FRIEND_RANGE;
            for (PikminEntity p : this.pikmin.level().getEntitiesOfClass(PikminEntity.class, this.pikmin.getBoundingBox().inflate(FRIEND_RANGE),
                    p -> p != this.pikmin && p.isAlive() && p.isResident() && this.pikmin.getOwnerUUID() != null
                            && this.pikmin.getOwnerUUID().equals(p.getOwnerUUID()))) {
                double d = p.distanceToSqr(this.pikmin);
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
            if (best == null) {
                return false;
            }
            this.partner = best;
            this.activity = kind;
            this.duration = SOCIAL_TICKS_MIN + this.pikmin.getRandom().nextInt(SOCIAL_TICKS_ADD);
            return true;
        }

        // 踊り好き: その場で両手を上げて、くるくる回りながら踊る
        private boolean startDance() {
            this.activity = Activity.DANCE;
            this.duration = DANCE_TICKS_MIN + this.pikmin.getRandom().nextInt(DANCE_TICKS_ADD);
            this.pikmin.getNavigation().stop();
            return true;
        }

        // 持ち主のそばへ行ける(持ち主が拠点の中の近くにいる)なら、その持ち主
        @Nullable
        private net.minecraft.world.entity.player.Player ownerForNear(HomeBase.Base base) {
            net.minecraft.world.entity.player.Player owner = this.pikmin.getOwner();
            if (owner == null || owner.level() != this.pikmin.level() || owner.isSpectator() || !owner.isAlive()
                    || !base.isInside(owner.getX(), owner.getY(), owner.getZ(), 0.0D)
                    || owner.distanceToSqr(this.pikmin) > NEAR_OWNER_MAX * NEAR_OWNER_MAX) {
                return null;
            }
            return owner;
        }

        private void reset() {
            this.nearOwner = null;
            this.activity = null;
            this.partner = null;
            this.flower = null;
            this.spot = null;
            this.arrived = false;
            this.sit = false;
            this.lookAt = null;
            this.flyIndex = 0;
            this.ticks = 0;
            this.repath = 0;
        }

        // ---- 始める ----

        private boolean startStroll(HomeBase.Base base, boolean outside) {
            double cx = Mth.clamp(this.pikmin.getX(), base.minX() + 0.5D, base.maxX() + 0.5D);
            double cz = Mth.clamp(this.pikmin.getZ(), base.minZ() + 0.5D, base.maxZ() + 0.5D);
            int range = outside ? 3 : this.pikmin.hasPersonality(PikminEntity.PERSONALITY_CURIOUS) ? STROLL_RANGE_CURIOUS : STROLL_RANGE;
            int x = Mth.clamp(Mth.floor(cx) + this.pikmin.getRandom().nextInt(range * 2 + 1) - range, base.minX(), base.maxX());
            int z = Mth.clamp(Mth.floor(cz) + this.pikmin.getRandom().nextInt(range * 2 + 1) - range, base.minZ(), base.maxZ());
            int y = this.pikmin.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (!this.pikmin.level().getFluidState(new net.minecraft.core.BlockPos(x, y - 1, z)).isEmpty()) {
                return false;   // 水の上(水に落ちて死ぬ子が多かった)
            }
            this.activity = Activity.STROLL;
            this.duration = GIVE_UP_TICKS;
            return moveInsideBase(this.pikmin, x + 0.5D, y, z + 0.5D, outside ? RETURN_SPEED : STROLL_SPEED * this.speedMult());
        }

        // 持ち主のそばへ行って、持ち主を見ている(ときどきはねる)。持ち主が動いたらついていく
        private boolean startNearOwner(HomeBase.Base base) {
            net.minecraft.world.entity.player.Player owner = this.ownerForNear(base);
            if (owner == null) {
                return false;
            }
            this.nearOwner = owner;
            this.activity = Activity.NEAR_OWNER;
            this.duration = NEAR_OWNER_TICKS_MIN + this.pikmin.getRandom().nextInt(NEAR_OWNER_TICKS_ADD);
            return true;
        }

        // 追いかけっこ: 近くの、のんびりしている住人を追いかける(相手は逃げる)
        private boolean startChase() {
            java.util.UUID owner = this.pikmin.getOwnerUUID();
            PikminEntity best = null;
            double bestDist = CHASE_PARTNER_RANGE * CHASE_PARTNER_RANGE;
            for (PikminEntity p : this.pikmin.level().getEntitiesOfClass(PikminEntity.class,
                    this.pikmin.getBoundingBox().inflate(CHASE_PARTNER_RANGE),
                    p -> p != this.pikmin && owner != null && owner.equals(p.getOwnerUUID()) && isIdleResident(p)
                            && p.getRelaxPose() == PikminEntity.RELAX_NONE && p.getChaser() == null)) {
                double d = p.distanceToSqr(this.pikmin);
                if (d < bestDist) {
                    best = p;
                    bestDist = d;
                }
            }
            if (best == null) {
                return false;
            }
            this.activity = Activity.CHASE;
            this.partner = best;
            this.duration = CHASE_TICKS_MIN + this.pikmin.getRandom().nextInt(CHASE_TICKS_ADD);
            best.setChasedBy(this.pikmin.getId(), this.pikmin.level().getGameTime() + this.duration);
            return true;
        }

        // 花を見る: 近くの(拠点の中の)花のそばへ行って、しばらく花のほうを向く
        private boolean startFlower(HomeBase.Base base) {
            if (this.pikmin.hasPersonality(PikminEntity.PERSONALITY_FLOWER) && !(this.pikmin instanceof WingPikminEntity)) {
                boolean ok = this.startFlowerInner(base);
                if (ok) {
                    this.sit = true;   // 花好きは、いつも座ってじっと見る
                }
                return ok;
            }
            return this.startFlowerInner(base);
        }

        private boolean startFlowerInner(HomeBase.Base base) {
            net.minecraft.core.BlockPos here = this.pikmin.blockPosition();
            java.util.List<net.minecraft.core.BlockPos> flowers = new java.util.ArrayList<>();
            for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(
                    here.offset(-FLOWER_RANGE, -FLOWER_HEIGHT, -FLOWER_RANGE), here.offset(FLOWER_RANGE, FLOWER_HEIGHT, FLOWER_RANGE))) {
                if (this.pikmin.level().getBlockState(p).is(net.minecraft.tags.BlockTags.FLOWERS)
                        && base.isInside(p.getX() + 0.5D, p.getY(), p.getZ() + 0.5D, 0.0D)) {
                    flowers.add(p.immutable());
                }
            }
            if (flowers.isEmpty()) {
                return false;
            }
            this.flower = flowers.get(this.pikmin.getRandom().nextInt(flowers.size()));
            this.activity = Activity.FLOWER;
            // 羽ピクミンは座らない(ユーザーの指定: 前のめりの体で、座る姿がうまく作れなかった)
            this.sit = !(this.pikmin instanceof WingPikminEntity) && this.pikmin.getRandom().nextFloat() < FLOWER_SIT_RATIO;
            this.duration = FLOWER_TICKS_MIN + this.pikmin.getRandom().nextInt(FLOWER_TICKS_ADD);
            return true;
        }

        // 日なたぼっこ: 空が見える明るい場所で(雨でない昼)、目を閉じて両手を広げる
        private boolean startSunbathe(HomeBase.Base base) {
            net.minecraft.world.level.Level level = this.pikmin.level();
            if (!level.isDay() || level.isRaining()) {
                return false;
            }
            for (int i = 0; i < 8; i++) {
                int x = Mth.clamp(Mth.floor(this.pikmin.getX()) + this.pikmin.getRandom().nextInt(13) - 6, base.minX(), base.maxX());
                int z = Mth.clamp(Mth.floor(this.pikmin.getZ()) + this.pikmin.getRandom().nextInt(13) - 6, base.minZ(), base.maxZ());
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                net.minecraft.core.BlockPos p = new net.minecraft.core.BlockPos(x, y, z);
                if (level.canSeeSky(p) && level.getFluidState(p.below()).isEmpty()) {
                    this.spot = new Vec3(x + 0.5D, y, z + 0.5D);
                    this.activity = Activity.SUNBATHE;
                    this.duration = SUN_TICKS_MIN + this.pikmin.getRandom().nextInt(SUN_TICKS_ADD);
                    return true;
                }
            }
            return false;
        }

        // ---- 色ごとの好み(ユーザーの指定: 青は水辺・赤は焚き火・羽は飛び回る) ----

        private boolean hasFavorite() {
            return this.pikmin instanceof BluePikminEntity || this.pikmin instanceof RedPikminEntity
                    || this.pikmin instanceof WingPikminEntity;
        }

        private boolean startFavorite(HomeBase.Base base) {
            if (this.pikmin instanceof BluePikminEntity) {
                return this.startWater(base);
            }
            if (this.pikmin instanceof RedPikminEntity) {
                return this.startFire(base);
            }
            if (this.pikmin instanceof WingPikminEntity) {
                return this.startFly(base);
            }
            return false;
        }

        // 立てる場所か(足もとと頭が空いていて、下が固い。水・溶岩の中でない)
        static boolean standable(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos p) {
            net.minecraft.core.BlockPos below = p.below();
            return level.getBlockState(p).getCollisionShape(level, p).isEmpty() && level.getFluidState(p).isEmpty()
                    && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                    && level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP);
        }

        // 青: 水辺へ行って、水をながめる(ときどき水しぶき)
        private boolean startWater(HomeBase.Base base) {
            net.minecraft.world.level.Level level = this.pikmin.level();
            net.minecraft.core.BlockPos here = this.pikmin.blockPosition();
            java.util.List<net.minecraft.core.BlockPos[]> found = new java.util.ArrayList<>();
            for (net.minecraft.core.BlockPos w : net.minecraft.core.BlockPos.betweenClosed(
                    here.offset(-FAVORITE_RANGE, -FAVORITE_HEIGHT, -FAVORITE_RANGE), here.offset(FAVORITE_RANGE, FAVORITE_HEIGHT, FAVORITE_RANGE))) {
                if (!level.getFluidState(w).is(net.minecraft.tags.FluidTags.WATER) || !level.getFluidState(w.above()).isEmpty()
                        || !base.isInside(w.getX() + 0.5D, w.getY(), w.getZ() + 0.5D, 0.0D)) {
                    continue;
                }
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    for (int dy = 0; dy <= 1; dy++) {
                        net.minecraft.core.BlockPos s = w.relative(d).above(dy);
                        if (standable(level, s) && base.isInside(s.getX() + 0.5D, s.getY(), s.getZ() + 0.5D, 0.0D)) {
                            found.add(new net.minecraft.core.BlockPos[] {s.immutable(), w.immutable()});
                        }
                    }
                }
            }
            if (found.isEmpty()) {
                return false;
            }
            net.minecraft.core.BlockPos[] pick = found.get(this.pikmin.getRandom().nextInt(found.size()));
            this.spot = Vec3.atBottomCenterOf(pick[0]);
            this.lookAt = new Vec3(pick[1].getX() + 0.5D, pick[1].getY() + 0.8D, pick[1].getZ() + 0.5D);
            this.activity = Activity.WATER;
            this.duration = FAVORITE_TICKS_MIN + this.pikmin.getRandom().nextInt(FAVORITE_TICKS_ADD);
            return true;
        }

        // 赤: 火のついた焚き火のそばで、あたたまる(多くは座る)
        private boolean startFire(HomeBase.Base base) {
            net.minecraft.world.level.Level level = this.pikmin.level();
            net.minecraft.core.BlockPos here = this.pikmin.blockPosition();
            java.util.List<net.minecraft.core.BlockPos> fires = new java.util.ArrayList<>();
            for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(
                    here.offset(-FAVORITE_RANGE, -FAVORITE_HEIGHT, -FAVORITE_RANGE), here.offset(FAVORITE_RANGE, FAVORITE_HEIGHT, FAVORITE_RANGE))) {
                if (net.minecraft.world.level.block.CampfireBlock.isLitCampfire(level.getBlockState(p))
                        && base.isInside(p.getX() + 0.5D, p.getY(), p.getZ() + 0.5D, 0.0D)) {
                    fires.add(p.immutable());
                }
            }
            if (fires.isEmpty()) {
                return false;
            }
            net.minecraft.core.BlockPos fire = fires.get(this.pikmin.getRandom().nextInt(fires.size()));
            for (int i = 0; i < 8; i++) {
                double a = this.pikmin.getRandom().nextDouble() * Math.PI * 2.0D;
                double x = fire.getX() + 0.5D + Math.cos(a) * FIRE_DISTANCE;
                double z = fire.getZ() + 0.5D + Math.sin(a) * FIRE_DISTANCE;
                for (int dy = 0; dy >= -1; dy--) {
                    net.minecraft.core.BlockPos s = net.minecraft.core.BlockPos.containing(x, fire.getY() + dy, z);
                    if (!s.equals(fire) && standable(level, s)) {
                        this.spot = new Vec3(x, s.getY(), z);
                        this.lookAt = new Vec3(fire.getX() + 0.5D, fire.getY() + 0.4D, fire.getZ() + 0.5D);
                        this.sit = this.pikmin.getRandom().nextFloat() < FIRE_SIT_RATIO;
                        this.activity = Activity.FIRE;
                        this.duration = FAVORITE_TICKS_MIN + this.pikmin.getRandom().nextInt(FAVORITE_TICKS_ADD);
                        return true;
                    }
                }
            }
            return false;
        }

        // 羽: いまの場所のまわりを、高く飛んでくるくる回る
        private boolean startFly(HomeBase.Base base) {
            double cx = Mth.clamp(this.pikmin.getX(), base.minX() + FLY_RADIUS, base.maxX() + 1.0D - FLY_RADIUS);
            double cz = Mth.clamp(this.pikmin.getZ(), base.minZ() + FLY_RADIUS, base.maxZ() + 1.0D - FLY_RADIUS);
            this.lookAt = new Vec3(cx, this.pikmin.getY(), cz);
            this.flyIndex = this.pikmin.getRandom().nextInt(FLY_POINTS);
            this.flyHeight = FLY_HEIGHT_MIN + this.pikmin.getRandom().nextDouble() * FLY_HEIGHT_ADD;
            this.activity = Activity.FLY;
            this.duration = FAVORITE_TICKS_MIN + this.pikmin.getRandom().nextInt(FAVORITE_TICKS_ADD);
            return true;
        }

        // ---- 雨宿り ----

        // 雨に当たる場所にいるか
        private boolean isExposed() {
            // 雨の降るバイオームで、上に屋根(木の葉もふくむ)がない所(砂漠・雪のバイオームでは雨宿りしない)
            return this.pikmin.level().isRainingAt(this.pikmin.blockPosition().above());
        }

        // 近くの屋根の下(空が見えない立てる場所。木の葉の下もよい)へ行く。近い所からいくつか選んで、みんなが1か所に集まりすぎないようにする
        private boolean startShelter(HomeBase.Base base) {
            net.minecraft.world.level.Level level = this.pikmin.level();
            net.minecraft.core.BlockPos here = this.pikmin.blockPosition();
            java.util.List<net.minecraft.core.BlockPos> spots = new java.util.ArrayList<>();
            for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(
                    here.offset(-SHELTER_RANGE, -SHELTER_HEIGHT, -SHELTER_RANGE), here.offset(SHELTER_RANGE, SHELTER_HEIGHT, SHELTER_RANGE))) {
                if (base.isInside(p.getX() + 0.5D, p.getY(), p.getZ() + 0.5D, 0.0D) && !level.canSeeSky(p.above())
                        && standable(level, p)) {
                    spots.add(p.immutable());
                }
            }
            if (spots.isEmpty()) {
                return false;
            }
            spots.sort(java.util.Comparator.comparingDouble(p -> p.distSqr(here)));
            net.minecraft.core.BlockPos pick = spots.get(this.pikmin.getRandom().nextInt(Math.min(12, spots.size())));
            this.spot = Vec3.atBottomCenterOf(pick);
            this.sit = !(this.pikmin instanceof WingPikminEntity) && this.pikmin.getRandom().nextFloat() < SHELTER_SIT_RATIO;
            this.activity = Activity.SHELTER;
            this.duration = SHELTER_TICKS;
            return true;
        }

        // 昼寝: その場で横になる(ゴリラ寝はユーザーの指定でなくした)
        private boolean startNap() {
            this.activity = Activity.NAP;
            this.duration = NAP_TICKS_MIN + this.pikmin.getRandom().nextInt(NAP_TICKS_ADD);
            this.pikmin.getNavigation().stop();
            return true;
        }

        // ---- 続ける ----

        @Override
        public boolean canContinueToUse() {
            if (this.activity == null || !isIdleResident(this.pikmin) || this.ticks >= this.duration) {
                return false;
            }
            if (this.activity != Activity.STROLL && isRestTime(this.pikmin.level())) {
                return false;
            }
            // 雨宿り中は、雨がやんだらおしまい。ほかの遊びは、雨に当たっていたらやめて雨宿りへ
            if (this.activity == Activity.SHELTER) {
                return this.pikmin.level().isRaining() && this.pikmin.getChaser() == null
                        && !(this.sit && this.arrived && this.pikmin.getRelaxPose() == PikminEntity.RELAX_NONE);
            }
            if (this.pikmin.level().isRaining() && this.isExposed() && this.activity != Activity.STROLL
                    && this.pikmin.level().getGameTime() >= this.shelterRetryAt) {
                return false;
            }
            switch (this.activity) {
                case STROLL -> {
                    return !this.pikmin.getNavigation().isDone();
                }
                case CHASE -> {
                    return this.partner != null && this.partner.isAlive() && isIdleResident(this.partner);
                }
                case CHASED -> {
                    return this.pikmin.getChaser() != null;
                }
                case FLOWER, FIRE -> {
                    // 追いかけっこに誘われた・座っていて攻撃された(姿勢が消えた)らやめる
                    return this.pikmin.getChaser() == null
                            && !(this.sit && this.arrived && this.pikmin.getRelaxPose() == PikminEntity.RELAX_NONE);
                }
                case NEAR_OWNER -> {
                    HomeBase.Base b = baseOf(this.pikmin);
                    return b != null && this.nearOwner != null && this.ownerForNear(b) == this.nearOwner && this.pikmin.getChaser() == null;
                }
                case NEAR_FRIEND, TALK -> {
                    return this.partner != null && this.partner.isAlive() && this.pikmin.getChaser() == null
                            && this.partner.distanceToSqr(this.pikmin) < FRIEND_RANGE * FRIEND_RANGE * 2.0D;
                }
                case DANCE -> {
                    return this.pikmin.getChaser() == null;
                }
                case NAP, SUNBATHE -> {
                    // 攻撃されて起きた(姿勢が消えた)らやめる
                    return !this.arrived || this.pikmin.getRelaxPose() != PikminEntity.RELAX_NONE;
                }
                default -> {
                    // 追いかけっこに誘われたら、そちらを優先
                    return this.pikmin.getChaser() == null;
                }
            }
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            this.ticks++;
            switch (this.activity) {
                case CHASE -> this.tickChase();
                case CHASED -> this.tickChased();
                case FLOWER -> this.tickFlower();
                case SUNBATHE -> this.tickSunbathe();
                case WATER -> this.tickWater();
                case FIRE -> this.tickFire();
                case FLY -> this.tickFly();
                case SHELTER -> this.tickShelter();
                case NAP -> this.tickNap();
                case NEAR_OWNER -> this.tickNearOwner();
                case NEAR_FRIEND, TALK -> this.tickFriend();
                case DANCE -> this.tickDance();
                default -> {
                }
            }
        }

        private void tickChase() {
            PikminEntity p = this.partner;
            if (p == null) {
                return;
            }
            this.pikmin.getLookControl().setLookAt(p, 30.0F, 30.0F);
            if (this.ticks < HEAD_START_TICKS) {
                this.pikmin.getNavigation().stop();   // 相手が逃げるのを、少し待つ
                return;
            }
            if (this.ticks >= NO_CATCH_TICKS && this.pikmin.distanceToSqr(p) <= CATCH_DISTANCE * CATCH_DISTANCE) {
                // つかまえた: 2匹ともぴょんとはねて、おしまい
                hop(this.pikmin);
                hop(p);
                p.setChasedBy(-1, 0L);
                this.ticks = this.duration;
                return;
            }
            if (--this.repath <= 0) {
                this.repath = 10;
                moveInsideBase(this.pikmin, p, CHASE_SPEED * this.speedMult());
            }
        }

        private void tickChased() {
            PikminEntity chaser = this.pikmin.getChaser();
            if (chaser == null) {
                return;
            }
            if (--this.repath <= 0 || this.pikmin.getNavigation().isDone()) {
                this.repath = 15;
                Vec3 away = net.minecraft.world.entity.ai.util.LandRandomPos.getPosAway(this.pikmin, 8, 4, chaser.position());
                if (away != null) {
                    moveInsideBase(this.pikmin, away.x, away.y, away.z, FLEE_SPEED);
                }
            }
        }

        private static void hop(PikminEntity p) {
            if (p.onGround()) {
                p.setDeltaMovement(p.getDeltaMovement().x, TAG_HOP, p.getDeltaMovement().z);
                p.hasImpulse = true;
            }
        }

        // 場所へ歩く。着いたら true(REACH_GIVE_UP たったら、その場でよい)
        private boolean walkTo(Vec3 to) {
            if (this.arrived) {
                return true;
            }
            if (this.pikmin.position().distanceToSqr(to.x, this.pikmin.getY(), to.z) <= ARRIVE * ARRIVE || this.ticks > REACH_GIVE_UP) {
                this.arrived = true;
                this.pikmin.getNavigation().stop();
                this.ticks = 0;   // ここから、くつろぐ時間を数える
                return true;
            }
            if (--this.repath <= 0 || this.pikmin.getNavigation().isDone()) {
                this.repath = 20;
                moveInsideBase(this.pikmin, to.x, to.y, to.z, STROLL_SPEED * this.speedMult());
            }
            return false;
        }

        private void tickNearOwner() {
            net.minecraft.world.entity.player.Player owner = this.nearOwner;
            if (owner == null) {
                return;
            }
            this.pikmin.getLookControl().setLookAt(owner, 30.0F, 30.0F);
            double a = this.pikmin.getId() * 2.39996D;
            double x = owner.getX() + Math.cos(a) * NEAR_OWNER_RADIUS;
            double z = owner.getZ() + Math.sin(a) * NEAR_OWNER_RADIUS;
            if (this.pikmin.distanceToSqr(x, this.pikmin.getY(), z) > 1.2D * 1.2D) {
                if (--this.repath <= 0 || this.pikmin.getNavigation().isDone()) {
                    this.repath = 15;
                    moveInsideBase(this.pikmin, x, owner.getY(), z, STROLL_SPEED * 1.2D * this.speedMult());
                }
                return;
            }
            this.pikmin.getNavigation().stop();
            // そばにいられてうれしい: ときどきはねる
            if (this.pikmin.getRandom().nextInt(70) == 0) {
                hop(this.pikmin);
            }
        }

        private void tickFriend() {
            PikminEntity p = this.partner;
            if (p == null) {
                return;
            }
            this.pikmin.getLookControl().setLookAt(p, 30.0F, 30.0F);
            double stop = this.activity == Activity.TALK ? TALK_DISTANCE : 2.5D;
            if (this.pikmin.distanceToSqr(p) > stop * stop) {
                if (--this.repath <= 0 || this.pikmin.getNavigation().isDone()) {
                    this.repath = 15;
                    moveInsideBase(this.pikmin, p, STROLL_SPEED * this.speedMult());
                }
                return;
            }
            this.pikmin.getNavigation().stop();
            if (this.activity == Activity.TALK) {
                // おしゃべり: 相手もこちらを向く。ときどき、どちらかがはねる
                p.getLookControl().setLookAt(this.pikmin, 30.0F, 30.0F);
                if (this.pikmin.getRandom().nextInt(40) == 0) {
                    hop(this.pikmin.getRandom().nextBoolean() ? this.pikmin : p);
                }
            }
        }

        private void tickDance() {
            this.pikmin.setRelaxPose(PikminEntity.RELAX_PARTY);
            float yaw = this.pikmin.getYRot() + DANCE_TURN_DEGREES;
            this.pikmin.setYRot(yaw);
            this.pikmin.yBodyRot = yaw;
            this.pikmin.yHeadRot = yaw;
            if (this.ticks % 14 == 0) {
                hop(this.pikmin);
            }
            if (this.ticks % 20 == 0 && this.pikmin.level() instanceof ServerLevel level) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.NOTE,
                        this.pikmin.getX(), this.pikmin.getY() + this.pikmin.getBbHeight() + 0.4D, this.pikmin.getZ(),
                        0, this.pikmin.getRandom().nextInt(25) / 24.0D, 0.0D, 0.0D, 1.0D);
            }
        }

        private void tickFlower() {
            net.minecraft.core.BlockPos f = this.flower;
            if (f == null) {
                return;
            }
            if (!this.walkTo(Vec3.atBottomCenterOf(f))) {
                return;
            }
            this.pikmin.getLookControl().setLookAt(f.getX() + 0.5D, f.getY() + 0.3D, f.getZ() + 0.5D);
            if (this.sit) {
                sitIfGrounded(this.pikmin);   // 座って、じっと見る
                return;
            }
            // ときどき、うれしそうに小さくはねる
            if (this.pikmin.getRandom().nextInt(80) == 0) {
                hop(this.pikmin);
            }
        }

        // 座る(地面に着いているときだけ。宙にいたら、着くまで待つ。ユーザーの指定: 焚き火のそばで宙に浮いて座る子がいた)
        private static void sitIfGrounded(PikminEntity p) {
            p.setRelaxPose(p.onGround() && !p.isInWater() ? PikminEntity.RELAX_SIT : PikminEntity.RELAX_NONE);
        }

        private void tickWater() {
            if (this.spot == null || this.lookAt == null || !this.walkTo(this.spot)) {
                return;
            }
            this.pikmin.getLookControl().setLookAt(this.lookAt.x, this.lookAt.y, this.lookAt.z);
            if (this.pikmin.getRandom().nextInt(SPLASH_CHANCE) == 0
                    && this.pikmin.level() instanceof ServerLevel level) {
                // 水をぱしゃぱしゃ: 水しぶきと音、うれしくてはねる
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                        this.lookAt.x, this.lookAt.y + 0.2D, this.lookAt.z, 12, 0.3D, 0.1D, 0.3D, 0.1D);
                level.playSound(null, this.lookAt.x, this.lookAt.y, this.lookAt.z,
                        net.minecraft.sounds.SoundEvents.GENERIC_SPLASH, net.minecraft.sounds.SoundSource.NEUTRAL, 0.3F, 1.4F);
                hop(this.pikmin);
            }
        }

        private void tickFire() {
            if (this.spot == null || this.lookAt == null || !this.walkTo(this.spot)) {
                return;
            }
            this.pikmin.getLookControl().setLookAt(this.lookAt.x, this.lookAt.y, this.lookAt.z);
            if (this.sit) {
                sitIfGrounded(this.pikmin);   // 座って、あたたまる
            }
        }

        private void tickFly() {
            Vec3 c = this.lookAt;
            if (c == null) {
                return;
            }
            double a = Math.PI * 2.0D * this.flyIndex / FLY_POINTS;
            double x = c.x + Math.cos(a) * FLY_RADIUS;
            double z = c.z + Math.sin(a) * FLY_RADIUS;
            double ground = this.pikmin.level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
            double y = ground + this.flyHeight;
            if (this.pikmin.position().distanceToSqr(x, y, z) < 1.5D * 1.5D) {
                this.flyIndex = (this.flyIndex + 1) % FLY_POINTS;   // 次の点へ(くるくる回る)
                this.repath = 0;
                return;
            }
            if (--this.repath <= 0 || this.pikmin.getNavigation().isDone()) {
                this.repath = 20;
                if (!moveInsideBase(this.pikmin, x, y, z, FLY_SPEED)) {
                    this.flyIndex = (this.flyIndex + 1) % FLY_POINTS;   // 行けない点はとばす
                }
            }
        }

        private void tickShelter() {
            if (this.spot == null || !this.walkTo(this.spot)) {
                return;
            }
            if (this.sit) {
                sitIfGrounded(this.pikmin);   // 屋根の下で座って、雨がやむのを待つ
            }
        }

        private void tickSunbathe() {
            if (this.spot == null || !this.walkTo(this.spot)) {
                return;
            }
            this.pikmin.setRelaxPose(PikminEntity.RELAX_SUNBATHE);
        }

        private void tickNap() {
            this.arrived = true;
            this.pikmin.setRelaxPose(PikminEntity.RELAX_NAP);
        }

        @Override
        public void stop() {
            this.pikmin.setRelaxPose(PikminEntity.RELAX_NONE);
            this.pikmin.getNavigation().stop();
            if (this.activity == Activity.CHASE && this.partner != null) {
                this.partner.setChasedBy(-1, 0L);
            }
            this.activity = null;
            this.partner = null;
        }
    }

    // ぴょんとはねる(地面にいるとき)
    static void joyHop(PikminEntity p) {
        if (p.onGround()) {
            p.setDeltaMovement(p.getDeltaMovement().x, 0.4D, p.getDeltaMovement().z);
            p.hasImpulse = true;
        }
    }

    // ---- ふれあい(ユーザーの指定): 住人が持ち主に手を振る・はねて喜ぶ・集まる ----
    // ・持ち主が近くに来たら(遠く → 近く)、気づいた子が持ち主のほうを向いて手を振る。一部ははねる(同じ子は GREET_COOLDOWN はくり返さない)
    // ・持ち主がしゃがむと、まわりの子みんなが手を振る
    // ・持ち主がログインした・拠点に帰ってきた(HomeLog): 走ってきて、手を振って、はねて喜ぶ
    public static class GreetGoal extends Goal {
        // ★気づく距離・しゃがんだのに気づく距離(ブロック)・調べる間かく(tick、奇数)・気づく確率
        private static final double GREET_RANGE = 8.0D;
        private static final double CROUCH_RANGE = 10.0D;
        private static final int CHECK_INTERVAL = 7;
        private static final float NOTICE_CHANCE = 0.7F;
        // ★なつき度1段階ごとに、気づく確率・はねる割合が増える量。甘えんぼうの気づく確率の増え方
        private static final float AFFECTION_NOTICE_BONUS = 0.1F;
        private static final float AFFECTION_HOP_BONUS = 0.15F;
        private static final float CLINGY_NOTICE_BONUS = 0.3F;
        // ★マイペース: 気づく確率の倍率・集まりに来ない確率
        private static final float MYPACE_NOTICE_MULT = 0.3F;
        private static final float MYPACE_SKIP_GATHER = 0.5F;
        // ★同じ子が、近づいたのでまた手を振るまで(tick)・しゃがんだのでまた手を振るまで(tick)
        private static final int GREET_COOLDOWN = 1200;
        private static final int CROUCH_COOLDOWN = 40;
        // ★手を振る時間(tick)・はねる子の割合・はねる間かく(tick)
        private static final int WAVE_TICKS = 50;
        private static final float HOP_RATIO = 0.4F;
        private static final int HOP_INTERVAL = 18;
        // ★集まる: 走る速さ・あきらめるまで(tick)・持ち主のまわりの距離
        private static final double GATHER_SPEED = 1.35D;
        private static final int GATHER_GIVE_UP = 200;
        private static final double GATHER_RADIUS = 1.8D;
        private static final double GATHER_RADIUS_ADD = 0.5D;

        private final PikminEntity pikmin;
        @Nullable
        private net.minecraft.world.entity.player.Player player;
        private boolean gather;
        private boolean arrived;
        private boolean hopper;
        private int ticks;
        private int repath;
        private boolean ownerWasNear;
        private boolean ownerWasCrouching;
        private long nextGreetTime;
        private long nextCrouchTime;

        public GreetGoal(PikminEntity pikmin) {
            this.pikmin = pikmin;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (!isIdleResident(this.pikmin) || isRestTime(this.pikmin.level())) {
                this.pikmin.clearGreetRequest();
                return false;
            }
            // 集まる(HomeLog から)
            if (this.pikmin.getGreetRequest() == PikminEntity.GREET_GATHER) {
                java.util.UUID id = this.pikmin.getGreetPlayer();
                this.pikmin.clearGreetRequest();
                if (this.pikmin.hasPersonality(PikminEntity.PERSONALITY_MYPACE) && this.pikmin.getRandom().nextFloat() < MYPACE_SKIP_GATHER) {
                    return false;   // マイペース: 集まりに来ないことがある
                }
                net.minecraft.world.entity.player.Player p = id == null ? null : this.pikmin.level().getPlayerByUUID(id);
                if (p != null && p.isAlive()) {
                    this.player = p;
                    this.gather = true;
                    return true;
                }
            }
            if (this.pikmin.tickCount % CHECK_INTERVAL != 0) {
                return false;
            }
            net.minecraft.world.entity.player.Player owner = this.pikmin.getOwner();
            if (owner == null || owner.level() != this.pikmin.level() || owner.isSpectator() || !owner.isAlive()) {
                this.ownerWasNear = false;
                this.ownerWasCrouching = false;
                return false;
            }
            double d2 = owner.distanceToSqr(this.pikmin);
            boolean near = d2 <= GREET_RANGE * GREET_RANGE;
            boolean crouching = owner.isShiftKeyDown() && d2 <= CROUCH_RANGE * CROUCH_RANGE;
            long now = this.pikmin.level().getGameTime();
            boolean trigger = false;
            boolean napping = this.pikmin.getRelaxPose() == PikminEntity.RELAX_NAP;
            if (!napping && this.pikmin.hasLineOfSight(owner)) {
                if (crouching && !this.ownerWasCrouching && now >= this.nextCrouchTime) {
                    trigger = true;   // しゃがんで合図: みんな手を振る
                    this.nextCrouchTime = now + CROUCH_COOLDOWN;
                } else if (near && !this.ownerWasNear && now >= this.nextGreetTime
                        && this.pikmin.getRandom().nextFloat() < this.noticeChance()) {
                    trigger = true;   // 近くに来たのに気づいた
                    this.nextGreetTime = now + GREET_COOLDOWN;
                }
            }
            this.ownerWasNear = near;
            this.ownerWasCrouching = crouching;
            if (trigger) {
                this.player = owner;
                this.gather = false;
            }
            return trigger;
        }

        // 気づく確率: なつき度が高いほど・甘えんぼうは、よく気づく
        private float noticeChance() {
            float c = NOTICE_CHANCE + AFFECTION_NOTICE_BONUS * this.pikmin.getAffectionLevel();
            if (this.pikmin.hasPersonality(PikminEntity.PERSONALITY_CLINGY)) {
                c += CLINGY_NOTICE_BONUS;
            }
            if (this.pikmin.hasPersonality(PikminEntity.PERSONALITY_MYPACE)) {
                c *= MYPACE_NOTICE_MULT;
            }
            return Math.min(1.0F, c);
        }

        @Override
        public void start() {
            this.ticks = 0;
            this.repath = 0;
            this.arrived = !this.gather;
            // はねる子: なつき度が高いほど多い。元気な子はいつもはねる
            this.hopper = this.gather || this.pikmin.hasPersonality(PikminEntity.PERSONALITY_LIVELY)
                    || this.pikmin.getRandom().nextFloat() < HOP_RATIO + AFFECTION_HOP_BONUS * this.pikmin.getAffectionLevel();
            if (this.arrived) {
                this.pikmin.getNavigation().stop();
            }
        }

        @Override
        public boolean canContinueToUse() {
            net.minecraft.world.entity.player.Player p = this.player;
            if (p == null || !p.isAlive() || p.level() != this.pikmin.level() || !isIdleResident(this.pikmin)
                    || isRestTime(this.pikmin.level())) {
                return false;
            }
            return this.ticks < (this.arrived ? WAVE_TICKS : GATHER_GIVE_UP);
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            net.minecraft.world.entity.player.Player p = this.player;
            if (p == null) {
                return;
            }
            this.ticks++;
            this.pikmin.getLookControl().setLookAt(p, 30.0F, 30.0F);
            if (!this.arrived) {
                // 持ち主のまわりの、自分の場所へ走る(ピクミンごとに向き・距離をずらす)
                double a = this.pikmin.getId() * 2.39996D;
                double r = GATHER_RADIUS + (this.pikmin.getId() % 4) * GATHER_RADIUS_ADD;
                double x = p.getX() + Math.cos(a) * r;
                double z = p.getZ() + Math.sin(a) * r;
                if (this.pikmin.distanceToSqr(x, this.pikmin.getY(), z) < 1.2D * 1.2D || this.ticks >= GATHER_GIVE_UP - 1) {
                    this.arrived = true;
                    this.ticks = 0;
                    this.pikmin.getNavigation().stop();
                    return;
                }
                if (--this.repath <= 0) {
                    this.repath = 10;
                    moveInsideBase(this.pikmin, x, p.getY(), z, GATHER_SPEED);
                }
                return;
            }
            if (this.pikmin.hasPersonality(PikminEntity.PERSONALITY_SHY)) {
                // はずかしがり: 手を振らずに、目をそらす
                Vec3 away = this.pikmin.position().subtract(p.position()).normalize();
                this.pikmin.getLookControl().setLookAt(this.pikmin.getX() + away.x * 3.0D, this.pikmin.getEyeY() - 0.3D,
                        this.pikmin.getZ() + away.z * 3.0D, 30.0F, 30.0F);
                return;
            }
            this.pikmin.setRelaxPose(PikminEntity.RELAX_WAVE);
            if (this.hopper && this.ticks % HOP_INTERVAL == 1) {
                joyHop(this.pikmin);
            }
        }

        @Override
        public void stop() {
            if (this.pikmin.getRelaxPose() == PikminEntity.RELAX_WAVE) {
                this.pikmin.setRelaxPose(PikminEntity.RELAX_NONE);
            }
            this.pikmin.getNavigation().stop();
            this.player = null;
        }
    }

    // ---- おみやげ(ユーザーの指定): 住人がときどき、拠点の中で見つけた小さなものを持ち主へ持ってくる ----
    // 拠点の中のどこかへ行って、地面を見つめて(探して)、はねて見つけたら、両手で持って持ち主へ(ItemCarrier.carryHarvest、届け先は持ち主)。
    // 持ち主が拠点の中にいる昼だけ。1日に HomeLog.GIFTS_PER_DAY 個まで(持ち主ごと)
    public static class GiftGoal extends Goal {
        // ★調べる間かく(tick、奇数)・1回の調べで始める確率(1/これ)・探しに行く広さ・探す時間・あきらめるまで(tick)
        private static final int CHECK_INTERVAL = 101;
        private static final int GIFT_CHANCE = 300;
        private static final int SEARCH_RANGE = 8;
        private static final int LOOK_TICKS = 40;
        private static final int GIVE_UP = 200;
        private static final double WALK_SPEED = 0.9D;

        private final PikminEntity pikmin;
        @Nullable
        private Vec3 spot;
        private boolean arrived;
        private boolean done;
        private int ticks;
        private int repath;

        // おみやげを始める確率(1/これ): なつき度が高いほど・好奇心旺盛は多い
        private int giftChance() {
            int c = GIFT_CHANCE * 2 / (2 + this.pikmin.getAffectionLevel());
            if (this.pikmin.hasPersonality(PikminEntity.PERSONALITY_CURIOUS)) {
                c = c * 2 / 3;
            }
            return Math.max(1, c);
        }

        public GiftGoal(PikminEntity pikmin) {
            this.pikmin = pikmin;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (this.pikmin.tickCount % CHECK_INTERVAL != 0 || !isIdleResident(this.pikmin)
                    || this.pikmin.getRelaxPose() != PikminEntity.RELAX_NONE
                    || !(this.pikmin.level() instanceof ServerLevel level) || isRestTime(level) || !level.isDay()
                    || this.pikmin.getRandom().nextInt(this.giftChance()) != 0) {   // なつき度が高いほど多い
                return false;
            }
            net.minecraft.world.entity.player.Player owner = this.pikmin.getOwner();
            HomeBase.Base base = baseOf(this.pikmin);
            if (owner == null || owner.level() != level || base == null || this.pikmin.getOwnerUUID() == null
                    || !base.isInside(owner.getX(), owner.getY(), owner.getZ(), 0.0D)
                    || !HomeLog.get(level).canGift(level, this.pikmin.getOwnerUUID())) {
                return false;
            }
            int x = Mth.clamp(Mth.floor(this.pikmin.getX()) + this.pikmin.getRandom().nextInt(SEARCH_RANGE * 2 + 1) - SEARCH_RANGE, base.minX(), base.maxX());
            int z = Mth.clamp(Mth.floor(this.pikmin.getZ()) + this.pikmin.getRandom().nextInt(SEARCH_RANGE * 2 + 1) - SEARCH_RANGE, base.minZ(), base.maxZ());
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (!level.getFluidState(new net.minecraft.core.BlockPos(x, y - 1, z)).isEmpty()) {
                return false;
            }
            this.spot = new Vec3(x + 0.5D, y, z + 0.5D);
            return true;
        }

        @Override
        public void start() {
            this.arrived = false;
            this.done = false;
            this.ticks = 0;
            this.repath = 0;
        }

        @Override
        public boolean canContinueToUse() {
            return !this.done && this.spot != null && isIdleResident(this.pikmin) && !isRestTime(this.pikmin.level())
                    && this.ticks < GIVE_UP + LOOK_TICKS;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            Vec3 s = this.spot;
            if (s == null) {
                return;
            }
            this.ticks++;
            if (!this.arrived) {
                if (this.pikmin.distanceToSqr(s.x, this.pikmin.getY(), s.z) < 1.4D * 1.4D || this.ticks > GIVE_UP) {
                    this.arrived = true;
                    this.ticks = 0;
                    this.pikmin.getNavigation().stop();
                } else if (--this.repath <= 0 || this.pikmin.getNavigation().isDone()) {
                    this.repath = 20;
                    moveInsideBase(this.pikmin, s.x, s.y, s.z, WALK_SPEED);
                }
                return;
            }
            // 地面を見つめて探す → 見つけた!
            this.pikmin.getLookControl().setLookAt(this.pikmin.getX() + this.pikmin.getLookAngle().x, this.pikmin.getY() - 1.0D,
                    this.pikmin.getZ() + this.pikmin.getLookAngle().z);
            if (this.ticks < LOOK_TICKS || !(this.pikmin.level() instanceof ServerLevel level) || this.pikmin.getOwnerUUID() == null) {
                return;
            }
            joyHop(this.pikmin);
            // ♥3 の子は、ときどき めずらしいおみやげ(ユーザーの指定)
            boolean rare = this.pikmin.getAffectionLevel() >= 3 && this.pikmin.getRandom().nextFloat() < RARE_GIFT_CHANCE;
            ItemStack gift = rare ? pickRareGift(this.pikmin.getRandom())
                    : this.pikmin.hasPersonality(PikminEntity.PERSONALITY_FLOWER)
                    ? pickFlower(this.pikmin.getRandom()) : pickGift(this.pikmin.getRandom());
            HomeLog log = HomeLog.get(level);
            log.countGift(level, this.pikmin.getOwnerUUID());
            log.record(level, this.pikmin.getOwnerUUID(), HomeLog.CAT_GIFT, gift);
            this.pikmin.setGiftPending(true);
            this.pikmin.getItemCarrier().carryHarvest(java.util.List.of(gift), null);   // 届け先なし = 持ち主へ
            this.done = true;
        }

        @Override
        public void stop() {
            this.spot = null;
            if (!this.done) {
                this.pikmin.getNavigation().stop();
            }
        }

        // ★花好きのおみやげ(花)
        private static ItemStack pickFlower(net.minecraft.util.RandomSource random) {
            net.minecraft.world.item.Item[] flowers = {
                    net.minecraft.world.item.Items.POPPY, net.minecraft.world.item.Items.DANDELION,
                    net.minecraft.world.item.Items.OXEYE_DAISY, net.minecraft.world.item.Items.CORNFLOWER,
                    net.minecraft.world.item.Items.AZURE_BLUET, net.minecraft.world.item.Items.ALLIUM,
                    net.minecraft.world.item.Items.BLUE_ORCHID, net.minecraft.world.item.Items.LILY_OF_THE_VALLEY,
                    net.minecraft.world.item.Items.PINK_TULIP, net.minecraft.world.item.Items.ORANGE_TULIP,
            };
            return new ItemStack(flowers[random.nextInt(flowers.length)]);
        }

        // ★♥3 の子のおみやげが、めずらしいものになる確率
        private static final float RARE_GIFT_CHANCE = 0.25F;

        // ★めずらしいおみやげの中身・数・重み(♥3 の子だけ)
        private static ItemStack pickRareGift(net.minecraft.util.RandomSource random) {
            Object[][] table = {
                    {Beagles.RAW_MATERIAL.get(), 3, 8}, {net.minecraft.world.item.Items.GOLD_INGOT, 1, 4},
                    {net.minecraft.world.item.Items.EMERALD, 1, 4}, {net.minecraft.world.item.Items.LAPIS_LAZULI, 4, 3},
                    {net.minecraft.world.item.Items.GLOW_BERRIES, 3, 3}, {net.minecraft.world.item.Items.HONEYCOMB, 2, 2},
                    {net.minecraft.world.item.Items.NAME_TAG, 1, 1}, {net.minecraft.world.item.Items.DIAMOND, 1, 1},
            };
            int total = 0;
            for (Object[] row : table) {
                total += (Integer) row[2];
            }
            int roll = random.nextInt(total);
            for (Object[] row : table) {
                roll -= (Integer) row[2];
                if (roll < 0) {
                    return new ItemStack((net.minecraft.world.item.Item) row[0], (Integer) row[1]);
                }
            }
            return new ItemStack(Beagles.RAW_MATERIAL.get(), 3);
        }

        // ★おみやげの中身と重み(花・いろいろな種・きれいな石など。ときどきシザイ1個)
        private static ItemStack pickGift(net.minecraft.util.RandomSource random) {
            Object[][] table = {
                    {net.minecraft.world.item.Items.POPPY, 6}, {net.minecraft.world.item.Items.DANDELION, 6},
                    {net.minecraft.world.item.Items.OXEYE_DAISY, 4}, {net.minecraft.world.item.Items.CORNFLOWER, 4},
                    {net.minecraft.world.item.Items.AZURE_BLUET, 4}, {net.minecraft.world.item.Items.ALLIUM, 3},
                    {net.minecraft.world.item.Items.WHEAT_SEEDS, 5}, {net.minecraft.world.item.Items.BEETROOT_SEEDS, 3},
                    {net.minecraft.world.item.Items.PUMPKIN_SEEDS, 3}, {net.minecraft.world.item.Items.MELON_SEEDS, 3},
                    // いろいろな種(ユーザーの指定)
                    {net.minecraft.world.item.Items.CARROT, 3}, {net.minecraft.world.item.Items.POTATO, 3},
                    {net.minecraft.world.item.Items.COCOA_BEANS, 2}, {net.minecraft.world.item.Items.NETHER_WART, 1},
                    {net.minecraft.world.item.Items.TORCHFLOWER_SEEDS, 1}, {net.minecraft.world.item.Items.PITCHER_POD, 1},
                    {net.minecraft.world.item.Items.FLINT, 4}, {net.minecraft.world.item.Items.AMETHYST_SHARD, 3},
                    {net.minecraft.world.item.Items.APPLE, 3}, {net.minecraft.world.item.Items.SWEET_BERRIES, 3},
                    {net.minecraft.world.item.Items.FEATHER, 3}, {Beagles.RAW_MATERIAL.get(), 4},
            };
            int total = 0;
            for (Object[] row : table) {
                total += (Integer) row[1];
            }
            int roll = random.nextInt(total);
            for (Object[] row : table) {
                roll -= (Integer) row[1];
                if (roll < 0) {
                    return new ItemStack((net.minecraft.world.item.Item) row[0]);
                }
            }
            return new ItemStack(net.minecraft.world.item.Items.POPPY);
        }
    }

    // ---- 拠点のピクミン(住人・係)が水に落ちたら、いちばん近い陸へ上がる(ユーザーの指定: 水に落ちて死ぬ子が多かった) ----
    // 青も、夕方・夜は水から上がる(寝る場所へ行けるように。ずっと泳いでいた)
    public static class WaterEscapeGoal extends Goal {
        // ★陸を探す広さ(横・上下)・上がる速さ・陸を探し直す間かく(tick)
        private static final int LAND_RANGE = 8;
        private static final int LAND_HEIGHT = 3;
        private static final double ESCAPE_SPEED = 1.3D;
        private static final int RESEARCH_TICKS = 20;

        private final PikminEntity pikmin;
        @Nullable
        private Vec3 land;
        private int research;

        public WaterEscapeGoal(PikminEntity pikmin) {
            this.pikmin = pikmin;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.JUMP));
        }

        private boolean wantsOut() {
            PikminEntity p = this.pikmin;
            if (!p.isHomeBound() || !p.isInWater() || p.isThrown() || p.isLatched() || p.isPassenger()
                    || p.isDowned() || p.noPhysics || p.isPanicking()) {
                return false;
            }
            return p.isHurtByWaterPublic() || isRestTime(p.level());
        }

        @Override
        public boolean canUse() {
            if (!this.wantsOut()) {
                return false;
            }
            this.land = this.findLand();
            return this.land != null;
        }

        @Override
        public boolean canContinueToUse() {
            return this.land != null && this.wantsOut();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            this.research = RESEARCH_TICKS;
            this.pikmin.getNavigation().stop();
        }

        @Override
        public void tick() {
            if (--this.research <= 0) {
                this.research = RESEARCH_TICKS;
                Vec3 again = this.findLand();
                if (again != null) {
                    this.land = again;
                }
            }
            Vec3 l = this.land;
            if (l == null) {
                return;
            }
            // 道探しは水を通れないので、陸へまっすぐ泳いで、岸にぶつかったら跳ねて上がる
            this.pikmin.getMoveControl().setWantedPosition(l.x, l.y, l.z, ESCAPE_SPEED);
            this.pikmin.getLookControl().setLookAt(l.x, l.y + 0.5D, l.z);
            if (this.pikmin.horizontalCollision || this.pikmin.getY() < l.y - 0.2D) {
                this.pikmin.getJumpControl().jump();
            }
        }

        @Override
        public void stop() {
            this.land = null;
            this.pikmin.getNavigation().stop();
        }

        // いちばん近い、水でない立てる所
        @Nullable
        private Vec3 findLand() {
            net.minecraft.world.level.Level level = this.pikmin.level();
            net.minecraft.core.BlockPos here = this.pikmin.blockPosition();
            net.minecraft.core.BlockPos best = null;
            double bestDist = Double.MAX_VALUE;
            for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(
                    here.offset(-LAND_RANGE, -LAND_HEIGHT, -LAND_RANGE), here.offset(LAND_RANGE, LAND_HEIGHT, LAND_RANGE))) {
                if (ResidentStrollGoal.standable(level, p)) {
                    double d = p.distSqr(here);
                    if (d < bestDist) {
                        bestDist = d;
                        best = p.immutable();
                    }
                }
            }
            return best == null ? null : Vec3.atBottomCenterOf(best);
        }
    }

    // ---- 雷でびっくり(ユーザーの指定。拠点の住人・係): 近くに雷が落ちると、はねて、雷から逃げまどう ----
    public static class StartleGoal extends Goal {
        // ★逃げる速さ・逃げる先を決め直す間かく(tick)
        private static final double STARTLE_SPEED = 1.5D;
        private static final int REPATH_TICKS = 15;

        private final PikminEntity pikmin;
        private int repath;

        public StartleGoal(PikminEntity pikmin) {
            this.pikmin = pikmin;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        private boolean canRun() {
            // 木に登っている・投げられている・くっついている・乗っている・倒れている間は逃げない
            return this.pikmin.isStartled() && this.pikmin.getStartleFrom() != null && !this.pikmin.noPhysics
                    && !this.pikmin.isThrown() && !this.pikmin.isLatched() && !this.pikmin.isPassenger() && !this.pikmin.isDowned();
        }

        @Override
        public boolean canUse() {
            return this.canRun();
        }

        @Override
        public boolean canContinueToUse() {
            return this.canRun();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            this.repath = 0;
        }

        @Override
        public void tick() {
            Vec3 from = this.pikmin.getStartleFrom();
            if (from == null) {
                return;
            }
            if (--this.repath <= 0 || this.pikmin.getNavigation().isDone()) {
                this.repath = REPATH_TICKS;
                Vec3 away = net.minecraft.world.entity.ai.util.LandRandomPos.getPosAway(this.pikmin, 6, 3, from);
                if (away != null) {
                    moveInsideBase(this.pikmin, away.x, away.y, away.z, STARTLE_SPEED);
                }
            }
        }

        @Override
        public void stop() {
            this.pikmin.getNavigation().stop();
        }
    }

    // 雷が落ちたら、まわりの拠点のピクミン(住人・係)がびっくりする
    @net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
    public static final class ThunderEvents {
        // ★びっくりする距離(ブロック)
        private static final double STARTLE_RANGE = 24.0D;

        private ThunderEvents() {
        }

        @net.minecraftforge.eventbus.api.SubscribeEvent
        public static void onJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
            if (event.getLevel().isClientSide() || !(event.getEntity() instanceof net.minecraft.world.entity.LightningBolt bolt)
                    || event.loadedFromDisk()) {
                return;
            }
            Vec3 at = bolt.position();
            for (PikminEntity p : event.getLevel().getEntitiesOfClass(PikminEntity.class,
                    new net.minecraft.world.phys.AABB(at, at).inflate(STARTLE_RANGE),
                    p -> p.isAlive() && p.isHomeBound() && p.distanceToSqr(at) <= STARTLE_RANGE * STARTLE_RANGE)) {
                if (!p.noPhysics && !p.isThrown() && !p.isLatched() && !p.isPassenger() && !p.isDowned()) {
                    p.startle(at);
                }
            }
        }
    }

    // ---- 係は、敵が近づいたら逃げまどう ----
    public static class WorkerFleeGoal extends Goal {
        // ★この距離(ブロック)に敵が来たら逃げる・この距離まで離れたら安心する・逃げる速さ・逃げる先を決め直す間かく(tick)
        private static final double FLEE_RANGE = 7.0D;
        private static final double SAFE_RANGE = 12.0D;
        private static final double FLEE_SPEED = 1.5D;
        private static final int REPATH_TICKS = 20;
        private static final int SEARCH_INTERVAL = 5;

        private final PikminEntity pikmin;
        @Nullable
        private Mob enemy;
        private int repath;

        // 逃げる子: 係と、こわがりの住人
        private static boolean fleer(PikminEntity p) {
            return p.isWorker() || (p.isResident() && p.hasPersonality(PikminEntity.PERSONALITY_TIMID));
        }

        public WorkerFleeGoal(PikminEntity pikmin) {
            this.pikmin = pikmin;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.JUMP));
        }

        @Nullable
        private Mob findEnemy(double range) {
            Mob best = null;
            double bestDist = range * range;
            for (Mob m : this.pikmin.level().getEntitiesOfClass(Mob.class, this.pikmin.getBoundingBox().inflate(range),
                    m -> m instanceof Enemy && m.isAlive() && !(m instanceof PikminObstacle) && !(m instanceof SentryTurretEntity))) {
                double d = m.distanceToSqr(this.pikmin);
                if (d < bestDist && this.pikmin.hasLineOfSight(m)) {
                    best = m;
                    bestDist = d;
                }
            }
            return best;
        }

        @Override
        public boolean canUse() {
            // 木に登っている間は逃げない(木の上は安全。LumberGoal)
            if (!fleer(this.pikmin) || this.pikmin.tickCount % SEARCH_INTERVAL != 0 || this.pikmin.noPhysics
                    || this.pikmin.isPassenger() || this.pikmin.isThrown() || this.pikmin.isDowned() || this.pikmin.isLatched()) {
                return false;
            }
            this.enemy = this.findEnemy(isNight(this.pikmin.level()) ? NIGHT_ENEMY_RANGE : FLEE_RANGE);
            return this.enemy != null && this.flee();
        }

        private boolean flee() {
            Vec3 away = net.minecraft.world.entity.ai.util.LandRandomPos.getPosAway(this.pikmin, 12, 5, this.enemy.position());
            if (away == null) {
                return false;
            }
            this.repath = REPATH_TICKS;
            return moveInsideBase(this.pikmin, away.x, away.y, away.z, FLEE_SPEED);   // 逃げるときも拠点の外へは出ない
        }

        @Override
        public boolean canContinueToUse() {
            return this.enemy != null && this.enemy.isAlive() && fleer(this.pikmin)
                    && this.enemy.distanceToSqr(this.pikmin) < SAFE_RANGE * SAFE_RANGE;
        }

        @Override
        public void tick() {
            if (--this.repath <= 0 || this.pikmin.getNavigation().isDone()) {
                Mob nearer = this.findEnemy(FLEE_RANGE);
                if (nearer != null) {
                    this.enemy = nearer;
                }
                this.flee();
            }
        }

        @Override
        public void stop() {
            this.enemy = null;
            this.pikmin.getNavigation().stop();
        }
    }

    // ---- 生活リズム(ユーザーの指定: 夕方に集まる・夜に寝る・朝に起きる・持ち主といっしょに寝る) ----

    // ★1日の区切り(getDayTime % 24000)。夕方 = 集まる、夜 = 寝る、朝 = 起きる
    public static final int EVENING_START = 11500;
    public static final int NIGHT_START = 13000;
    public static final int MORNING = 23000;
    // ★集まる場所(焚き火・オニヨン・ベッド)を探し直す間かく(tick)
    private static final int SPOT_REFRESH_TICKS = 200;
    private static final java.util.Map<java.util.UUID, Object[]> SPOT_CACHE = new java.util.HashMap<>();

    // 昼と夜がある世界か(どうくつ・ネザーなどは生活リズムなし)
    private static boolean hasDayCycle(net.minecraft.world.level.Level level) {
        return level.dimensionType().hasSkyLight() && !level.dimensionType().hasFixedTime();
    }

    private static long dayTime(net.minecraft.world.level.Level level) {
        return Math.floorMod(level.getDayTime(), 24000L);
    }

    // 夕方・夜(拠点の子は仕事をやめて休む)
    public static boolean isRestTime(net.minecraft.world.level.Level level) {
        long t = dayTime(level);
        return hasDayCycle(level) && t >= EVENING_START && t < MORNING;
    }

    public static boolean isNight(net.minecraft.world.level.Level level) {
        long t = dayTime(level);
        return hasDayCycle(level) && t >= NIGHT_START && t < MORNING;
    }

    // 拠点の中の集まる場所(火のついた焚き火・オニヨン・ベッド)。チャンクのブロックエンティティから探す
    private static java.util.List<net.minecraft.core.BlockPos> gatherSpots(ServerLevel level, java.util.UUID owner, HomeBase.Base base) {
        Object[] cached = SPOT_CACHE.get(owner);
        long now = level.getGameTime();
        if (cached != null && now - (Long) cached[0] < SPOT_REFRESH_TICKS && now >= (Long) cached[0]) {
            @SuppressWarnings("unchecked")
            java.util.List<net.minecraft.core.BlockPos> list = (java.util.List<net.minecraft.core.BlockPos>) cached[1];
            return list;
        }
        java.util.List<net.minecraft.core.BlockPos> found = new java.util.ArrayList<>();
        for (int cx = base.minX() >> 4; cx <= base.maxX() >> 4; cx++) {
            for (int cz = base.minZ() >> 4; cz <= base.maxZ() >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                for (java.util.Map.Entry<net.minecraft.core.BlockPos, net.minecraft.world.level.block.entity.BlockEntity> e
                        : level.getChunk(cx, cz).getBlockEntities().entrySet()) {
                    net.minecraft.core.BlockPos p = e.getKey();
                    if (!base.isInside(p.getX() + 0.5D, p.getY(), p.getZ() + 0.5D, 0.0D)) {
                        continue;
                    }
                    net.minecraft.world.level.block.entity.BlockEntity be = e.getValue();
                    net.minecraft.world.level.block.state.BlockState state = be.getBlockState();
                    boolean campfire = be instanceof net.minecraft.world.level.block.entity.CampfireBlockEntity
                            && state.hasProperty(net.minecraft.world.level.block.CampfireBlock.LIT)
                            && state.getValue(net.minecraft.world.level.block.CampfireBlock.LIT);
                    boolean onion = be.getType() == PikminOnions.ONION_BLOCK_ENTITY.get();
                    boolean bed = be instanceof net.minecraft.world.level.block.entity.BedBlockEntity;
                    if (campfire || onion || bed) {
                        found.add(p.immutable());
                    }
                }
            }
        }
        SPOT_CACHE.put(owner, new Object[]{now, found});
        return found;
    }

    // 寝る場所: いちばん近い集まる場所(なければ拠点の真ん中)のまわり。ピクミンごとに向きと距離をずらす
    private static Vec3 sleepSlot(PikminEntity pikmin, ServerLevel level, HomeBase.Base base) {
        net.minecraft.core.BlockPos center = base.center();
        double best = Double.MAX_VALUE;
        for (net.minecraft.core.BlockPos p : gatherSpots(level, pikmin.getOwnerUUID(), base)) {
            double d = p.distToCenterSqr(pikmin.position());
            if (d < best) {
                best = d;
                center = p;
            }
        }
        double angle = Math.toRadians((pikmin.getId() * 137.508D) % 360.0D);
        double radius = 1.6D + (pikmin.getId() % 5) * 0.6D;
        int x = Mth.floor(center.getX() + 0.5D + Math.cos(angle) * radius);
        int z = Mth.floor(center.getZ() + 0.5D + Math.sin(angle) * radius);
        Vec3 at = standableNear(level, center, x + 0.5D, z + 0.5D);
        return at != null ? at : new Vec3(center.getX() + 0.5D, center.getY(), center.getZ() + 0.5D);
    }

    // 高さ: 集まる場所と同じ高さのあたりで、足もとと頭が空いていて下が固い所(家の中のベッドなどで、屋根の上にならないように)
    @Nullable
    private static Vec3 standableNear(ServerLevel level, net.minecraft.core.BlockPos center, double px, double pz) {
        int x = Mth.floor(px);
        int z = Mth.floor(pz);
        for (int dy : new int[]{0, 1, -1, 2, -2, 3, -3}) {
            net.minecraft.core.BlockPos feet = new net.minecraft.core.BlockPos(x, center.getY() + dy, z);
            if (level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
                    && !level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty()) {
                return new Vec3(px, feet.getY(), pz);
            }
        }
        return null;
    }




    // ---- 夜のうたげ(ユーザーの指定: ときどき、焚き火のまわりで踊る) ----
    // 拠点に火のついた焚き火があって、住人・係が PARTY_MIN_RESIDENTS 匹以上いるとき、PARTY_CHANCE 晩に1回くらい、
    // 夕方の PARTY_START 〜 PARTY_END の間、焚き火のまわりを輪になって回りながら踊る(のんびりな子は座って見ている)。そのあと寝る
    // ★うたげの時間(1日の時刻。夕方になったらすぐ始まる)・何晩に1回か・いる数・焚き火といる数を調べ直す間かく(tick)
    public static final int PARTY_START = EVENING_START;
    public static final int PARTY_END = 14000;
    private static final int PARTY_CHANCE = 5;
    private static final int PARTY_MIN_RESIDENTS = 5;
    private static final int PARTY_RECHECK_TICKS = 100;
    // ★うたげの様子を run/logs/latest.log に書く(確認用。[PikminParty])
    private static final boolean PARTY_DEBUG = false;
    private static final org.slf4j.Logger PARTY_LOG = com.mojang.logging.LogUtils.getLogger();
    // 持ち主ごと: その日のくじ(保存しない)
    private static final java.util.Map<java.util.UUID, PartyState> PARTY = new java.util.HashMap<>();

    private static final class PartyState {
        long day;
        boolean rolled;      // その日のくじに当たった
        boolean announced;   // 始まったことを知らせた
        long nextCheck;      // 次に焚き火・いる数を調べる時刻
        @Nullable
        net.minecraft.core.BlockPos fire;
    }

    // 今夜うたげをしている焚き火(していなければ null)。くじはその日1回。焚き火・いる数は、くじに当たった日だけ、ときどき調べ直す
    // (前は、最初に調べたときに焚き火・いる数が足りないと、その日はずっと始まらなかった)
    @Nullable
    static net.minecraft.core.BlockPos partyCampfire(PikminEntity pikmin) {
        if (!(pikmin.level() instanceof ServerLevel level) || pikmin.getOwnerUUID() == null || !hasDayCycle(level)) {
            return null;
        }
        long t = dayTime(level);
        if (t < PARTY_START || t >= PARTY_END) {
            return null;
        }
        HomeBase.Base base = baseOf(pikmin);
        if (base == null) {
            return null;
        }
        java.util.UUID owner = pikmin.getOwnerUUID();
        long day = HomeLog.dayOf(level);
        long now = level.getGameTime();
        PartyState st = PARTY.get(owner);
        if (st == null || st.day != day) {
            st = new PartyState();
            st.day = day;
            st.rolled = level.random.nextInt(PARTY_CHANCE) == 0;
            PARTY.put(owner, st);
            if (PARTY_DEBUG) {
                PARTY_LOG.info("[PikminParty] day {} roll={}", day, st.rolled);
            }
        }
        if (!st.rolled) {
            return null;
        }
        if (now >= st.nextCheck) {
            st.nextCheck = now + PARTY_RECHECK_TICKS;
            net.minecraft.core.BlockPos fire = nearestCampfire(level, owner, base);
            int count = fire == null ? 0 : countHomeBound(level, owner, base);
            st.fire = fire != null && count >= PARTY_MIN_RESIDENTS ? fire : null;
            if (PARTY_DEBUG) {
                PARTY_LOG.info("[PikminParty] campfire={} homeBound={} active={}", fire, count, st.fire != null);
            }
        }
        if (st.fire == null) {
            return null;
        }
        // 焚き火が消された・壊された: 次に調べ直すまで休む
        net.minecraft.world.level.block.state.BlockState s = level.getBlockState(st.fire);
        if (!(s.getBlock() instanceof net.minecraft.world.level.block.CampfireBlock)
                || !s.getValue(net.minecraft.world.level.block.CampfireBlock.LIT)) {
            st.fire = null;
            return null;
        }
        if (!st.announced) {
            st.announced = true;
            net.minecraft.world.entity.player.Player p = level.getPlayerByUUID(owner);
            if (p != null) {
                p.displayClientMessage(PikminText.msg("home_party_start"), false);
            }
        }
        return st.fire;
    }

    // 拠点の真ん中にいちばん近い、火のついた焚き火
    @Nullable
    private static net.minecraft.core.BlockPos nearestCampfire(ServerLevel level, java.util.UUID owner, HomeBase.Base base) {
        net.minecraft.core.BlockPos center = base.center();
        net.minecraft.core.BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (net.minecraft.core.BlockPos p : gatherSpots(level, owner, base)) {
            if (!(level.getBlockState(p).getBlock() instanceof net.minecraft.world.level.block.CampfireBlock)) {
                continue;
            }
            double d = p.distSqr(center);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    private static int countHomeBound(ServerLevel level, java.util.UUID owner, HomeBase.Base base) {
        return level.getEntitiesOfClass(PikminEntity.class, base.box(0.0D),
                p -> p.isAlive() && owner.equals(p.getOwnerUUID()) && p.isHomeBound()).size();
    }

    // ★夜に反応する敵の近さ(ブロック)。夜は、すぐそばの敵か攻撃されたときだけ起きる・逃げる(最終的には寝てほしい。ユーザーの指定)
    public static final double NIGHT_ENEMY_RANGE = 3.0D;
    // ★夜に住人が攻撃しに行く敵の近さ(ブロック)
    public static final double NIGHT_GUARD_RANGE = 5.0D;

    // 持ち主がベッドで寝ていて、近くにいるか(近くのピクミンもいっしょに寝る)
    private static boolean ownerSleepingNear(PikminEntity pikmin) {
        return ownerSleepingWithin(pikmin, NightGoal.OWNER_SLEEP_RANGE);
    }

    private static boolean ownerSleepingWithin(PikminEntity pikmin, double range) {
        net.minecraft.world.entity.player.Player owner = pikmin.getOwner();
        return owner != null && owner.isSleeping() && owner.level() == pikmin.level()
                && owner.distanceToSqr(pikmin) < range * range;
    }

    // ---- なつき度 ♥2 以上の子は、持ち主のベッドのまわりで寝る(ユーザーの指定) ----
    // ★ベッドのそばで寝るなつき度の段階・持ち主が寝たのに気づいて集まる距離(ブロック。ふつうの子は OWNER_SLEEP_RANGE)
    static final int BED_AFFECTION_LEVEL = 2;
    static final double BED_GATHER_RANGE = 32.0D;
    // ★朝のあいさつをするなつき度の段階・持ち主がこの距離(ブロック)以内にいるときだけ
    static final int MORNING_GREET_AFFECTION_LEVEL = 3;
    static final double MORNING_GREET_RANGE = 48.0D;

    // 持ち主のベッド(いま寝ているベッド。寝ていなければ、ふだん使っているベッド = 生き返る場所)。同じ世界で、拠点があれば拠点の中のものだけ
    @Nullable
    private static net.minecraft.core.BlockPos ownerBed(PikminEntity pikmin, ServerLevel level, @Nullable HomeBase.Base base) {
        if (!(pikmin.getOwner() instanceof net.minecraft.server.level.ServerPlayer owner) || owner.level() != level) {
            return null;
        }
        net.minecraft.core.BlockPos bed = owner.getSleepingPos().orElse(null);
        if (bed == null && level.dimension().equals(owner.getRespawnDimension())) {
            bed = owner.getRespawnPosition();
        }
        if (bed == null || !level.isLoaded(bed)
                || !(level.getBlockState(bed).getBlock() instanceof net.minecraft.world.level.block.BedBlock)) {
            return null;
        }
        if (base != null && !base.isInside(bed.getX() + 0.5D, bed.getY(), bed.getZ() + 0.5D, 0.0D)) {
            return null;
        }
        return bed;
    }

    // ベッドのまわりの寝る場所(ピクミンごとに向きと距離をずらす)
    @Nullable
    private static Vec3 bedSlot(PikminEntity pikmin, ServerLevel level, net.minecraft.core.BlockPos bed) {
        double angle = Math.toRadians((pikmin.getId() * 137.508D) % 360.0D);
        double radius = 1.6D + (pikmin.getId() % 4) * 0.5D;
        double px = bed.getX() + 0.5D + Math.cos(angle) * radius;
        double pz = bed.getZ() + 0.5D + Math.sin(angle) * radius;
        Vec3 at = standableNear(level, bed, px, pz);
        if (at == null) {
            at = standableNear(level, bed, bed.getX() + 0.5D - Math.cos(angle) * radius, bed.getZ() + 0.5D - Math.sin(angle) * radius);
        }
        return at;
    }

    public static class NightGoal extends Goal {
        // ★持ち主といっしょに寝る距離・寝る場所に着いたとみなす距離・あきらめて、その場で寝るまで(tick)・
        //   敵が来たら起きる距離(ブロック)・歩く速さ・道を探し直す間かく(tick)
        static final double OWNER_SLEEP_RANGE = 16.0D;
        private static final double ARRIVE_DISTANCE = 1.3D;
        private static final int GIVE_UP_TICKS = 600;
        private static final double WAKE_ENEMY_RANGE = NIGHT_ENEMY_RANGE;
        private static final double WALK_SPEED = 1.0D;
        private static final int REPATH_TICKS = 20;
        private static final int CHECK_INTERVAL = 5;
        // ★性格: のんびりな子は夕方に着いたらすぐ寝る・元気な子が寝る時刻(1日の時刻)・元気な子が寝る前にはねる確率(1/これ)
        private static final int LIVELY_SLEEP_TIME = 14500;
        private static final int LIVELY_HOP_CHANCE = 60;
        // ★ねぼすけが朝に起きる時刻(1日の時刻。ふつうの子は MORNING 23000 に起きる)
        private static final int SLEEPY_WAKE_TIME = 1500;
        // ★うたげ: 輪の半径(いちばん内がわ・1列ごとに足す・列の数)・回る速さ(ラジアン/tick)・歩く速さ・はねる間かく(tick)・
        //   のんびりな子が座って見る距離・音を鳴らす確率(1/これ、1匹・1tick ごと)・音符を出す確率
        private static final double PARTY_RADIUS = 2.0D;
        private static final double PARTY_RADIUS_STEP = 0.9D;
        private static final int PARTY_RINGS = 3;
        private static final double PARTY_SPIN = 0.025D;
        private static final double PARTY_WALK_SPEED = 0.9D;
        private static final int PARTY_HOP_INTERVAL = 16;
        private static final double PARTY_WATCH_RADIUS = 4.2D;
        private static final int PARTY_NOTE_SOUND_CHANCE = 220;
        private static final int PARTY_NOTE_PARTICLE_CHANCE = 30;
        // うたげの音(ペンタトニックの音の高さ)
        private static final float[] PARTY_PITCHES = {0.749F, 0.841F, 1.0F, 1.122F, 1.26F, 1.498F, 1.682F, 2.0F};

        private enum Mode { HOME, OWNER }

        private final PikminEntity pikmin;
        @Nullable
        private Mode mode;
        @Nullable
        private Vec3 slot;
        private int ticks;
        private int repath;
        private boolean arrived;
        private boolean wokenByEnemy;
        // うたげの焚き火(していなければ null)・のんびりな子が座って見ている
        @Nullable
        private net.minecraft.core.BlockPos party;
        private boolean partyWatching;

        public NightGoal(PikminEntity pikmin) {
            this.pikmin = pikmin;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.JUMP, Goal.Flag.LOOK));
        }

        // 休める状態か(戦う・木に登る・パニックなどをしていない)。
        // アイテムを運んでいる子は、夕方は運び終わるまで待つが、夜は持ったまま寝る(朝に続きを運ぶ。運び終わらずに寝ない子がいた)
        private boolean canRest() {
            PikminEntity p = this.pikmin;
            boolean carryOk = !p.getItemCarrier().isBusy() || isNight(p.level());
            return p.isAlive() && p.canSleepAgain() && p.getTarget() == null && carryOk
                    && !p.isPanicking() && !p.isDancing() && !p.isDowned() && !p.isThrown() && !p.isLatched()
                    && !p.isPassenger() && !p.isShocked() && !p.noPhysics;
        }

        @Nullable
        private Mode wantedMode() {
            // なつき度 ♥2 以上: 持ち主が寝たら、少し遠くからでもベッドのそばへ来て寝る
            if (this.pikmin.getAffectionLevel() >= BED_AFFECTION_LEVEL && ownerSleepingWithin(this.pikmin, BED_GATHER_RANGE)) {
                return Mode.OWNER;
            }
            if (this.pikmin.isHomeBound() && isRestTime(this.pikmin.level()) && baseOf(this.pikmin) != null) {
                return Mode.HOME;
            }
            // ねぼすけ: 朝になっても、SLEEPY_WAKE_TIME まで寝ている
            if (this.pikmin.isHomeBound() && this.pikmin.hasPersonality(PikminEntity.PERSONALITY_SLEEPY)
                    && this.pikmin.isPikminSleeping() && hasDayCycle(this.pikmin.level())
                    && (dayTime(this.pikmin.level()) >= MORNING || dayTime(this.pikmin.level()) < SLEEPY_WAKE_TIME)
                    && baseOf(this.pikmin) != null) {
                return Mode.HOME;
            }
            return ownerSleepingNear(this.pikmin) ? Mode.OWNER : null;
        }

        // 見えている敵が近くにいるか(壁やガラスの向こうの、来られない敵では起きない。ずっと寝ない子がいた)
        private boolean enemyNear() {
            return !this.pikmin.level().getEntitiesOfClass(Mob.class, this.pikmin.getBoundingBox().inflate(WAKE_ENEMY_RANGE),
                    m -> m instanceof Enemy && m.isAlive() && !(m instanceof PikminObstacle) && !(m instanceof SentryTurretEntity)
                            && this.pikmin.hasLineOfSight(m)).isEmpty();
        }

        @Override
        public boolean canUse() {
            // 調べる間かくは奇数(5)にする。マイクラはゴールを始めるかを1tickおき(ピクミンごとにずれる)にしか見ないので、
            // 10 のような偶数だと、半分くらいのピクミンでは一度も調べず、寝なかった
            if (this.pikmin.tickCount % CHECK_INTERVAL != 0 || !(this.pikmin.level() instanceof ServerLevel level) || !this.canRest()) {
                return false;
            }
            this.mode = this.wantedMode();
            if (this.mode == null || this.enemyNear()) {
                return false;
            }
            HomeBase.Base base = baseOf(this.pikmin);
            this.slot = null;
            if (this.pikmin.getAffectionLevel() >= BED_AFFECTION_LEVEL) {
                // ♥2 以上: 持ち主のベッドのまわりで寝る(拠点で休むときは、拠点の中のベッドだけ)
                net.minecraft.core.BlockPos bed = ownerBed(this.pikmin, level, this.mode == Mode.HOME ? base : null);
                if (bed != null) {
                    this.slot = bedSlot(this.pikmin, level, bed);
                }
            }
            if (this.slot == null && this.mode == Mode.HOME && base != null) {
                this.slot = sleepSlot(this.pikmin, level, base);
            }
            return true;
        }

        @Override
        public void start() {
            this.ticks = 0;
            this.repath = 0;
            this.arrived = this.slot == null;
            this.wokenByEnemy = false;
            this.party = null;
            this.partyWatching = false;
        }

        @Override
        public boolean canContinueToUse() {
            return !this.wokenByEnemy && this.canRest() && this.wantedMode() == this.mode;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            this.ticks++;
            // 敵が近づいたら起きる(住人は戦い、係は逃げる)
            if (this.ticks % 10 == 0 && this.enemyNear()) {
                this.pikmin.wakeUp();
                this.wokenByEnemy = true;
                return;
            }
            // うたげ(拠点で休む時間だけ)
            if (this.mode == Mode.HOME && (this.ticks % 20 == 1 || this.party != null)) {
                this.party = partyCampfire(this.pikmin);
            }
            if (this.mode == Mode.HOME && this.party != null) {
                this.tickParty(this.party);
                return;
            }
            if (this.pikmin.getRelaxPose() == PikminEntity.RELAX_PARTY || this.partyWatching) {
                this.pikmin.setRelaxPose(PikminEntity.RELAX_NONE);   // うたげが終わった: 寝る場所へ
                this.partyWatching = false;
                this.arrived = this.slot == null;
                this.ticks = 0;
            }
            if (!this.arrived && this.slot != null) {
                if (this.pikmin.position().distanceToSqr(this.slot.x, this.pikmin.getY(), this.slot.z) <= ARRIVE_DISTANCE * ARRIVE_DISTANCE
                        || this.ticks > GIVE_UP_TICKS) {
                    this.arrived = true;
                    this.pikmin.getNavigation().stop();
                } else if (--this.repath <= 0 || this.pikmin.getNavigation().isDone()) {
                    this.repath = REPATH_TICKS;
                    this.pikmin.getNavigation().moveTo(this.slot.x, this.slot.y, this.slot.z, WALK_SPEED);
                }
                return;
            }
            // 着いた: 夜(か持ち主が寝ている)なら寝る。夕方は、集まってのんびり待つ。
            // 性格: のんびりな子は夕方でも寝る、元気な子は夜ふかし(LIVELY_SLEEP_TIME まで、ときどきはねる)
            byte per = this.pikmin.getPersonality();
            boolean sleepNow;
            if (this.mode == Mode.OWNER) {
                sleepNow = true;
            } else if (per == PikminEntity.PERSONALITY_CALM || per == PikminEntity.PERSONALITY_SLEEPY) {
                sleepNow = true;   // のんびり・ねぼすけは、着いたらすぐ寝る
            } else if (per == PikminEntity.PERSONALITY_LIVELY) {
                sleepNow = isNight(this.pikmin.level()) && dayTime(this.pikmin.level()) >= LIVELY_SLEEP_TIME;
            } else {
                sleepNow = isNight(this.pikmin.level());
            }
            if (sleepNow) {
                this.pikmin.setPikminSleeping(true);
            } else if (per == PikminEntity.PERSONALITY_LIVELY && this.pikmin.getRandom().nextInt(LIVELY_HOP_CHANCE) == 0) {
                joyHop(this.pikmin);
            }
        }

        // うたげ: 焚き火のまわりを輪になって回りながら、両手を上げて踊る・はねる。のんびりな子は座って見る
        private void tickParty(net.minecraft.core.BlockPos fire) {
            this.pikmin.setPikminSleeping(false);
            Vec3 c = Vec3.atBottomCenterOf(fire);
            this.pikmin.getLookControl().setLookAt(c.x, c.y + 0.5D, c.z);
            double baseAngle = (this.pikmin.getId() * 2.39996D) % (Math.PI * 2.0D);
            if (this.pikmin.hasPersonality(PikminEntity.PERSONALITY_CALM) || this.pikmin.hasPersonality(PikminEntity.PERSONALITY_SLEEPY)) {
                // 座って見ている(手拍子のかわりに、ときどき音符)
                double x = c.x + Math.cos(baseAngle) * PARTY_WATCH_RADIUS;
                double z = c.z + Math.sin(baseAngle) * PARTY_WATCH_RADIUS;
                if (this.pikmin.distanceToSqr(x, this.pikmin.getY(), z) > ARRIVE_DISTANCE * ARRIVE_DISTANCE && !this.partyWatching) {
                    if (--this.repath <= 0 || this.pikmin.getNavigation().isDone()) {
                        this.repath = REPATH_TICKS;
                        this.pikmin.getNavigation().moveTo(x, c.y, z, WALK_SPEED);
                    }
                    return;
                }
                this.partyWatching = true;
                this.pikmin.getNavigation().stop();
                this.pikmin.setRelaxPose(this.pikmin.onGround() && !this.pikmin.isInWater() ? PikminEntity.RELAX_SIT : PikminEntity.RELAX_NONE);
                this.partyEffects(false);
                return;
            }
            long time = this.pikmin.level().getGameTime();
            double r = PARTY_RADIUS + (this.pikmin.getId() % PARTY_RINGS) * PARTY_RADIUS_STEP;
            // 列ごとに回る向きを反対にする
            double dir = (this.pikmin.getId() % PARTY_RINGS) % 2 == 0 ? 1.0D : -1.0D;
            double a = baseAngle + dir * time * PARTY_SPIN;
            double x = c.x + Math.cos(a) * r;
            double z = c.z + Math.sin(a) * r;
            if (this.ticks % 5 == 0 || this.pikmin.getNavigation().isDone()) {
                double speed = PARTY_WALK_SPEED * (this.pikmin.hasPersonality(PikminEntity.PERSONALITY_LIVELY) ? 1.15D : 1.0D);
                this.pikmin.getNavigation().moveTo(x, c.y, z, speed);
            }
            this.pikmin.setRelaxPose(PikminEntity.RELAX_PARTY);
            int hopEvery = this.pikmin.hasPersonality(PikminEntity.PERSONALITY_DANCER)
                    || this.pikmin.hasPersonality(PikminEntity.PERSONALITY_LIVELY) ? PARTY_HOP_INTERVAL / 2 : PARTY_HOP_INTERVAL;
            if ((time + this.pikmin.getId() * 5L) % hopEvery == 0) {
                joyHop(this.pikmin);
            }
            this.partyEffects(true);
        }

        // 音符のつぶと、ときどきベルの音(みんなで鳴らして、ゆるいメロディーになる)
        private void partyEffects(boolean dancing) {
            if (!(this.pikmin.level() instanceof ServerLevel level)) {
                return;
            }
            if (this.pikmin.getRandom().nextInt(PARTY_NOTE_PARTICLE_CHANCE) == 0) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.NOTE,
                        this.pikmin.getX(), this.pikmin.getY() + this.pikmin.getBbHeight() + 0.4D, this.pikmin.getZ(),
                        0, this.pikmin.getRandom().nextInt(25) / 24.0D, 0.0D, 0.0D, 1.0D);
            }
            if (dancing && this.pikmin.getRandom().nextInt(PARTY_NOTE_SOUND_CHANCE) == 0) {
                float pitch = PARTY_PITCHES[this.pikmin.getRandom().nextInt(PARTY_PITCHES.length)];
                level.playSound(null, this.pikmin.getX(), this.pikmin.getY(), this.pikmin.getZ(),
                        this.pikmin.getRandom().nextBoolean() ? net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BELL.value()
                                : net.minecraft.sounds.SoundEvents.NOTE_BLOCK_FLUTE.value(),
                        net.minecraft.sounds.SoundSource.NEUTRAL, 0.5F, pitch);
            }
        }

        @Override
        public void stop() {
            boolean wasSleeping = this.pikmin.isPikminSleeping();
            this.pikmin.setPikminSleeping(false);
            byte pose = this.pikmin.getRelaxPose();
            if (pose == PikminEntity.RELAX_PARTY || pose == PikminEntity.RELAX_SIT) {
                this.pikmin.setRelaxPose(PikminEntity.RELAX_NONE);
            }
            this.party = null;
            this.partyWatching = false;
            this.pikmin.getNavigation().stop();
            // 朝になった・持ち主が起きた: のびをして起きる(敵・攻撃で起きたときは、のびをしない)
            if (wasSleeping && !this.wokenByEnemy && this.pikmin.canSleepAgain()) {
                this.pikmin.startStretch();
                // なつき度 ♥3 の住人: のびのあと、持ち主のところへ朝のあいさつに行く(ユーザーの指定)
                net.minecraft.world.entity.player.Player owner = this.pikmin.getOwner();
                if (this.pikmin.getAffectionLevel() >= MORNING_GREET_AFFECTION_LEVEL && this.pikmin.isResident()
                        && !isRestTime(this.pikmin.level()) && owner != null && owner.level() == this.pikmin.level()
                        && owner.distanceToSqr(this.pikmin) < MORNING_GREET_RANGE * MORNING_GREET_RANGE) {
                    this.pikmin.queueMorningGreet();
                }
            }
            this.mode = null;
            this.slot = null;
        }
    }
}
