package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.network.NetworkEvent;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

// 係のピクミンの任命・解任(ユーザーの指定)。畑の杭・牧場の杭で自分のピクミンを右クリックしたとき(PikminEntity.mobInteract)。
// 係でなければ、ピクミンから ASSIGN_RANGE 以内のいちばん近い畑(牧場)の係にする。係なら、やめて連れ歩きに戻す。
// まとめて任命・解任(ユーザーの指定: 設定タブのボタン): BulkPacket。
//   +1 / +10 = 連れ歩き中のピクミンを、持ち主に近い順に係にする(持ち主が範囲から BULK_RANGE 以内のときだけ)。
//   全員解除 = その範囲の係を全員やめさせて、連れ歩きに戻す。読みこまれていない係は、Releases の「解除の回」が
//   任命したときより進んでいたら、読みこまれたとき(PikminEntity.tickWorkSite)にやめる
public final class WorkerAssign {

    // ★まとめて任命できるのは、持ち主がその範囲からこの距離(ブロック)以内にいるとき(遠いと、ピクミンが歩いて行けない)
    private static final double BULK_RANGE = 64.0D;
    // ★まとめて任命するとき、連れ歩き中のピクミンを探す広さ(持ち主から、ブロック)
    private static final double FOLLOWER_SEARCH = 48.0D;
    // ★「+10」ボタン1回で任命する数
    public static final int ADD_MANY_COUNT = 10;

    // ★ピクミンから、この距離(ブロック)以内の、いちばん近い畑・牧場の係にする
    private static final double ASSIGN_RANGE = 32.0D;

    private WorkerAssign() {
    }

