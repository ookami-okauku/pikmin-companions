package com.pikmin.companions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.PortalInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.ITeleporter;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

// どうくつの世界への行き来(仕切弁ボックスに入ったとき)。連れ歩き中のピクミンとオッチンも、いっしょに行く
public final class CaveTravel {

    // 土の洞窟と石の洞窟の世界(洞窟の種類の一覧は CaveType)
    public static final ResourceKey<Level> CAVE = CaveType.SOIL.getDimension();
    public static final ResourceKey<Level> CAVE_STONE = CaveType.STONE.getDimension();
    // 入口のバイオームに合う洞窟が、まだ作られていないときに、この中からランダムに選ぶ
    private static final List<ResourceKey<Level>> FALLBACK_CAVES = List.of(CAVE, CAVE_STONE);

    // ★洞窟に入ったときの、名前の表示の時間(tick): 出てくる・表示する・消える
    private static final int TITLE_FADE_IN = 10;
    private static final int TITLE_STAY = 50;
    private static final int TITLE_FADE_OUT = 15;
    // 行き先の洞窟を選ぶランダムを、ほかのランダムと分けるための数
    private static final long PICK_SALT = 0x5DEECE66DL;

    // ★移動したあと、もう一度移動できるまでの時間(60tick = 3秒)
    private static final int COOLDOWN_TICKS = 60;
    // ★いっしょに行く仲間を探す範囲(プレイヤーから、この距離以内)
    private static final double FOLLOWER_RANGE = 32.0D;
    // ★どうくつの中で、帰りのボックスを探す範囲(横)
    private static final int BOX_SEARCH_RADIUS = 8;
    // ★どうくつの中で、帰りのボックスを置ける場所を探す範囲(横)
    private static final int PLACE_SEARCH_RADIUS = 24;
    // ★どうくつの上下の、探さない厚さ(岩盤のあたり)
    private static final int EDGE_MARGIN = 6;
    // ★置ける場所がなかったときに、部屋を掘る高さ
    private static final int FALLBACK_Y = 24;
    // ★移動したときの音の大きさ
    private static final float TRAVEL_VOLUME = 0.8F;
    // ★土のどうくつのガーリップ: 真ん中から、この距離のあいだの床に置く(ブロック)と、探す回数
    private static final double FLARLIC_MIN_DIST = 16.0D;
    private static final double FLARLIC_MAX_DIST = 40.0D;
    private static final int FLARLIC_TRIES = 64;
    // ★地下2階からの帰りのボックス(いちばん深い階以外): 着く場所(真ん中の上りの穴)から、この距離のあいだの床に置く(ブロック)。
    // 探す回数(SPOT_TRIES)の半分を超えたら、RETURN_NEAR_MIN_DIST からも探す
    private static final double RETURN_MIN_DIST = 24.0D;
    private static final double RETURN_MAX_DIST = 60.0D;
    private static final double RETURN_NEAR_MIN_DIST = 10.0D;
    // ★自然の洞窟で、帰りのボックスを置かない、広場のふちのまわりの幅(ブロック)
    private static final int ARENA_KEEP_OUT = 3;
    // ★置ける床を、ランダムに探す回数
    private static final int SPOT_TRIES = 128;
    // 帰りのボックスの場所のランダムを、ほかと分けるための数
    private static final int RETURN_SALT = 11;
    // ★下の階への穴(人工の洞窟): 大部屋の壁からの距離(廊下の入口をふさがない)
    private static final int HOLE_CORNER_INSET = 4;

    // 帰る場所(入ったボックスの位置と世界)を、プレイヤーに覚えさせるときの名前
    private static final String RETURN_KEY = "PikminCaveReturn";

    // プレイヤーごとの、次に移動できる時刻(サーバーの tick 数)
    private static final Map<UUID, Integer> COOLDOWNS = new HashMap<>();

    private CaveTravel() {
    }

    public static boolean isCave(Level level) {
        return CaveType.fromDimension(level.dimension()) != null;
    }

    // このボックスから行く、洞窟の世界。どのバイオームからでも全部の洞窟に行けるが、
    // 出やすさ(重み)は入口のバイオームで変わる(CaveType.BiomeGroup の表)。
    // 世界のシードとボックスの位置でランダムに選ぶ = 同じボックスからは、いつも同じ洞窟
    private static ResourceKey<Level> pickCave(MinecraftServer server, ServerLevel from, BlockPos boxMain) {
        CaveType.BiomeGroup group = CaveType.BiomeGroup.of(from, boxMain);
        RandomSource pickRandom = RandomSource.create(from.getSeed() ^ boxMain.asLong() ^ PICK_SALT);
        int total = 0;
        for (CaveType type : CaveType.values()) {
            if (server.getLevel(type.getDimension()) != null) {
                total += group.weight(type);
            }
        }
        if (total > 0) {
            int roll = pickRandom.nextInt(total);
            for (CaveType type : CaveType.values()) {
                if (server.getLevel(type.getDimension()) == null) {
                    continue;
                }
                roll -= group.weight(type);
                if (roll < 0) {
                    return type.getDimension();
                }
            }
        }
        RandomSource random = RandomSource.create(from.getSeed() ^ boxMain.asLong());
        return FALLBACK_CAVES.get(random.nextInt(FALLBACK_CAVES.size()));
    }

