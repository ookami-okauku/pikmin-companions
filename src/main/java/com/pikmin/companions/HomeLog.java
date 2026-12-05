package com.pikmin.companions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

// ふれあい(ユーザーの指定。いっしょに暮らす演出の4つ目):
// ・きのうの成果: 係が運んだもの(畑・牧場・木こり)と、住人のおみやげを、その日のぶん数えておく(世界ごとの SavedData `pikmin_home_log`)。
//   日が変わって(朝 = HomeLifeGoals.MORNING)、持ち主が初めて拠点の中にいるとき、画面の上に「きのうの成果」を出す(ReportPacket → client/YesterdayReportHud)
// ・集まる: 持ち主が拠点の中でログインしたとき・拠点の外から中へ入ったとき、近くの住人が走ってきて、はねて喜ぶ(PikminEntity.startGreet → HomeLifeGoals.GreetGoal)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class HomeLog extends SavedData {

    private static final String FILE_NAME = "pikmin_home_log";
    // 成果の種類(画面の行の順)
    public static final byte CAT_FARM = 0;
    public static final byte CAT_PASTURE = 1;
    public static final byte CAT_LUMBER = 2;
    public static final byte CAT_GIFT = 3;
    public static final int CATEGORIES = 4;
    // ★1行に出すアイテムの数(多い順)
    public static final int ITEMS_PER_ROW = 8;
    // ★1日に住人が持ってくるおみやげの数(持ち主ごと)
    public static final int GIFTS_PER_DAY = 3;
    // ★プレイヤーを調べる間かく(tick)・ログインしてから集まるまで待つ時間(まわりが読みこまれるのを待つ)・
    //   集まったあと、次に集まるまでの時間・集まる住人の距離
    private static final int CHECK_INTERVAL = 10;
    private static final int LOGIN_DELAY_TICKS = 60;
    private static final int GATHER_COOLDOWN_TICKS = 1200;
    private static final double GATHER_RANGE = 40.0D;

    // 持ち主ごとの記録
    private static final class Entry {
        long day = -1L;
        final List<Map<String, Integer>> today = newDay();
        final List<Map<String, Integer>> yesterday = newDay();
        boolean reported = true;
        int giftsToday = 0;
    }

    private final Map<UUID, Entry> entries = new HashMap<>();

    private static List<Map<String, Integer>> newDay() {
        List<Map<String, Integer>> list = new ArrayList<>();
        for (int i = 0; i < CATEGORIES; i++) {
            list.add(new LinkedHashMap<>());
        }
        return list;
    }

    public static HomeLog get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(HomeLog::load, HomeLog::new, FILE_NAME);
    }

    // 何日目か(朝 MORNING で日が変わる。寝て朝になったときに、すぐ変わるように)
    public static long dayOf(ServerLevel level) {
        return Math.floorDiv(level.getDayTime() + (24000L - HomeLifeGoals.MORNING), 24000L);
    }

    // 日が変わっていたら、今日の記録を「きのう」にする(1日より前の記録は捨てる)
    private Entry entry(ServerLevel level, UUID owner) {
        Entry e = this.entries.computeIfAbsent(owner, k -> new Entry());
        long day = dayOf(level);
        if (e.day != day) {
            boolean hadYesterday = e.day == day - 1L;
            for (int i = 0; i < CATEGORIES; i++) {
                e.yesterday.get(i).clear();
                if (hadYesterday) {
                    e.yesterday.get(i).putAll(e.today.get(i));
                }
                e.today.get(i).clear();
            }
            e.day = day;
            e.reported = false;
            e.giftsToday = 0;
            this.setDirty();
        }
        return e;
    }

    public void record(ServerLevel level, UUID owner, byte category, ItemStack stack) {
        if (stack.isEmpty() || category < 0 || category >= CATEGORIES) {
            return;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        this.entry(level, owner).today.get(category).merge(id.toString(), stack.getCount(), Integer::sum);
        this.setDirty();
    }

    // 係が運び終わったもの(ItemCarrier の deliver・deliverToChest から)
    public static void recordDelivery(PikminEntity pikmin, List<ItemStack> carried) {
        if (!(pikmin.level() instanceof ServerLevel level) || pikmin.getOwnerUUID() == null || !pikmin.isWorker()) {
            return;
        }
        byte cat = switch (pikmin.getWorkKind()) {
            case PikminEntity.WORK_FARM -> CAT_FARM;
            case PikminEntity.WORK_PASTURE -> CAT_PASTURE;
            case PikminEntity.WORK_LUMBER -> CAT_LUMBER;
            default -> (byte) -1;
        };
        if (cat < 0) {
            return;
        }
        HomeLog log = get(level);
        for (ItemStack s : carried) {
            log.record(level, pikmin.getOwnerUUID(), cat, s);
        }
    }

    // おみやげを、あと何個持ってきてよいか(今日のぶん)
    public boolean canGift(ServerLevel level, UUID owner) {
        return this.entry(level, owner).giftsToday < GIFTS_PER_DAY;
    }

    public void countGift(ServerLevel level, UUID owner) {
        this.entry(level, owner).giftsToday++;
        this.setDirty();
    }

    // ---- 保存 ----

    private static HomeLog load(CompoundTag tag) {
        HomeLog data = new HomeLog();
        ListTag list = tag.getList("Owners", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag one = list.getCompound(i);
            Entry e = new Entry();
            e.day = one.getLong("Day");
            e.reported = one.getBoolean("Reported");
            e.giftsToday = one.getInt("Gifts");
            readDay(one.getList("Today", Tag.TAG_COMPOUND), e.today);
            readDay(one.getList("Yesterday", Tag.TAG_COMPOUND), e.yesterday);
            data.entries.put(one.getUUID("Owner"), e);
        }
        return data;
    }

    private static void readDay(ListTag cats, List<Map<String, Integer>> into) {
        for (int c = 0; c < cats.size() && c < CATEGORIES; c++) {
            CompoundTag m = cats.getCompound(c);
            for (String k : m.getAllKeys()) {
                into.get(c).put(k, m.getInt(k));
            }
        }
    }

    private static ListTag writeDay(List<Map<String, Integer>> day) {
        ListTag cats = new ListTag();
        for (Map<String, Integer> m : day) {
            CompoundTag t = new CompoundTag();
            m.forEach(t::putInt);
            cats.add(t);
        }
        return cats;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Entry> me : this.entries.entrySet()) {
            Entry e = me.getValue();
            CompoundTag one = new CompoundTag();
            one.putUUID("Owner", me.getKey());
            one.putLong("Day", e.day);
            one.putBoolean("Reported", e.reported);
            one.putInt("Gifts", e.giftsToday);
            one.put("Today", writeDay(e.today));
            one.put("Yesterday", writeDay(e.yesterday));
            list.add(one);
        }
        tag.put("Owners", list);
        return tag;
    }

    // ---- 持ち主が拠点にいるか(集まる・きのうの成果) ----

    private static final Map<UUID, Boolean> WAS_INSIDE = new HashMap<>();
    private static final Map<UUID, Long> LOGIN_AT = new HashMap<>();
    private static final Map<UUID, Long> LAST_GATHER = new HashMap<>();

    // ベテラン: 敵に攻撃したピクミン(投げ当て・殴る・くっつき)を覚えておき、敵が倒れたら、攻撃に加わった子みんなに倒した数を足す
    // (ユーザーの指定: 連れ歩きで大勢で戦うと、とどめを刺した1匹にしかつかなかった)
    private static final Map<net.minecraft.world.entity.LivingEntity, java.util.Set<Integer>> ATTACKERS = new java.util.WeakHashMap<>();

    @SubscribeEvent
    public static void onHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (!event.getEntity().level().isClientSide() && event.getSource().getEntity() instanceof PikminEntity p
                && event.getEntity() instanceof net.minecraft.world.entity.monster.Enemy) {
            ATTACKERS.computeIfAbsent(event.getEntity(), k -> new java.util.HashSet<>()).add(p.getId());
        }
    }

    @SubscribeEvent
    public static void onDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        net.minecraft.world.entity.LivingEntity dead = event.getEntity();
        if (dead.level().isClientSide() || !(dead instanceof net.minecraft.world.entity.monster.Enemy)) {
            return;
        }
        java.util.Set<Integer> ids = ATTACKERS.remove(dead);
        java.util.Set<Integer> credited = new java.util.HashSet<>();
        if (event.getSource().getEntity() instanceof PikminEntity killer) {
            killer.addVeteranKill();
            killer.onSquadKill();   // 連れ歩きで倒すと、なつき度が少しずつ上がる(ユーザーの指定)
            credited.add(killer.getId());
        }
        if (ids != null) {
            for (int id : ids) {
                if (credited.add(id) && dead.level().getEntity(id) instanceof PikminEntity p && p.isAlive()) {
                    p.addVeteranKill();
                    p.onSquadKill();
                }
            }
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        UUID id = event.getEntity().getUUID();
        WAS_INSIDE.remove(id);   // ログインした場所が拠点の中なら、「入ってきた」として集まる
        LOGIN_AT.put(id, -1L);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        WAS_INSIDE.remove(id);
        LOGIN_AT.remove(id);
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        WAS_INSIDE.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || player.tickCount % CHECK_INTERVAL != 0 || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        UUID id = player.getUUID();
        long now = level.getGameTime();
        // ログインしてすぐは、まわりが読みこまれるのを待つ
        Long login = LOGIN_AT.get(id);
        if (login != null) {
            if (login < 0L) {
                LOGIN_AT.put(id, now);
                return;
            }
            if (now - login < LOGIN_DELAY_TICKS) {
                return;
            }
            LOGIN_AT.remove(id);
        }
        HomeBase.Base base = HomeBase.get(level).getBase(id);
        boolean inside = base != null && base.isInside(player.getX(), player.getY(), player.getZ(), 0.0D);
        boolean was = WAS_INSIDE.getOrDefault(id, false);
        WAS_INSIDE.put(id, inside);
        if (!inside) {
            return;
        }
        // 入ってきた(ログインした): 近くの住人が集まる
        if (!was && !HomeLifeGoals.isRestTime(level) && now - LAST_GATHER.getOrDefault(id, -GATHER_COOLDOWN_TICKS * 2L) >= GATHER_COOLDOWN_TICKS) {
            LAST_GATHER.put(id, now);
            for (PikminEntity p : level.getEntitiesOfClass(PikminEntity.class, player.getBoundingBox().inflate(GATHER_RANGE),
                    p -> id.equals(p.getOwnerUUID()) && HomeLifeGoals.isIdleResident(p))) {
                p.startGreet(PikminEntity.GREET_GATHER, player);
            }
        }
        // きのうの成果(その日に1回)
        HomeLog log = get(level);
        Entry e = log.entry(level, id);
        if (!e.reported) {
            e.reported = true;
            log.setDirty();
            ReportPacket packet = ReportPacket.of(e.yesterday);
            if (!packet.isEmpty()) {
                PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
            }
        }
    }

    // ---- サーバー → 画面: きのうの成果 ----
    public static class ReportPacket {
        // 種類ごとの (アイテム, 数)。数の多い順、ITEMS_PER_ROW まで
        public final List<List<ItemStack>> rows;
        public final List<List<Integer>> counts;

        public ReportPacket(List<List<ItemStack>> rows, List<List<Integer>> counts) {
            this.rows = rows;
            this.counts = counts;
        }

        static ReportPacket of(List<Map<String, Integer>> day) {
            List<List<ItemStack>> rows = new ArrayList<>();
            List<List<Integer>> counts = new ArrayList<>();
            for (Map<String, Integer> m : day) {
                List<Map.Entry<String, Integer>> sorted = new ArrayList<>(m.entrySet());
                sorted.sort((a, b) -> b.getValue() - a.getValue());
                List<ItemStack> items = new ArrayList<>();
                List<Integer> nums = new ArrayList<>();
                for (Map.Entry<String, Integer> en : sorted) {
                    if (items.size() >= ITEMS_PER_ROW) {
                        break;
                    }
                    ResourceLocation rl = ResourceLocation.tryParse(en.getKey());
                    Item item = rl == null ? null : BuiltInRegistries.ITEM.get(rl);
                    if (item != null && item != net.minecraft.world.item.Items.AIR) {
                        items.add(new ItemStack(item));
                        nums.add(en.getValue());
                    }
                }
                rows.add(items);
                counts.add(nums);
            }
            return new ReportPacket(rows, counts);
        }

        public boolean isEmpty() {
            return this.rows.stream().allMatch(List::isEmpty);
        }

        public static void encode(ReportPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.rows.size());
            for (int r = 0; r < msg.rows.size(); r++) {
                List<ItemStack> items = msg.rows.get(r);
                buf.writeVarInt(items.size());
                for (int i = 0; i < items.size(); i++) {
                    buf.writeItem(items.get(i));
                    buf.writeVarInt(msg.counts.get(r).get(i));
                }
            }
        }

        public static ReportPacket decode(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            List<List<ItemStack>> rows = new ArrayList<>();
            List<List<Integer>> counts = new ArrayList<>();
            for (int r = 0; r < n; r++) {
                int m = buf.readVarInt();
                List<ItemStack> items = new ArrayList<>();
                List<Integer> nums = new ArrayList<>();
                for (int i = 0; i < m; i++) {
                    items.add(buf.readItem());
                    nums.add(buf.readVarInt());
                }
                rows.add(items);
                counts.add(nums);
            }
            return new ReportPacket(rows, counts);
        }

        public static void handle(ReportPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> com.pikmin.companions.client.YesterdayReportHud.show(msg));
            ctx.get().setPacketHandled(true);
        }
    }

    @Nullable
    public static ServerLevel levelOf(PikminEntity p) {
        return p.level() instanceof ServerLevel l ? l : null;
    }
}