    public static void toggle(Player player, PikminEntity pikmin, byte kind) {
        boolean farm = kind == PikminEntity.WORK_FARM;
        if (!(pikmin.level() instanceof ServerLevel level)) {
            return;
        }
        if (pikmin.isWorker()) {
            pikmin.releaseWork(true);   // 住人なら、住人のまま(ユーザーの指定)
            player.displayClientMessage(PikminText.msg(pikmin.isResident() ? "worker_released_resident" : "worker_released",
                    PikminText.pikminName(pikmin.getPikminColor())), true);
            level.playSound(null, pikmin.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 0.8F);
            FarmArea.syncTo(player);
            PastureArea.syncTo(player);
            LumberData.syncTo(player);
        HomeBase.syncTo(player);   // 拠点の設定タブの住人・係の数
            return;
        }
        int number = 0;
        long site = 0L;
        double best = ASSIGN_RANGE;
        if (farm) {
            List<FarmArea.Farm> farms = FarmArea.get(level).getFarms(player.getUUID());
            for (int i = 0; i < farms.size(); i++) {
                FarmArea.Farm a = farms.get(i);
                if (!HomeBase.isActive(level, player.getUUID(), a.minX(), a.minZ(), a.maxX(), a.maxZ())) {
                    continue;   // 拠点の外の範囲は止まっているので、係にしない
                }
                double d = a.distanceTo(pikmin.getX(), pikmin.getZ());
                if (d <= best) {
                    best = d;
                    number = i + 1;
                    site = farms.get(i).id();
                }
            }
        } else if (kind == PikminEntity.WORK_LUMBER) {
            List<LumberData.Forest> forests = LumberData.get(level).getForests(player.getUUID());
            for (int i = 0; i < forests.size(); i++) {
                LumberData.Forest a = forests.get(i);
                if (!HomeBase.isActive(level, player.getUUID(), a.minX(), a.minZ(), a.maxX(), a.maxZ())) {
                    continue;   // 拠点の外の範囲は止まっているので、係にしない
                }
                double d = a.distanceTo(pikmin.getX(), pikmin.getZ());
                if (d <= best) {
                    best = d;
                    number = i + 1;
                    site = forests.get(i).id();
                }
            }
        } else {
            List<PastureArea.Pasture> pastures = PastureArea.get(level).getPastures(player.getUUID());
            for (int i = 0; i < pastures.size(); i++) {
                PastureArea.Pasture a = pastures.get(i);
                if (!HomeBase.isActive(level, player.getUUID(), a.minX(), a.minZ(), a.maxX(), a.maxZ())) {
                    continue;   // 拠点の外の範囲は止まっているので、係にしない
                }
                double d = a.distanceTo(pikmin.getX(), pikmin.getZ());
                if (d <= best) {
                    best = d;
                    number = i + 1;
                    site = pastures.get(i).id();
                }
            }
        }
        String name = farm ? "farm" : kind == PikminEntity.WORK_LUMBER ? "lumber" : "pasture";
        if (number == 0) {
            player.displayClientMessage(PikminText.msg("worker_no_" + name, (int) ASSIGN_RANGE), true);
            return;
        }
        pikmin.assignWork(kind, site);
        player.displayClientMessage(PikminText.msg("worker_" + name,
                PikminText.pikminName(pikmin.getPikminColor()), number), true);
        level.playSound(null, pikmin.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.7F, 1.4F);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pikmin.getX(), pikmin.getY() + 0.8D, pikmin.getZ(),
                6, 0.3D, 0.3D, 0.3D, 0.0D);
        FarmArea.syncTo(player);
        PastureArea.syncTo(player);
        LumberData.syncTo(player);
        HomeBase.syncTo(player);   // 拠点の設定タブの住人・係の数
    }

    // ---- まとめて任命・解任 ----

    public enum BulkAction { ADD_ONE, ADD_MANY, RELEASE_ALL, RELEASE_ONE, RELEASE_MANY }

    private static String key(byte kind) {
        return kind == PikminEntity.WORK_FARM ? "farm" : kind == PikminEntity.WORK_LUMBER ? "lumber" : "pasture";
    }

    // 一覧の index 番目の範囲の id と、持ち主からの距離。
    // (id は大きな数なので long のまま。前は double に入れて値がずれ、係にした直後に「範囲がない」で解散していた)
    // box = 範囲の横の四角 {minX, minZ, maxX, maxZ}(倉庫につなげる距離を見るのに使う)
    record Site(long id, double distance, int[] box) {
    }

    @javax.annotation.Nullable
    static Site siteAt(ServerLevel level, Player player, byte kind, int index) {
        UUID id = player.getUUID();
        if (kind == PikminEntity.WORK_FARM) {
            List<FarmArea.Farm> list = FarmArea.get(level).getFarms(id);
            return index < 0 || index >= list.size() ? null
                    : new Site(list.get(index).id(), list.get(index).distanceTo(player.getX(), player.getZ()),
                            new int[]{list.get(index).minX(), list.get(index).minZ(), list.get(index).maxX(), list.get(index).maxZ()});
        }
        if (kind == PikminEntity.WORK_LUMBER) {
            List<LumberData.Forest> list = LumberData.get(level).getForests(id);
            return index < 0 || index >= list.size() ? null
                    : new Site(list.get(index).id(), list.get(index).distanceTo(player.getX(), player.getZ()),
                            new int[]{list.get(index).minX(), list.get(index).minZ(), list.get(index).maxX(), list.get(index).maxZ()});
        }
        List<PastureArea.Pasture> list = PastureArea.get(level).getPastures(id);
        return index < 0 || index >= list.size() ? null
                : new Site(list.get(index).id(), list.get(index).distanceTo(player.getX(), player.getZ()),
                            new int[]{list.get(index).minX(), list.get(index).minZ(), list.get(index).maxX(), list.get(index).maxZ()});
    }

    // 係にできる連れ歩き中のピクミンか
    private static boolean canBulkAssign(PikminEntity p, UUID owner) {
        return p.isAlive() && owner.equals(p.getOwnerUUID()) && p.isFollowing() && !p.isWorker()
                && !p.isThrown() && !p.isDowned() && !p.isLatched() && !p.isPanicking() && !p.isDancing()
                && !p.isShocked() && !p.isPassenger();
    }

    public static void bulk(ServerPlayer player, byte kind, int index, BulkAction action) {
        ServerLevel level = player.serverLevel();
        Site site = siteAt(level, player, kind, index);
        if (site == null) {
            return;
        }
        long siteId = site.id();
        String name = key(kind);
        if (action == BulkAction.RELEASE_ONE || action == BulkAction.RELEASE_MANY) {
            // 係を1匹(−1)・ADD_MANY_COUNT 匹(−10)やめさせる(住人のまま)。
            // 仕事の手が空いている子(運んでいない・木に登っていない)を先に、番号の大きい順
            List<PikminEntity> workers = new ArrayList<>(level.getEntities(EntityTypeTest.forClass(PikminEntity.class),
                    p -> p.isAlive() && player.getUUID().equals(p.getOwnerUUID()) && p.getWorkKind() == kind && p.getWorkSite() == siteId));
            workers.sort(Comparator.<PikminEntity>comparingInt(p -> p.getItemCarrier().isBusy() || p.noPhysics ? 1 : 0)
                    .thenComparing(Comparator.<PikminEntity>comparingInt(p -> p.getId()).reversed()));
            int want = action == BulkAction.RELEASE_MANY ? ADD_MANY_COUNT : 1;
            int done = 0;
            PikminEntity last = null;
            for (PikminEntity p : workers) {
                if (done >= want) {
                    break;
                }
                p.releaseWork(true);   // 住人なら住人のまま
                last = p;
                done++;
            }
            if (last == null) {
                player.displayClientMessage(PikminText.msg("worker_release_one_none"), true);
                return;
            }
            if (done == 1) {
                player.displayClientMessage(PikminText.msg(last.isResident() ? "worker_released_resident" : "worker_released",
                        PikminText.pikminName(last.getPikminColor())), true);
            } else {
                player.displayClientMessage(PikminText.msg("worker_released_many_" + name, index + 1, done), true);
            }
            level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 0.8F);
        } else if (action == BulkAction.RELEASE_ALL) {
            // 読みこまれていない係のために「解除の回」を進めてから、読みこまれている係をやめさせる
            Releases.get(level).bump(player.getUUID(), kind, siteId);
            List<? extends PikminEntity> workers = level.getEntities(EntityTypeTest.forClass(PikminEntity.class),
                    p -> p.isAlive() && player.getUUID().equals(p.getOwnerUUID()) && p.getWorkKind() == kind && p.getWorkSite() == siteId);
            for (PikminEntity p : workers) {
                p.releaseWork(true);
            }
            player.displayClientMessage(PikminText.msg("worker_bulk_released_" + name, index + 1, workers.size()), true);
            level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 0.8F);
        } else {
            if (!HomeBase.isActive(level, player.getUUID(), site.box()[0], site.box()[1], site.box()[2], site.box()[3])) {
                player.displayClientMessage(PikminText.msg("area_stopped"), true);   // 拠点の外の範囲は止まっている
                return;
            }
            int want = action == BulkAction.ADD_MANY ? ADD_MANY_COUNT : 1;
            // まず拠点の住人(係でない)から、範囲に近い順に選ぶ(ユーザーの指定: 係をやめて住人になった子を、また係にしやすく)
            double cx = (site.box()[0] + site.box()[2]) / 2.0D + 0.5D;
            double cz = (site.box()[1] + site.box()[3]) / 2.0D + 0.5D;
            List<PikminEntity> candidates = new ArrayList<>(level.getEntities(EntityTypeTest.forClass(PikminEntity.class),
                    p -> p.isAlive() && player.getUUID().equals(p.getOwnerUUID()) && p.isResident() && !p.isWorker()
                            && !p.isPanicking() && !p.isDancing() && !p.isDowned() && !p.isLatched() && !p.isPassenger()));
            candidates.sort(Comparator.comparingDouble(p -> p.distanceToSqr(cx, p.getY(), cz)));
            // 足りなければ、連れ歩き中のピクミン(持ち主が範囲から BULK_RANGE 以内のときだけ。遠いと歩いて行けない)
            if (candidates.size() < want) {
                if (site.distance() <= BULK_RANGE) {
                    List<PikminEntity> followers = new ArrayList<>(level.getEntitiesOfClass(PikminEntity.class,
                            player.getBoundingBox().inflate(FOLLOWER_SEARCH), p -> canBulkAssign(p, player.getUUID())));
                    followers.sort(Comparator.comparingDouble(p -> p.distanceToSqr(player)));
                    candidates.addAll(followers);
                } else if (candidates.isEmpty()) {
                    player.displayClientMessage(PikminText.msg("worker_bulk_too_far_" + name, index + 1, (int) BULK_RANGE), true);
                    return;
                }
            }
            int done = 0;
            for (PikminEntity p : candidates) {
                if (done >= want) {
                    break;
                }
                p.assignWork(kind, siteId);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, p.getX(), p.getY() + 0.8D, p.getZ(),
                        6, 0.3D, 0.3D, 0.3D, 0.0D);
                done++;
            }
            if (done == 0) {
                player.displayClientMessage(PikminText.msg("worker_bulk_none"), true);
                return;
            }
            player.displayClientMessage(PikminText.msg("worker_bulk_assigned_" + name, index + 1, done), true);
            level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.7F, 1.4F);
        }
        FarmArea.syncTo(player);
        PastureArea.syncTo(player);
        LumberData.syncTo(player);
        HomeBase.syncTo(player);   // 拠点の設定タブの住人・係の数
    }

    // 画面 → サーバー: 設定タブの「係 +1」「係 +10」「全員解除」(kind = PikminEntity.WORK_*、index = 一覧の番号)
    public static class BulkPacket {
        private final byte kind;
        private final int index;
        private final BulkAction action;

        public BulkPacket(byte kind, int index, BulkAction action) {
            this.kind = kind;
            this.index = index;
            this.action = action;
        }

        public static void encode(BulkPacket msg, FriendlyByteBuf buf) {
            buf.writeByte(msg.kind);
            buf.writeVarInt(msg.index);
            buf.writeEnum(msg.action);
        }

        public static BulkPacket decode(FriendlyByteBuf buf) {
            return new BulkPacket(buf.readByte(), buf.readVarInt(), buf.readEnum(BulkAction.class));
        }

        public static void handle(BulkPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player != null && (msg.kind == PikminEntity.WORK_FARM || msg.kind == PikminEntity.WORK_PASTURE
                        || msg.kind == PikminEntity.WORK_LUMBER)) {
                    bulk(player, msg.kind, msg.index, msg.action);
                }
            });
            ctx.get().setPacketHandled(true);
        }
    }

    // 範囲ごとの「解除の回」(全員解除のたびに1ふえる)。係は任命したときの回を覚え(PikminEntity の PikminWorkGen)、
    // 今の回のほうが大きければ、読みこまれたときにやめる。世界ごとの SavedData
    public static class Releases extends SavedData {
        private static final String FILE_NAME = "pikmin_worker_releases";
        private final Map<String, Integer> generations = new HashMap<>();

        public static Releases get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(Releases::load, Releases::new, FILE_NAME);
        }

        private static String id(UUID owner, byte kind, long site) {
            return owner + "|" + kind + "|" + site;
        }

        public int generation(UUID owner, byte kind, long site) {
            return this.generations.getOrDefault(id(owner, kind, site), 0);
        }

        void bump(UUID owner, byte kind, long site) {
            this.generations.merge(id(owner, kind, site), 1, Integer::sum);
            this.setDirty();
        }

        private static Releases load(CompoundTag tag) {
            Releases data = new Releases();
            CompoundTag all = tag.getCompound("Generations");
            for (String k : all.getAllKeys()) {
                data.generations.put(k, all.getInt(k));
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            CompoundTag all = new CompoundTag();
            this.generations.forEach(all::putInt);
            tag.put("Generations", all);
            return tag;
        }
    }
}