    // 洞窟に着いたとき、画面の真ん中に「〇〇の洞窟」と難易度を出す
    private static void showCaveTitle(ServerPlayer player, ServerLevel cave, int layer) {
        CaveType type = CaveType.fromDimension(cave.dimension());
        if (type == null) {
            return;
        }
        player.connection.send(new ClientboundSetTitlesAnimationPacket(TITLE_FADE_IN, TITLE_STAY, TITLE_FADE_OUT));
        player.connection.send(new ClientboundSetTitleTextPacket(type.displayName()));
        // いちばん深い階では「FINAL FLOOR」も出す
        boolean last = layer >= type.getDifficulty().getLayers();
        player.connection.send(new ClientboundSetSubtitleTextPacket(
                PikminText.msg(last ? "cave_sublevel_final" : "cave_sublevel", layer, type.getDifficulty().displayName())));
    }

    // ボックスに入ったとき(entityInside から呼ばれる)。実際の移動は、このtickの終わりに行う
    // deeper = 地下への穴(どうくつの中なら、up = false で1つ下の階へ、up = true で1つ上の階へ行く)
    public static void travel(ServerPlayer player, BlockPos boxMain, boolean deeper, boolean up) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        int now = server.getTickCount();
        Integer until = COOLDOWNS.get(player.getUUID());
        // サーバーの tick 数は、ワールドを開き直すと0に戻る。前に遊んだワールドの待ち時間が残っていたら無視する
        // (残っていると、前に遊んだ時間だけ、ずっと移動できなくなる)
        if (until != null && now < until && until - now <= COOLDOWN_TICKS) {
            return;
        }
        COOLDOWNS.put(player.getUUID(), now + COOLDOWN_TICKS);
        server.tell(new TickTask(now, () -> doTravel(player, boxMain, deeper, up)));
    }

    private static void doTravel(ServerPlayer player, BlockPos boxMain, boolean deeper, boolean up) {
        if (!player.isAlive() || player.hasDisconnected()) {
            return;
        }
        MinecraftServer server = player.server;
        ServerLevel from = player.serverLevel();
        ServerLevel to;
        BlockPos arrival;

        int layer = CaveArea.layerOf(boxMain.getZ());
        if (isCave(from) && deeper && up && layer > 1) {
            // 上りの穴 → 1つ上の階の、下への穴のとなり(覚えていなければ、その階の着く場所)
            to = from;
            BlockPos upper = CaveArea.prevLayerCenter(boxMain.getX(), boxMain.getZ());
            BlockPos hole = CaveHoleData.get(to).getDownHole(upper.getX(), upper.getZ());
            if (hole == null || !(to.getBlockState(hole).getBlock() instanceof ValveBoxBlock)) {
                hole = findOrMakeArrival(to, upper.getX(), upper.getZ());
            }
            arrival = arrivalBeside(to, hole);
        } else if (isCave(from) && deeper && !up && layer < deepestLayer(from)) {
            // 下への穴 → 同じどうくつの、1つ下の階(着く場所は上りの穴。帰る場所は、地上の入口のまま)
            to = from;
            BlockPos center = CaveArea.nextLayerCenter(boxMain.getX(), boxMain.getZ());
            BlockPos caveBox = findOrMakeArrival(to, center.getX(), center.getZ());
            arrival = arrivalBeside(to, caveBox);
        } else if (isCave(from)) {
            // どうくつ → 元の世界(入ったボックスのとなり)
            CompoundTag ret = player.getPersistentData().getCompound(RETURN_KEY);
            ServerLevel back = null;
            if (ret.contains("Dim")) {
                back = server.getLevel(ResourceKey.create(Registries.DIMENSION, new ResourceLocation(ret.getString("Dim"))));
            }
            if (back != null && !isCave(back)) {
                to = back;
                BlockPos box = new BlockPos(ret.getInt("X"), ret.getInt("Y"), ret.getInt("Z"));
                arrival = arrivalBeside(to, box);
            } else {
                // 覚えていなければ、ふつうの世界の、はじめの場所へ
                to = server.overworld();
                arrival = to.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, to.getSharedSpawnPos());
            }
        } else {
            // 元の世界 → どうくつ
            to = server.getLevel(pickCave(server, from, boxMain));
            if (to == null) {
                return;
            }
            CompoundTag ret = new CompoundTag();
            ret.putString("Dim", from.dimension().location().toString());
            ret.putInt("X", boxMain.getX());
            ret.putInt("Y", boxMain.getY());
            ret.putInt("Z", boxMain.getZ());
            player.getPersistentData().put(RETURN_KEY, ret);

            BlockPos center = CaveArea.centerOf(boxMain.getX(), boxMain.getZ());   // 区画の真ん中に着く
            BlockPos caveBox = findOrMakeArrival(to, center.getX(), center.getZ());
            arrival = arrivalBeside(to, caveBox);
        }

        // いっしょに行く仲間(連れ歩き中のピクミンと、オッチン)
        List<Entity> followers = new ArrayList<>();
        Entity vehicle = player.getVehicle();
        // オッチンは、連れ歩き中・乗っている・突進中(突進のすぐあと)なら、いっしょに行く
        List<OatchiEntity> oatchis = from.getEntitiesOfClass(OatchiEntity.class,
                player.getBoundingBox().inflate(FOLLOWER_RANGE),
                o -> o.isAlive() && o.isOwnedBy(player) && (o.goesWithOwnerThroughBox() || o == vehicle));

        player.stopRiding();
        // 突進をやめて、お尻のピクミンを降ろしてから移す(突進中のまま移すと、おかしくなるため)
        for (OatchiEntity o : oatchis) {
            o.prepareForBoxTravel();
        }
        // ピクミンは、オッチンのお尻から降りたあとで集める(お尻に乗っていたピクミンも、いっしょに行く)
        followers.addAll(from.getEntitiesOfClass(PikminEntity.class,
                player.getBoundingBox().inflate(FOLLOWER_RANGE),
                p -> p.isAlive() && p.isFollowing() && !p.isPassenger()
                        && player.getUUID().equals(p.getOwnerUUID())));
        followers.addAll(oatchis);
        Vec3 dest = Vec3.atBottomCenterOf(arrival);
        player.teleportTo(to, dest.x, dest.y, dest.z, player.getYRot(), player.getXRot());
        to.playSound(null, dest.x, dest.y, dest.z, SoundEvents.IRON_TRAPDOOR_CLOSE,
                SoundSource.PLAYERS, TRAVEL_VOLUME, 0.8F);
        showCaveTitle(player, to, CaveArea.layerOf(arrival.getZ()));
        if (isCave(to)) {
            placeNectarEggs(to, player, arrival);   // 入るたびに、その階に大地のエキスの卵を置き直す
        }

        // 仲間は、プレイヤーのまわりに、うずまき状に散らして置く(同じ1点に重ねると、圧死するため)。
        // 乗っていたオッチンだけは、乗せ直すので、プレイヤーと同じ場所
        Entity newMount = null;
        int slot = 0;
        for (Entity e : followers) {
            Vec3 spot;
            if (e == vehicle) {
                // 乗っていたオッチンは、体がまるごと入るなら、プレイヤーと同じ場所。入らなければ(オッチンは幅が広いので、
                // 壁やボックスにめりこんで窒息する)、まわりの、体が入る場所
                spot = fitsAt(to, e, dest) ? dest : findSpreadSpot(to, e, dest, 0);
            } else {
                spot = findSpreadSpot(to, e, dest, slot++);
            }
            Entity moved = moveEntity(e, to, spot);
            if (e == vehicle) {
                newMount = moved;
            }
            if (moved instanceof PikminEntity pikmin) {
                pikmin.protectFromCrowding(ARRIVAL_CROWD_PROTECT_TICKS);   // 念のため、着いてしばらくは圧死しない
            }
            if (moved instanceof OatchiEntity oatchi) {
                oatchi.protectFromWalls(ARRIVAL_CROWD_PROTECT_TICKS);      // 念のため、着いてしばらくは窒息しない
            }
        }
        // 乗っていたオッチンには、少し待ってから乗せ直す(移った直後に乗せると、オッチンがまだ画面に届いていなくて、
        // 見えない乗り物に乗ったままになり、ボックスに入れない・ふたを開けられない、などになるため)
        if (newMount != null) {
            PENDING_REMOUNTS.put(player.getUUID(), new PendingRemount(newMount.getUUID(), REMOUNT_DELAY_TICKS));
        }
    }

    // ★着いたとき、仲間を散らす: うずまきの、いちばん内側の半径・1匹ごとに広がる量(ブロック)・回る角度(ラジアン)
    private static final double SPREAD_BASE_RADIUS = 1.5D;
    private static final double SPREAD_GROWTH = 0.35D;
    private static final double SPREAD_ANGLE_STEP = 2.4D;
    // ★よい場所が見つからないとき、さらに外側を試す回数
    private static final int SPREAD_TRIES = 6;
    // ★着いてから、ピクミンが圧死のダメージを受けない時間(tick。60 = 3秒)
    private static final int ARRIVAL_CROWD_PROTECT_TICKS = 60;

    // 着いた場所(center)のまわりの、slot 番目の置き場所。壁の中・足場がない・ボックスの中はさける。見つからなければ center
    private static Vec3 findSpreadSpot(ServerLevel level, Entity entity, Vec3 center, int slot) {
        for (int t = 0; t < SPREAD_TRIES; t++) {
            int i = slot + t * 7;   // うまくいかないときは、もっと外側の場所を試す
            double angle = i * SPREAD_ANGLE_STEP;
            double radius = SPREAD_BASE_RADIUS + SPREAD_GROWTH * Math.sqrt(i);
            double x = center.x + Math.cos(angle) * radius;
            double z = center.z + Math.sin(angle) * radius;
            for (int dy = 0; dy <= 2; dy++) {
                double y = Math.floor(center.y) + (dy == 2 ? -1 : dy);   // 同じ高さ → 1つ上 → 1つ下
                Vec3 pos = new Vec3(x, y, z);
                if (fitsAt(level, entity, pos)) {
                    return pos;
                }
            }
        }
        return center;
    }

    // pos(足元)に、その体がまるごと入るか(壁の中でない・足場がある・ボックスの上や中でない)
    private static boolean fitsAt(ServerLevel level, Entity entity, Vec3 pos) {
        BlockPos feet = BlockPos.containing(pos);
        BlockPos below = feet.below();
        if (level.getBlockState(feet).getBlock() instanceof ValveBoxBlock
                || level.getBlockState(below).getBlock() instanceof ValveBoxBlock
                || level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
            return false;
        }
        double half = entity.getBbWidth() * 0.5D;
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(
                pos.x - half, pos.y, pos.z - half, pos.x + half, pos.y + entity.getBbHeight(), pos.z + half);
        return level.noCollision(box);
    }

    // ★移ったあと、オッチンに乗せ直すまでの待ち時間(tick)と、乗せ直せる距離(ブロック)
    private static final int REMOUNT_DELAY_TICKS = 5;
    private static final double REMOUNT_RANGE = 8.0D;

    // 乗せ直しを待っているプレイヤー → 乗せるオッチンと、残りの待ち時間
    private static final Map<UUID, PendingRemount> PENDING_REMOUNTS = new HashMap<>();

    private static final class PendingRemount {
        final UUID mount;
        int ticksLeft;

        PendingRemount(UUID mount, int ticksLeft) {
            this.mount = mount;
            this.ticksLeft = ticksLeft;
        }
    }

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener(CaveTravel::onPlayerTick);
    }

    // 毎tick(サーバー側のプレイヤー): 乗せ直しと、消えた乗り物から降ろす
    private static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) {
            return;
        }
        // 乗り物が消えた・別の世界にある: 乗ったままにしない(動けなくなるのを防ぐ)
        Entity vehicle = player.getVehicle();
        if (vehicle != null && (vehicle.isRemoved() || vehicle.level() != player.level())) {
            player.stopRiding();
        }

        PendingRemount pending = PENDING_REMOUNTS.get(player.getUUID());
        if (pending == null || --pending.ticksLeft > 0) {
            return;
        }
        PENDING_REMOUNTS.remove(player.getUUID());
        Entity mount = player.serverLevel().getEntity(pending.mount);
        if (mount instanceof OatchiEntity oatchi && oatchi.isAlive() && !oatchi.isRemoved()
                && player.isAlive() && !player.isPassenger()
                && player.distanceToSqr(oatchi) <= REMOUNT_RANGE * REMOUNT_RANGE) {
            player.startRiding(oatchi, true);
        }
    }

    // ピクミン・オッチンを、別の世界へ移す(新しい世界では、別の「体」になるので、それを返す)
    @Nullable
    private static Entity moveEntity(Entity entity, ServerLevel to, Vec3 dest) {
        if (entity.level() == to) {
            entity.teleportTo(dest.x, dest.y, dest.z);
            return entity;
        }
        return entity.changeDimension(to, new ITeleporter() {
            @Override
            public PortalInfo getPortalInfo(Entity e, ServerLevel destWorld,
                                            Function<ServerLevel, PortalInfo> defaultPortalInfo) {
                return new PortalInfo(dest, Vec3.ZERO, e.getYRot(), e.getXRot());
            }

            @Override
            public Entity placeEntity(Entity e, ServerLevel currentWorld, ServerLevel destWorld,
                                      float yaw, Function<Boolean, Entity> repositionEntity) {
                return repositionEntity.apply(false);
            }
        });
    }

    // ---- どうくつの中の、着く場所(地下1階 = 帰りのボックス、地下2階から = 上りの穴) ----

    // その階の真ん中のあたりで、着く場所のボックス(地下1階は仕切弁ボックス、地下2階からは上りの「地下への穴」)を探す。
    // なければ、床のある場所に作る(初めて作るときに、その階のガーリップ・帰りのボックス・下への穴も置く)
    private static BlockPos findOrMakeArrival(ServerLevel cave, int x, int z) {
        int layer = CaveArea.layerOf(z);
        BlockState arrivalState = layer == 1
                ? ValveBoxes.VALVE_BOX.get().defaultBlockState()
                : ValveBoxes.CAVE_HOLE.get().defaultBlockState().setValue(ValveBoxBlock.UP, true);
        int minY = cave.getMinBuildHeight() + EDGE_MARGIN;
        int maxY = cave.getMaxBuildHeight() - EDGE_MARGIN;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

        // すでにあるボックス(前に来たときに作ったもの)
        for (int dx = -BOX_SEARCH_RADIUS; dx <= BOX_SEARCH_RADIUS; dx++) {
            for (int dz = -BOX_SEARCH_RADIUS; dz <= BOX_SEARCH_RADIUS; dz++) {
                for (int y = minY; y <= maxY; y++) {
                    BlockState s = cave.getBlockState(m.set(x + dx, y, z + dz));
                    if (s.is(arrivalState.getBlock()) && s.getValue(ValveBoxBlock.PART) == ValveBoxPart.MAIN
                            && s.getValue(ValveBoxBlock.UP) == arrivalState.getValue(ValveBoxBlock.UP)) {
                        return m.immutable();
                    }
                }
            }
        }

        // 床のある場所を、近い順に探す
        BlockPos box = null;
        for (int r = 0; r <= PLACE_SEARCH_RADIUS && box == null; r++) {
            for (int dx = -r; dx <= r && box == null; dx++) {
                for (int dz = -r; dz <= r && box == null; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;   // 外周だけ(内側は、もう調べた)
                    }
                    for (int y = maxY; y >= minY; y--) {
                        BlockPos floor = new BlockPos(x + dx, y, z + dz);
                        if (canPlaceBox(cave, floor)) {
                            box = floor.above();   // 床の上に置く
                            break;
                        }
                    }
                }
            }
        }
        // どこにもなければ、小さな部屋を掘って置く
        if (box == null) {
            box = carveRoom(cave, new BlockPos(x, FALLBACK_Y, z));
        }
        ValveBoxBlock.placeWhole(cave, arrivalState, box, false);
        placeFlarlic(cave, x, z, box);
        if (layer >= 2) {
            placeReturnBox(cave, x, z);
        }
        placeDownHole(cave, x, z);
        placeRawLumps(cave, x, z);
        placeHazardVents(cave, x, z);
        placeBoss(cave, x, z);
        return box;
    }

    // いちばん深い階(FINAL FLOOR)の、ボスと戦う広場の真ん中に、ボスを出す(着く場所を初めて作るときに1回だけ。
    // 倒したら、もう出ない)。ボスは洞窟の難しさで決める(ユーザーの指定): ふつうの洞窟はダマグモインフェルノ、
    // むずかしい洞窟(溶岩・氷・工業・おもちゃ・コンクリート)はダマグモキャノン、かんたん・とてもむずかしい洞窟はクイーンチャッピー
    // (usesGroovyBoss・usesManAtLegsBoss。ボスを足したら、ここで洞窟ごとに入れ替える)。
    // 自然の洞窟: 広場の真ん中で、階段のほうを向く。人工の洞窟: 大部屋の真ん中で、着く場所(階の真ん中)のほうを向く
    private static void placeBoss(ServerLevel cave, int centerX, int centerZ) {
        CaveType type = CaveType.fromDimension(cave.dimension());
        if (type == null || CaveArea.layerOf(centerZ) < deepestLayer(cave)) {
            return;
        }
        BlockPos spot = null;
        if (type.isArtificial()) {
            for (ArtificialLayout.Box box : ArtificialLayout.build(cave.getSeed(), centerX, centerZ)) {
                if (box.boss()) {
                    spot = new BlockPos((box.x1() + box.x2()) / 2, box.y1(), (box.z1() + box.z2()) / 2);
                    break;
                }
            }
        }
        if (spot == null) {
            BlockPos arena = CaveArena.center(cave.getSeed(), centerX, centerZ);
            spot = new BlockPos(arena.getX(), CaveArena.FLOOR_Y + 1, arena.getZ());
        }
        Direction facing = CaveArena.stairDirection(spot, centerX, centerZ);
        cave.getChunk(spot);   // ボスの場所の地形を先に作っておく(床にうまらないように)
        AABB around = new AABB(spot).inflate(CaveArena.RADIUS);
        if (!cave.getEntitiesOfClass(EmpressBulblaxEntity.class, around).isEmpty()
                || !cave.getEntitiesOfClass(ManAtLegsEntity.class, around).isEmpty()
                || !cave.getEntitiesOfClass(GroovyLongLegsEntity.class, around).isEmpty()) {
            return;
        }
        if (usesGroovyBoss(type)) {
            GroovyLongLegsEntity boss = GroovyLongLegs.GROOVY_LONG_LEGS.get().create(cave);
            if (boss == null) {
                return;
            }
            boss.moveTo(spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D, 0.0F, 0.0F);
            boss.setupAsCaveBoss(facing);
            cave.addFreshEntity(boss);
            return;
        }
        if (usesManAtLegsBoss(type)) {
            ManAtLegsEntity boss = ManAtLegs.MAN_AT_LEGS.get().create(cave);
            if (boss == null) {
                return;
            }
            boss.moveTo(spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D, 0.0F, 0.0F);
            boss.setupAsCaveBoss(facing);
            cave.addFreshEntity(boss);
            return;
        }
        EmpressBulblaxEntity boss = EmpressBulblaxes.EMPRESS_BULBLAX.get().create(cave);
        if (boss == null) {
            return;
        }
        boss.moveTo(spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D, 0.0F, 0.0F);
        boss.setupAsCaveBoss(facing);
        cave.addFreshEntity(boss);
    }

    // この洞窟のボスがダマグモインフェルノか(ユーザーの指定: 難易度「ふつう」の洞窟)
    private static boolean usesGroovyBoss(CaveType type) {
        return type.getDifficulty() == CaveType.Difficulty.NORMAL;
    }

    // この洞窟のボスがダマグモキャノンか(ユーザーの指定: 難易度「むずかしい」の洞窟)
    private static boolean usesManAtLegsBoss(CaveType type) {
        return type.getDifficulty() == CaveType.Difficulty.HARD;
    }

    // ★シザイの塊: 1つの階に、この数(最小〜最大)だけ置く(ユーザーの指定: 3個ちょうど。前は1〜2個)
    private static final int LUMP_MIN = 3;
    private static final int LUMP_MAX = 3;
    // ★シザイの塊を置く、階の真ん中からの距離(後半の探しかたでは LUMP_NEAR_MIN_DIST から)
    private static final double LUMP_MIN_DIST = 12.0D;
    private static final double LUMP_MAX_DIST = 60.0D;
    private static final double LUMP_NEAR_MIN_DIST = 6.0D;
    // 置く数を決める乱数と、場所を探す乱数の種(ほかのものと場所がかぶらないように、別の数)
    private static final int LUMP_COUNT_SALT = 20;
    private static final int LUMP_SPOT_SALT = 21;

    // その階に、シザイの塊を LUMP_MIN〜LUMP_MAX 個置く(着く場所を初めて作るときに1回だけ。
    // 取りきったら、もう出ない。また来ても出ない)。ボスと戦う広場・大部屋・廊下には置かない(findBoxSpot)
    private static void placeRawLumps(ServerLevel cave, int centerX, int centerZ) {
        RandomSource random = RandomSource.create(cave.getSeed() ^ BlockPos.asLong(centerX, LUMP_COUNT_SALT, centerZ));
        int count = LUMP_MIN + random.nextInt(LUMP_MAX - LUMP_MIN + 1);
        for (int i = 0; i < count; i++) {
            BlockPos pos = findBoxSpot(cave, centerX, centerZ, LUMP_MIN_DIST, LUMP_MAX_DIST, LUMP_NEAR_MIN_DIST,
                    LUMP_SPOT_SALT + i);
            if (pos == null || !cave.getBlockState(pos).isAir()
                    || !cave.getEntitiesOfClass(RawLumpEntity.class, new AABB(pos).inflate(4.0D)).isEmpty()) {
                continue;
            }
            RawLumpEntity lump = RawLumps.RAW_LUMP.get().create(cave);
            if (lump == null) {
                continue;
            }
            lump.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, random.nextFloat() * 360.0F, 0.0F);
            lump.setPersistenceRequired();   // 遠くに離れても、消えない(取りきるまで残る)
            cave.addFreshEntity(lump);
        }
    }

    // ★大地のエキスの卵: どうくつの階に入るたびに、この数だけ置く(ユーザーの指定: 入るたびに決まった数)
    private static final int NECTAR_EGG_COUNT = 2;
    // ★卵を置く、階の真ん中からの距離(後半の探しかたでは NECTAR_EGG_NEAR_MIN_DIST から)
    private static final double NECTAR_EGG_MIN_DIST = 12.0D;
    private static final double NECTAR_EGG_MAX_DIST = 60.0D;
    private static final double NECTAR_EGG_NEAR_MIN_DIST = 6.0D;

    // その階に入ったとき、大地のエキスの卵を NECTAR_EGG_COUNT 個置く。前の回の卵は消える(NectarEggEntity.tick)。
    // ほかのプレイヤーがもうその階にいるときは、置き直さない(その人の卵が消えないように)。
    // 場所はシザイの塊と同じ探しかた(ボスと戦う広場・大部屋・廊下には置かない、findBoxSpot)。毎回ちがう場所
    private static void placeNectarEggs(ServerLevel cave, ServerPlayer player, BlockPos arrival) {
        BlockPos center = CaveArea.centerOf(arrival.getX(), arrival.getZ());
        for (ServerPlayer other : cave.players()) {
            if (other != player && !other.isSpectator()
                    && CaveArea.centerOf(other.getBlockX(), other.getBlockZ()).equals(center)) {
                return;
            }
        }
        int visit = CaveHoleData.get(cave).nextEggVisit(center.getX(), center.getZ());
        RandomSource random = cave.random;
        for (int i = 0; i < NECTAR_EGG_COUNT; i++) {
            BlockPos pos = findBoxSpot(cave, center.getX(), center.getZ(), NECTAR_EGG_MIN_DIST, NECTAR_EGG_MAX_DIST,
                    NECTAR_EGG_NEAR_MIN_DIST, random.nextInt());
            if (pos == null || !cave.getBlockState(pos).isAir() || !cave.getBlockState(pos.above()).isAir()) {
                continue;
            }
            NectarEggEntity egg = NectarEggs.NECTAR_EGG.get().create(cave);
            if (egg == null) {
                continue;
            }
            egg.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, random.nextFloat() * 360.0F, 0.0F);
            egg.setCaveVisit(visit);
            cave.addFreshEntity(egg);
        }
    }

    // ★火を吹く穴・毒を吹き出す穴: 1つの階に置く数(最小〜最大)と、階の真ん中からの距離
    private static final int VENT_MIN = 2;
    private static final int VENT_MAX = 4;
    private static final double VENT_MIN_DIST = 14.0D;
    private static final double VENT_MAX_DIST = 60.0D;
    private static final double VENT_NEAR_MIN_DIST = 8.0D;
    // 置く数を決める乱数と、場所を探す乱数の種(ほかのものと場所がかぶらないように、別の数)
    private static final int VENT_COUNT_SALT = 40;
    private static final int VENT_SPOT_SALT = 41;

    // ★洞窟ごとの、火の穴の割合(%。のこりは毒の穴)
    private static int fireVentPercent(@Nullable CaveType type) {
        if (type == null) {
            return 50;
        }
        switch (type) {
            case LAVA:       return 80;   // 溶岩: 火が多い
            case INDUSTRIAL: return 60;
            case MUD:        return 20;   // 泥: 毒が多い
            case SOIL:       return 40;
            case WATER:      return 30;
            case TILE:       return 30;
            default:         return 50;
        }
    }

    // その階に、火を吹く穴・毒を吹き出す穴を VENT_MIN〜VENT_MAX 個置く(着く場所を初めて作るときに1回だけ。
    // 壊したら、もう出ない)。場所はシザイの塊と同じ探しかた(人工 = ふつうの部屋の床、自然 = ボスの広場の外の床)
    private static void placeHazardVents(ServerLevel cave, int centerX, int centerZ) {
        CaveType type = CaveType.fromDimension(cave.dimension());
        RandomSource random = RandomSource.create(cave.getSeed() ^ BlockPos.asLong(centerX, VENT_COUNT_SALT, centerZ));
        int count = VENT_MIN + random.nextInt(VENT_MAX - VENT_MIN + 1);
        for (int i = 0; i < count; i++) {
            BlockPos pos = findBoxSpot(cave, centerX, centerZ, VENT_MIN_DIST, VENT_MAX_DIST, VENT_NEAR_MIN_DIST,
                    VENT_SPOT_SALT + i);
            if (pos == null || !cave.getBlockState(pos).isAir()
                    || !cave.getEntitiesOfClass(HazardVentEntity.class, new AABB(pos).inflate(4.0D)).isEmpty()) {
                continue;
            }
            boolean fire = random.nextInt(100) < fireVentPercent(type);
            HazardVentEntity vent = HazardVents.VENTS.get(fire ? HazardVentEntity.Kind.FIRE : HazardVentEntity.Kind.POISON)
                    .get().create(cave);
            if (vent == null) {
                continue;
            }
            vent.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, random.nextInt(4) * 90.0F, 0.0F);
            cave.addFreshEntity(vent);
        }
    }

    // 小さな部屋(床と、上3マスの空気)を掘って、ボックスを置く場所(床の上)を返す
    private static BlockPos carveRoom(ServerLevel cave, BlockPos floor) {
        for (int dx = -2; dx <= 3; dx++) {
            for (int dz = -2; dz <= 3; dz++) {
                cave.setBlockAndUpdate(floor.offset(dx, 0, dz), Blocks.STONE.defaultBlockState());
                for (int dy = 1; dy <= 3; dy++) {
                    cave.setBlockAndUpdate(floor.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
        return floor.above();
    }

    // そのどうくつの、いちばん深い階(難易度で決まる)
    private static int deepestLayer(ServerLevel cave) {
        CaveType type = CaveType.fromDimension(cave.dimension());
        return type == null ? 1 : type.getDifficulty().getLayers();
    }

    // 地下2階からの、帰りのボックス(地上へ戻る仕切弁ボックス)。着く場所(上りの穴)とは別の、少し離れた床に置く。
    // いちばん深い階では、ボスと戦う場所(人工=大部屋、自然=広場)のすみに置く
    private static void placeReturnBox(ServerLevel cave, int centerX, int centerZ) {
        if (CaveArea.layerOf(centerZ) >= deepestLayer(cave)) {
            ValveBoxBlock.placeWhole(cave, fieldCorner(cave, centerX, centerZ), false);
            return;
        }
        BlockPos box = findBoxSpot(cave, centerX, centerZ, RETURN_MIN_DIST, RETURN_MAX_DIST, RETURN_NEAR_MIN_DIST, RETURN_SALT);
        if (box == null) {
            box = carveRoom(cave, new BlockPos(centerX - (int) RETURN_MIN_DIST, FALLBACK_Y, centerZ));
        }
        ValveBoxBlock.placeWhole(cave, box, false);
    }

    // 下の階への「地下への穴」を置く(いちばん深い階には置かない)。置いた場所は CaveHoleData に覚える。
    // ボスと戦う場所のすみ(人工=大部屋の、真ん中からいちばん遠いすみ。自然=広場の、階段の反対がわ)
    private static void placeDownHole(ServerLevel cave, int centerX, int centerZ) {
        CaveType type = CaveType.fromDimension(cave.dimension());
        if (type == null || CaveArea.layerOf(centerZ) >= type.getDifficulty().getLayers()) {
            return;
        }
        BlockPos hole = fieldCorner(cave, centerX, centerZ);
        ValveBoxBlock.placeWhole(cave, ValveBoxes.CAVE_HOLE.get(), hole, false);
        CaveHoleData.get(cave).setDownHole(hole);
    }

    // ボスと戦う場所の「すみ」の、ボックスを置く位置(2×2の北西のすみ)。
    // 人工の洞窟: 大部屋の4つのすみ(壁から HOLE_CORNER_INSET)のうち、真ん中からいちばん遠いところ。
    // 自然の洞窟: くぼんだ広場の、階段の反対がわのはしの近く(CaveArena.cornerBox)
    private static BlockPos fieldCorner(ServerLevel cave, int centerX, int centerZ) {
        CaveType type = CaveType.fromDimension(cave.dimension());
        BlockPos hole = null;
        if (type != null && type.isArtificial()) {
            for (ArtificialLayout.Box box : ArtificialLayout.build(cave.getSeed(), centerX, centerZ)) {
                if (!box.boss()) {
                    continue;
                }
                // 4つのすみ(壁から HOLE_CORNER_INSET。廊下の入口と、柱・塔をさける)のうち、真ん中からいちばん遠いところ
                int[] xs = {box.x1() + HOLE_CORNER_INSET, box.x2() - HOLE_CORNER_INSET - 1};
                int[] zs = {box.z1() + HOLE_CORNER_INSET, box.z2() - HOLE_CORNER_INSET - 1};
                for (int hx : xs) {
                    for (int hz : zs) {
                        BlockPos p = new BlockPos(hx, box.y1(), hz);
                        if (hole == null || p.distToLowCornerSqr(centerX, p.getY(), centerZ)
                                > hole.distToLowCornerSqr(centerX, hole.getY(), centerZ)) {
                            hole = p;
                        }
                    }
                }
            }
        }
        if (hole == null) {
            hole = CaveArena.cornerBox(cave.getSeed(), centerX, centerZ);
        }
        return hole;
    }

    // 真ん中から minDist〜maxDist の、ボックスを置ける床を、ランダムに探す(見つかれば、ボックスを置く位置 = 床の上)。
    // 探す回数の半分を超えたら、nearMinDist からも探す。
    // 人工の洞窟では、ふつうの部屋(着く部屋・大部屋・廊下ではない)の、床の高さだけを探す(廊下をふさがないように)
    @Nullable
    private static BlockPos findBoxSpot(ServerLevel cave, int centerX, int centerZ,
                                        double minDist, double maxDist, double nearMinDist, int salt) {
        CaveType type = CaveType.fromDimension(cave.dimension());
        List<ArtificialLayout.Box> rooms = type != null && type.isArtificial()
                ? ArtificialLayout.build(cave.getSeed(), centerX, centerZ) : null;
        RandomSource random = RandomSource.create(cave.getSeed() ^ BlockPos.asLong(centerX, salt, centerZ));
        int minY = cave.getMinBuildHeight() + EDGE_MARGIN;
        int maxY = cave.getMaxBuildHeight() - EDGE_MARGIN;
        for (int i = 0; i < SPOT_TRIES; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double min = i < SPOT_TRIES / 2 ? minDist : nearMinDist;
            double dist = min + random.nextDouble() * (maxDist - min);
            int x = centerX + (int) Math.round(Math.cos(angle) * dist);
            int z = centerZ + (int) Math.round(Math.sin(angle) * dist);
            if (!CaveArea.isInside(x, z) || !CaveArea.isInside(x + 1, z + 1)) {
                continue;
            }
            // 自然の洞窟: ボスと戦う広場の中には置かない
            if (rooms == null && CaveArena.isNear(cave.getSeed(), x, z, ARENA_KEEP_OUT)) {
                continue;
            }
            if (rooms != null) {
                BlockPos floor = new BlockPos(x, ArtificialLayout.FLOOR_Y, z);
                if (inNormalRoom(rooms, x, z) && canPlaceBox(cave, floor)) {
                    return floor.above();
                }
                continue;
            }
            for (int y = maxY; y >= minY; y--) {
                BlockPos floor = new BlockPos(x, y, z);
                if (canPlaceBox(cave, floor)) {
                    return floor.above();
                }
            }
        }
        return null;
    }

    // ボックス(x〜x+1, z〜z+1)と、着く場所(西どなり)が、ふつうの部屋の中に入っているか
    private static boolean inNormalRoom(List<ArtificialLayout.Box> boxes, int x, int z) {
        for (ArtificialLayout.Box b : boxes) {
            if (b.kind() == ArtificialLayout.Kind.ROOM && !ArtificialTheme.isCenterRoom(b)
                    && x - 1 >= b.x1() && x + 1 <= b.x2() && z >= b.z1() && z + 1 <= b.z2()) {
                return true;
            }
        }
        return false;
    }

    // 土のどうくつにだけ、ガーリップを1つ置く(帰りのボックスを初めて作るときに1回だけ = どうくつごとに1つ)。
    // 真ん中から少し離れた床を、ランダムに探す。見つからなければ、ボックスのとなりに置く
    private static void placeFlarlic(ServerLevel cave, int centerX, int centerZ, BlockPos box) {
        if (cave.dimension() != CAVE) {
            return;
        }
        BlockState flarlic = FlarlicBlocks.FLARLIC.get().defaultBlockState();
        RandomSource random = RandomSource.create(cave.getSeed() ^ BlockPos.asLong(centerX, 0, centerZ));
        int minY = cave.getMinBuildHeight() + EDGE_MARGIN;
        int maxY = cave.getMaxBuildHeight() - EDGE_MARGIN;
        for (int i = 0; i < FLARLIC_TRIES; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double dist = FLARLIC_MIN_DIST + random.nextDouble() * (FLARLIC_MAX_DIST - FLARLIC_MIN_DIST);
            int x = centerX + (int) Math.round(Math.cos(angle) * dist);
            int z = centerZ + (int) Math.round(Math.sin(angle) * dist);
            for (int y = maxY; y >= minY; y--) {
                BlockPos pos = new BlockPos(x, y, z);
                if (cave.getBlockState(pos).isAir() && flarlic.canSurvive(cave, pos)
                        && !(cave.getBlockState(pos.below()).getBlock() instanceof ValveBoxBlock)) {
                    cave.setBlockAndUpdate(pos, flarlic);
                    return;
                }
            }
        }
        BlockPos beside = arrivalBeside(cave, box);
        if (cave.getBlockState(beside).isAir() && flarlic.canSurvive(cave, beside)) {
            cave.setBlockAndUpdate(beside, flarlic);
        }
    }

    // 2×2の床が平らで上が空いていて、西どなりにも立てる場所があるか
    private static boolean canPlaceBox(ServerLevel level, BlockPos main) {
        for (ValveBoxPart part : ValveBoxPart.values()) {
            if (!isStandable(level, main.offset(part.dx, 0, part.dz))
                    || !level.getBlockState(main.offset(part.dx, 3, part.dz)).isAir()) {   // ボックスの上にも、立てる空き
                return false;
            }
        }
        return isStandable(level, main.west());
    }

    // この床ブロックの上に、立てるか(床がしっかりしていて、上の2マスが空いている)
    private static boolean isStandable(ServerLevel level, BlockPos floor) {
        return level.getBlockState(floor).isFaceSturdy(level, floor, net.minecraft.core.Direction.UP)
                && !(level.getBlockState(floor).getBlock() instanceof ValveBoxBlock)
                && !level.getBlockState(floor).is(Blocks.MAGMA_BLOCK)   // 溶岩の洞窟: 着いたとたんに、やけどしないように
                && level.getBlockState(floor.above()).isAir()
                && level.getBlockState(floor.above(2)).isAir();
    }

    // ボックスのとなりの、立てる場所(足の位置)。なければ、ふたを閉めて、ボックスの上に立たせる
    private static BlockPos arrivalBeside(ServerLevel level, BlockPos main) {
        int[][] around = {{-1, 0}, {-1, 1}, {2, 0}, {2, 1}, {0, -1}, {1, -1}, {0, 2}, {1, 2}};
        for (int[] d : around) {
            for (int dy : new int[]{0, -1, 1}) {
                BlockPos floor = main.offset(d[0], dy, d[1]);
                if (isStandable(level, floor)) {
                    return floor.above();
                }
            }
        }
        if (level.getBlockState(main).is(ValveBoxes.VALVE_BOX.get())) {
            ValveBoxBlock.setOpen(level, main, false);
        }
        return main.above();
    }
}
