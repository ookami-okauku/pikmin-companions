package com.pikmin.companions;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;


import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 整地の範囲(ユーザーの指定: 整地の杭で範囲を決めると、範囲の中に解散させたピクミンがブロックを壊して運ぶ)。
// ・範囲はプレイヤーごとに MAX_AREAS 個まで予約できる(ユーザーの指定)。いちばん前が作業中で、終わると次へ。
//   世界ごとの SavedData "pikmin_leveling" に保存する。整地の設定タブ(client/LevelingScreen)で一覧・削除・順番・高さを変える
// ・壊すのは、杭を刺した地面(2本のうち低いほう)より上の、範囲ごとの高さ(height)までのブロック
// ・壊せるのはタグのブロックだけ(土 `leveling_soil`・石 `leveling_stone`・草や葉 `leveling_plant`)。
//   プレイヤーが置いたブロック(PlacedBlocks)・中身のあるブロック(チェストなど)は壊さない
// ・壊れかけの具合(ヒビ)は保存しない
// ・壊れて出たアイテムは、その場に置いておく(ユーザーの指定: 整地が終わってから、まとめて持ってくる)。
//   アイテムに持ち主のしるし `HELD_KEY` をつけ、その人の範囲があるうちはピクミンが拾わない(isHeldDrop)。
//   範囲がなくなる(整地が終わった・杭で消した)と、ふつうのアイテム拾いで持ち主に運ぶ
// ・届け先はチェストにもできる(ユーザーの指定。プレイヤーごと・世界ごとに保存。範囲を消しても残る)。
//   チェストにするとき、整地で出たアイテムはチェストへ運ぶ(ItemCarrier)。中身を入れられるブロックなら何でもよい(たる・ホッパーなど)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class LevelingArea extends SavedData {

    private static final String FILE_NAME = "pikmin_leveling";

    // ★範囲の大きさの上限(横・奥行き、ブロック)。プレイヤーごとに設定タブで変えられる(はばと1回で変わる数)
    public static final int DEFAULT_MAX_SIZE = 32;
    public static final int MIN_MAX_SIZE = 16;
    public static final int MAX_MAX_SIZE = 64;
    public static final int MAX_SIZE_STEP = 8;
    // ★杭を刺した地面から、この高さまでを壊す(ブロック)。範囲ごとに設定タブで変えられる
    public static final int DEFAULT_HEIGHT = 8;
    public static final int MIN_HEIGHT = 1;
    public static final int MAX_HEIGHT = 16;
    // ★1人が予約できる範囲の数
    public static final int MAX_AREAS = 8;

    // ---- ★壊す速さ ----
    // 壊すのに必要な量 = ブロックのかたさ × これ(土0.5 → 80、石1.5 → 240、深層岩3 → 480)。草・葉(かたさ0)は MIN_WORK
    // (ユーザーの指定: 大勢でやらないと遅いくらい。前は4 と 1 → 16 と 2 → 10匹で前の1匹くらいの速さに、10倍の 160 と 20)
    private static final float WORK_PER_HARDNESS = 160.0F;
    private static final float MIN_WORK = 20.0F;
    // 土・草・葉: 1回たたくと進む量。黄ピクミンがいちばん速い(ユーザーの指定)
    private static final float SOIL_POWER = 1.0F;
    private static final float SOIL_POWER_YELLOW = 2.0F;
    // 石: 1回たたくと進む量 = 攻撃力 × これ(ユーザーの指定: 攻撃力の順に速い。赤・紫1.5 → 黄・青・岩など1.0 → 羽0.5 → 白・氷0.3。育つと攻撃力といっしょに上がる)
    private static final float STONE_POWER_PER_ATTACK = 1.0F;
    // この時間(tick)だれもたたかないと、壊れかけは元に戻る(200 = 10秒)
    private static final int PROGRESS_RESET_TICKS = 200;
    // ★壊せるブロックがなくなって、この時間(tick)だれも壊さなければ、整地はおしまい(100 = 5秒)
    private static final int FINISH_IDLE_TICKS = 100;
    // ★ピクミンがこの回数たどり着けなかったブロックは「届かない」として、整地が終わったかの判定からはずす
    private static final int UNREACHABLE_COUNT = 3;
    // ★たどり着けなかった回数は、この時間(tick)たつと忘れる(6000 = 5分)
    private static final int UNREACHABLE_FORGET_TICKS = 6000;
    // 整地で出たアイテムにつける、持ち主のしるしと、どの範囲で出たか(範囲の番号 id)
    public static final String HELD_KEY = "PikminLevelingOwner";
    public static final String HELD_AREA_KEY = "PikminLevelingArea";

    // 範囲の枠・届け先のチェストは、画面側で描く(client/LevelingAreaRenderer)

    // 壊せるブロックの種類(タグ)
    public static final TagKey<Block> SOIL = BlockTags.create(new ResourceLocation(PikminCompanionsMod.MODID, "leveling_soil"));
    public static final TagKey<Block> STONE = BlockTags.create(new ResourceLocation(PikminCompanionsMod.MODID, "leveling_stone"));
    public static final TagKey<Block> PLANT = BlockTags.create(new ResourceLocation(PikminCompanionsMod.MODID, "leveling_plant"));
    // WATER・LAVA = 水・溶岩の水源(ユーザーの指定「試しに」: 水は青ピクミン、溶岩は赤ピクミンだけが消す。削る・掘り下げのとき)
    // (原木 LOG と、整地の木こりは、ユーザーの指定でなくした。木こりは別の機能 LumberGoal)
    public enum Kind { NONE, SOIL, STONE, PLANT, WATER, LAVA }

    // ★水・溶岩の水源を消すのに、たたく回数(1回で消える)
    private static final float FLUID_WORK = 1.0F;

    // 範囲のモード(ユーザーの指定。設定タブで切りかえ)
    // CUT = 削る: 杭の地面より上を、高さ height まで壊す
    // DIG = 掘り下げ: 杭の地面(その段もふくむ)から下へ、深さ height 段を壊す。
    //       ピクミンが穴から出られるように、ふちにそって1段ずつ下がる坂を残す(keepsRamp)
    // FILL = 埋め立て: 杭の地面より低いくぼみ・穴を、深さ height 段ぶん、下から埋める(LevelingFillGoal)。
    //       届け先のチェストを決めているときだけ。チェストの埋め立て用のブロック(タグ fill_materials)を使う
    public enum Mode { CUT, DIG, FILL }

    // 埋め立てに使えるアイテム(大事なブロックを使ってしまわないように、決めたものだけ)
    public static final TagKey<net.minecraft.world.item.Item> FILL_MATERIALS = net.minecraft.tags.ItemTags.create(
            new ResourceLocation(PikminCompanionsMod.MODID, "fill_materials"));
    // ★埋め立てのお知らせ(チェストがない・ブロックがない)は、この間かく(tick)に1回まで
    private static final int WARN_INTERVAL = 200;

    // 範囲(番号・角の x・z・杭を刺した地面の高さ・高さ(掘り下げでは深さ)・モード)。
    // 番号は、整地で出たアイテムがどの範囲のものか見分けるのに使う
    public record Area(long id, int minX, int minZ, int maxX, int maxZ, int baseY, int height, Mode mode) {
        public boolean contains(BlockPos pos) {
            return pos.getX() >= minX && pos.getX() <= maxX && pos.getZ() >= minZ && pos.getZ() <= maxZ
                    && pos.getY() >= yMin() && pos.getY() <= yMax() && !keepsRamp(pos);
        }

        // 壊す高さのはば(いちばん下・いちばん上の段)
        public int yMin() {
            return mode == Mode.CUT ? baseY + 1 : baseY - height + 1;
        }

        public int yMax() {
            return mode == Mode.CUT ? baseY + height : baseY;
        }

        // 掘り下げで残す坂: ふちを (minX,minZ) から時計回りにたどった k 番目のマスは、上から k+1 段だけ掘る
        // (k = 0 は1段、k = height-1 で穴の底と同じ高さ)。1段ずつなので、ピクミンが歩いて上り下りできる
        public boolean keepsRamp(BlockPos pos) {
            if (mode != Mode.DIG) {
                return false;
            }
            int k = rimIndex(pos.getX(), pos.getZ());
            return k >= 0 && k < height && pos.getY() < baseY - k;
        }

        // ふちのマスの順番(ふちでなければ -1)
        private int rimIndex(int x, int z) {
            int sx = maxX - minX;
            int sz = maxZ - minZ;
            if (z == minZ) {
                return x - minX;
            }
            if (x == maxX) {
                return sx + (z - minZ);
            }
            if (z == maxZ) {
                return sx + sz + (maxX - x);
            }
            if (x == minX) {
                return 2 * sx + sz + (maxZ - z);
            }
            return -1;
        }

        public Area withHeight(int newHeight) {
            return new Area(id, minX, minZ, maxX, maxZ, baseY, newHeight, mode);
        }

        public Area withMode(Mode newMode) {
            return new Area(id, minX, minZ, maxX, maxZ, baseY, height, newMode);
        }

        public BlockPos center() {
            return new BlockPos((minX + maxX) / 2, baseY + 1, (minZ + maxZ) / 2);
        }

        public int sizeX() {
            return maxX - minX + 1;
        }

        public int sizeZ() {
            return maxZ - minZ + 1;
        }

        // 範囲のまわり(横に margin、上下にも少し)にいるか
        public boolean isNear(double x, double y, double z, double margin) {
            return x >= minX - margin && x <= maxX + 1 + margin && z >= minZ - margin && z <= maxZ + 1 + margin
                    && y >= yMin() - margin && y <= yMax() + 1 + margin;
        }
    }

    // ★回収役の人数(プレイヤーごと。保存する。ユーザーの指定: 整地の途中でも、落ちたアイテムを届け先へ運ぶ役)
    public static final int MAX_COLLECTORS = 30;
    private final Map<UUID, Integer> collectors = new HashMap<>();

    // 予約した範囲(いちばん前が作業中)
    private final Map<UUID, java.util.List<Area>> areas = new HashMap<>();
    // 範囲の大きさの上限(プレイヤーごと。保存する)
    private final Map<UUID, Integer> maxSizes = new HashMap<>();
    // 埋め立てに使うブロック(プレイヤーごと。保存する。なければ「自動」= FILL_MATERIALS のどれでも)
    private final Map<UUID, ResourceLocation> fillBlocks = new HashMap<>();
    // 新しい範囲の高さ(プレイヤーごと。保存する。ユーザーの指定: デフォルトの高さを決められる)
    private final Map<UUID, Integer> defaultHeights = new HashMap<>();
    // 進み具合のバー: 範囲の番号 → 作業中になったときの、残りの数(保存する)
    private final Map<Long, Integer> totals = new HashMap<>();
    // 1本目の杭(保存しない)
    private final Map<UUID, BlockPos> firstStakes = new HashMap<>();
    // 壊れかけ(保存しない): 場所 → [たまった量, 最後にたたいた時刻]
    private final Map<Long, float[]> progress = new HashMap<>();
    // 最後にブロックを壊した時刻(保存しない。整地が終わったかを見る)
    private final Map<UUID, Long> lastDug = new HashMap<>();
    // 埋め立てのお知らせをした時刻(保存しない)
    private final Map<UUID, Long> lastWarn = new HashMap<>();
    // たどり着けなかった回数(保存しない): 場所 → [回数, 最後の時刻]
    private final Map<Long, long[]> unreachable = new HashMap<>();
    // 届け先のチェスト(保存する)と、チェストへ届けるか(false = 持ち主へ)
    private final Map<UUID, BlockPos> chests = new HashMap<>();
    private final Map<UUID, Boolean> toChest = new HashMap<>();

    public static LevelingArea get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(LevelingArea::load, LevelingArea::new, FILE_NAME);
    }

    // そのピクミンが、その範囲の整地(削る・掘り下げ・埋め立て)を手伝えるか(役目だけ見る)。
    // 係は手伝わない。係でない住人は、範囲全体が持ち主の拠点の中にあるときだけ手伝う(ユーザーの指定)。夕方・夜は休む
    public static boolean canHelp(PikminEntity pikmin, ServerLevel level, UUID owner, Area area) {
        if (pikmin.isWorker()) {
            return false;
        }
        if (pikmin.isResident()) {
            return !pikmin.isRestTime()
                    && HomeBase.isActive(level, owner, area.minX(), area.minZ(), area.maxX(), area.maxZ());
        }
        return true;
    }

    private static LevelingArea load(CompoundTag tag) {
        LevelingArea data = new LevelingArea();
        ListTag list = tag.getList("Areas", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag one = list.getCompound(i);
            // 前のセーブ(1人1つ・番号と高さなし)も読めるように
            long id = one.contains("Id") ? one.getLong("Id") : (long) i + 1L;
            int height = one.contains("Height") ? one.getInt("Height") : DEFAULT_HEIGHT;
            Mode mode = one.getInt("Mode") >= 0 && one.getInt("Mode") < Mode.values().length
                    ? Mode.values()[one.getInt("Mode")] : Mode.CUT;
            data.areas.computeIfAbsent(one.getUUID("Owner"), k -> new java.util.ArrayList<>())
                    .add(new Area(id, one.getInt("MinX"), one.getInt("MinZ"),
                            one.getInt("MaxX"), one.getInt("MaxZ"), one.getInt("BaseY"), height, mode));
        }
        ListTag sizes = tag.getList("MaxSizes", Tag.TAG_COMPOUND);
        for (int i = 0; i < sizes.size(); i++) {
            CompoundTag one = sizes.getCompound(i);
            data.maxSizes.put(one.getUUID("Owner"), one.getInt("Size"));
        }
        CompoundTag collectorTag = tag.getCompound("Collectors");
        for (String k : collectorTag.getAllKeys()) {
            data.collectors.put(UUID.fromString(k), collectorTag.getInt(k));
        }
        ListTag heights = tag.getList("DefaultHeights", Tag.TAG_COMPOUND);
        for (int i = 0; i < heights.size(); i++) {
            CompoundTag one = heights.getCompound(i);
            data.defaultHeights.put(one.getUUID("Owner"), one.getInt("Height"));
        }
        ListTag totals = tag.getList("Totals", Tag.TAG_COMPOUND);
        for (int i = 0; i < totals.size(); i++) {
            CompoundTag one = totals.getCompound(i);
            data.totals.put(one.getLong("Id"), one.getInt("Total"));
        }
        ListTag fills = tag.getList("FillBlocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < fills.size(); i++) {
            CompoundTag one = fills.getCompound(i);
            ResourceLocation item = ResourceLocation.tryParse(one.getString("Item"));
            if (item != null) {
                data.fillBlocks.put(one.getUUID("Owner"), item);
            }
        }
        ListTag chests = tag.getList("Chests", Tag.TAG_COMPOUND);
        for (int i = 0; i < chests.size(); i++) {
            CompoundTag one = chests.getCompound(i);
            UUID owner = one.getUUID("Owner");
            data.chests.put(owner, BlockPos.of(one.getLong("Pos")));
            data.toChest.put(owner, one.getBoolean("ToChest"));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, java.util.List<Area>> e : this.areas.entrySet()) {
            for (Area a : e.getValue()) {   // 順番どおりに書く(読むときも同じ順)
                CompoundTag one = new CompoundTag();
                one.putUUID("Owner", e.getKey());
                one.putLong("Id", a.id());
                one.putInt("MinX", a.minX());
                one.putInt("MinZ", a.minZ());
                one.putInt("MaxX", a.maxX());
                one.putInt("MaxZ", a.maxZ());
                one.putInt("BaseY", a.baseY());
                one.putInt("Height", a.height());
                one.putInt("Mode", a.mode().ordinal());
                list.add(one);
            }
        }
        tag.put("Areas", list);
        ListTag sizes = new ListTag();
        for (Map.Entry<UUID, Integer> e : this.maxSizes.entrySet()) {
            CompoundTag one = new CompoundTag();
            one.putUUID("Owner", e.getKey());
            one.putInt("Size", e.getValue());
            sizes.add(one);
        }
        tag.put("MaxSizes", sizes);
        ListTag fills = new ListTag();
        for (Map.Entry<UUID, ResourceLocation> e : this.fillBlocks.entrySet()) {
            CompoundTag one = new CompoundTag();
            one.putUUID("Owner", e.getKey());
            one.putString("Item", e.getValue().toString());
            fills.add(one);
        }
        tag.put("FillBlocks", fills);
        ListTag heightList = new ListTag();
        for (Map.Entry<UUID, Integer> e : this.defaultHeights.entrySet()) {
            CompoundTag one = new CompoundTag();
            one.putUUID("Owner", e.getKey());
            one.putInt("Height", e.getValue());
            heightList.add(one);
        }
        tag.put("DefaultHeights", heightList);
        CompoundTag collectorTag = new CompoundTag();
        this.collectors.forEach((k, v) -> collectorTag.putInt(k.toString(), v));
        tag.put("Collectors", collectorTag);
        ListTag totalList = new ListTag();
        for (Map.Entry<Long, Integer> e : this.totals.entrySet()) {
            CompoundTag one = new CompoundTag();
            one.putLong("Id", e.getKey());
            one.putInt("Total", e.getValue());
            totalList.add(one);
        }
        tag.put("Totals", totalList);
        ListTag chests = new ListTag();
        for (Map.Entry<UUID, BlockPos> e : this.chests.entrySet()) {
            CompoundTag one = new CompoundTag();
            one.putUUID("Owner", e.getKey());
            one.putLong("Pos", e.getValue().asLong());
            one.putBoolean("ToChest", this.toChest.getOrDefault(e.getKey(), false));
            chests.add(one);
        }
        tag.put("Chests", chests);
        return tag;
    }

    // ---- 範囲 ----

    // 作業中の範囲(予約のいちばん前)。なければ null
    @Nullable
    public Area getArea(UUID owner) {
        java.util.List<Area> list = this.areas.get(owner);
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    // 予約した範囲の全部(いちばん前が作業中)
    public java.util.List<Area> getAreas(UUID owner) {
        java.util.List<Area> list = this.areas.get(owner);
        return list == null ? java.util.List.of() : java.util.Collections.unmodifiableList(list);
    }

    @Nullable
    public BlockPos getFirstStake(UUID owner) {
        return this.firstStakes.get(owner);
    }

    public void setFirstStake(UUID owner, BlockPos pos) {
        this.firstStakes.put(owner, pos.immutable());
    }

    // 範囲を予約する(いちばん後ろに足す)。いっぱいなら false
    public boolean addArea(UUID owner, Area area) {
        java.util.List<Area> list = this.areas.computeIfAbsent(owner, k -> new java.util.ArrayList<>());
        if (list.size() >= MAX_AREAS) {
            return false;
        }
        this.firstStakes.remove(owner);
        if (list.isEmpty()) {
            this.lastDug.remove(owner);
        }
        list.add(area);
        this.setDirty();
        return true;
    }

    // 予約の index 番目を消す(0 = 作業中)。消したら true
    public boolean removeArea(UUID owner, int index) {
        java.util.List<Area> list = this.areas.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return false;
        }
        Area removed = list.remove(index);
        this.totals.remove(removed.id());
        if (index == 0) {
            this.lastDug.remove(owner);   // 作業中が変わった: 終わったかを数え直す
        }
        if (list.isEmpty()) {
            this.areas.remove(owner);
        }
        this.setDirty();
        return true;
    }

    // 予約の index 番目を、いちばん前(作業中)にする
    public void moveToFront(UUID owner, int index) {
        java.util.List<Area> list = this.areas.get(owner);
        if (list == null || index <= 0 || index >= list.size()) {
            return;
        }
        list.add(0, list.remove(index));
        this.lastDug.remove(owner);
        this.setDirty();
    }

    // 予約の index 番目の高さを変える(MIN_HEIGHT〜MAX_HEIGHT)
    public void changeHeight(UUID owner, int index, int delta) {
        java.util.List<Area> list = this.areas.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        Area a = list.get(index);
        int h = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, a.height() + delta));
        if (h != a.height()) {
            list.set(index, a.withHeight(h));
            this.setDirty();
        }
    }

    // 予約の index 番目のモードを次へ(削る → 掘り下げ → 埋め立て → 削る)
    public void cycleMode(UUID owner, int index) {
        java.util.List<Area> list = this.areas.get(owner);
        if (list == null || index < 0 || index >= list.size()) {
            return;
        }
        Area a = list.get(index);
        list.set(index, a.withMode(Mode.values()[(a.mode().ordinal() + 1) % Mode.values().length]));
        if (index == 0) {
            this.lastDug.remove(owner);
        }
        this.setDirty();
    }

    // 1本目の杭を取り消す。取り消したら true
    public boolean cancelFirstStake(UUID owner) {
        return this.firstStakes.remove(owner) != null;
    }

    // 範囲の大きさの上限(プレイヤーごと)
    // ---- 埋め立てに使うブロック(ユーザーの指定: 決まった一覧から1つ選ぶ) ----

    // 選べるブロック(タグ fill_materials の順)
    public static java.util.List<net.minecraft.world.item.Item> fillChoices() {
        java.util.List<net.minecraft.world.item.Item> list = new java.util.ArrayList<>();
        for (net.minecraft.core.Holder<net.minecraft.world.item.Item> h
                : net.minecraft.core.registries.BuiltInRegistries.ITEM.getTagOrEmpty(FILL_MATERIALS)) {
            list.add(h.value());
        }
        return list;
    }

    // 選んでいるブロック(自動なら null)
    @Nullable
    public net.minecraft.world.item.Item getFillBlock(UUID owner) {
        ResourceLocation id = this.fillBlocks.get(owner);
        return id == null ? null : net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(id);
    }

    // 次のブロックへ(自動 → 一覧の1つ目 → … → 最後 → 自動)
    public void cycleFillBlock(UUID owner) {
        java.util.List<net.minecraft.world.item.Item> choices = fillChoices();
        net.minecraft.world.item.Item now = this.getFillBlock(owner);
        int index = now == null ? -1 : choices.indexOf(now);
        int next = index + 1;
        if (next >= choices.size()) {
            this.fillBlocks.remove(owner);
        } else {
            this.fillBlocks.put(owner, net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(choices.get(next)));
        }
        this.setDirty();
    }

    // 埋め立てに使ってよいアイテムか(一覧のブロックで、選んでいれば、そのブロックだけ)
    public boolean isFillMaterial(UUID owner, ItemStack stack) {
        if (stack.isEmpty() || !stack.is(FILL_MATERIALS) || !(stack.getItem() instanceof net.minecraft.world.item.BlockItem)) {
            return false;
        }
        net.minecraft.world.item.Item chosen = this.getFillBlock(owner);
        return chosen == null || stack.is(chosen);
    }

    // 回収役の人数(0 = 回収役なし。今までどおり、整地が終わってからみんなで運ぶ)
    public int getCollectors(UUID owner) {
        return this.collectors.getOrDefault(owner, 0);
    }

    public void changeCollectors(UUID owner, int delta) {
        this.collectors.put(owner, Math.max(0, Math.min(MAX_COLLECTORS, this.getCollectors(owner) + delta)));
        this.setDirty();
    }

    // 新しい範囲の高さ(杭で範囲を作るときに使う)
    public int getDefaultHeight(UUID owner) {
        return this.defaultHeights.getOrDefault(owner, DEFAULT_HEIGHT);
    }

    public void changeDefaultHeight(UUID owner, int delta) {
        int h = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, this.getDefaultHeight(owner) + delta));
        this.defaultHeights.put(owner, h);
        this.setDirty();
    }

    public int getMaxSize(UUID owner) {
        return this.maxSizes.getOrDefault(owner, DEFAULT_MAX_SIZE);
    }

    public void changeMaxSize(UUID owner, int delta) {
        int size = Math.max(MIN_MAX_SIZE, Math.min(MAX_MAX_SIZE, this.getMaxSize(owner) + delta));
        this.maxSizes.put(owner, size);
        this.setDirty();
    }

    // ---- 届け先 ----

    // 中身を入れられるブロックか(チェスト・たる・ホッパー・ほかの MOD の入れ物も)
    public static boolean isContainer(ServerLevel level, BlockPos pos) {
        net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(pos);
        return be != null && be.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER, null).isPresent();
    }

    // 届け先のチェストを決める(チェストへ届けるようにする)
    public void setChest(UUID owner, BlockPos pos) {
        this.chests.put(owner, pos.immutable());
        this.toChest.put(owner, true);
        this.setDirty();
    }

    @Nullable
    public BlockPos getChest(UUID owner) {
        return this.chests.get(owner);
    }

    public boolean isChestMode(UUID owner) {
        return this.chests.containsKey(owner) && this.toChest.getOrDefault(owner, false);
    }

    // 届け先を 持ち主 ↔ チェスト で切りかえる(チェストを決めていなければ、何もしない)。切りかえたあと、チェストなら true
    public boolean toggleMode(UUID owner) {
        boolean chest = !this.isChestMode(owner);
        this.toChest.put(owner, chest);
        this.setDirty();
        return chest;
    }

    // 整地で出たアイテムの届け先のチェスト(チェストへ届けない・チェストがなくなったときは null = 持ち主へ)
    @Nullable
    public BlockPos deliveryChest(ServerLevel level, UUID owner) {
        if (!this.isChestMode(owner)) {
            return null;
        }
        BlockPos pos = this.chests.get(owner);
        return pos != null && level.isLoaded(pos) && isContainer(level, pos) ? pos : null;
    }

    // ---- 埋め立て ----

    // 埋め立てに使うチェスト(届け先のチェスト。持ち主へ届ける設定でも、決めてあれば使う)。なければ null
    @Nullable
    public BlockPos fillChest(ServerLevel level, UUID owner) {
        BlockPos pos = this.chests.get(owner);
        return pos != null && level.isLoaded(pos) && isContainer(level, pos) ? pos : null;
    }

    // 作業した(ブロックを置いた)ことを覚える(整地が終わったかの判定に使う)
    public void markWork(UUID owner, long now) {
        this.lastDug.put(owner, now);
    }

    // 埋め立てのお知らせ(WARN_INTERVAL に1回まで)
    public void warn(ServerLevel level, @Nullable Player owner, String key) {
        if (owner == null) {
            return;
        }
        long now = level.getGameTime();
        Long last = this.lastWarn.get(owner.getUUID());
        if (last != null && now - last < WARN_INTERVAL) {
            return;
        }
        this.lastWarn.put(owner.getUUID(), now);
        net.minecraft.world.item.Item chosen = this.getFillBlock(owner.getUUID());
        // 埋め立てのブロックを選んでいて、それがないとき: 「チェストに〇〇がない」
        if (key.equals("leveling_fill_no_material") && chosen != null) {
            owner.displayClientMessage(PikminText.msg("leveling_fill_no_material_item", chosen.getDescription()), true);
            return;
        }
        owner.displayClientMessage(PikminText.msg(key), true);
    }

    // ---- 整地で出たアイテム ----

    // 壊して出たアイテムを、その場に置く(持ち主と範囲のしるしをつけて、消えないようにする)
    public void dropHeld(ServerLevel level, BlockPos pos, java.util.List<ItemStack> drops, @Nullable UUID owner,
            @Nullable Area area) {
        for (ItemStack drop : drops) {
            if (drop.isEmpty()) {
                continue;
            }
            net.minecraft.world.entity.item.ItemEntity item = new net.minecraft.world.entity.item.ItemEntity(level,
                    pos.getX() + 0.5D, pos.getY() + 0.25D, pos.getZ() + 0.5D, drop.copy());
            item.setDefaultPickUpDelay();
            item.setUnlimitedLifetime();   // 整地が長くかかっても消えない
            if (owner != null) {
                item.getPersistentData().putUUID(HELD_KEY, owner);
                if (area != null) {
                    item.getPersistentData().putLong(HELD_AREA_KEY, area.id());
                }
            }
            level.addFreshEntity(item);
        }
        if (owner != null) {
            this.lastDug.put(owner, level.getGameTime());
        }
    }

    // 整地の途中で出たアイテムで、出た範囲がまだ予約に残っている(ピクミンは拾わない)。
    // 範囲が終わる・消されると、その範囲で出たものだけ運び始める(ほかの範囲の整地中でも)
    public static boolean isHeldDrop(net.minecraft.world.entity.item.ItemEntity item) {
        CompoundTag data = item.getPersistentData();
        if (!(item.level() instanceof ServerLevel level) || !data.hasUUID(HELD_KEY)) {
            return false;
        }
        java.util.List<Area> list = get(level).getAreas(data.getUUID(HELD_KEY));
        if (!data.contains(HELD_AREA_KEY)) {
            return !list.isEmpty();   // 範囲のしるしがない前のアイテム: 範囲が1つでもあれば待つ
        }
        long id = data.getLong(HELD_AREA_KEY);
        for (Area a : list) {
            if (a.id() == id) {
                return true;
            }
        }
        return false;
    }

    // 範囲の中に壊せるブロックがない(LevelingDigGoal が見つけた): だれも壊していない時間が続いたら、整地はおしまい。
    // 範囲を消すと、置いておいたアイテムをピクミンが運び始める
    public void tryFinish(ServerLevel level, @Nullable Player owner, Area area) {
        if (owner == null || !area.equals(this.getArea(owner.getUUID()))) {
            return;
        }
        long now = level.getGameTime();
        Long last = this.lastDug.get(owner.getUUID());
        if (last == null) {
            this.lastDug.put(owner.getUUID(), now);   // ここから数える
            return;
        }
        if (now - last < FINISH_IDLE_TICKS) {
            return;
        }
        // まだ壊しに向かっているピクミンがいれば、待つ
        boolean working = !level.getEntitiesOfClass(PikminEntity.class,
                new net.minecraft.world.phys.AABB(area.minX(), area.yMin(), area.minZ(),
                        area.maxX() + 1, area.yMax() + 1, area.maxZ() + 1).inflate(16.0D),
                p -> p.getLevelingDigPos() != null && area.contains(p.getLevelingDigPos())).isEmpty();
        if (working) {
            return;
        }
        this.removeArea(owner.getUUID(), 0);
        int left = this.getAreas(owner.getUUID()).size();
        owner.displayClientMessage(left > 0 ? PikminText.msg("leveling_next", left) : PikminText.msg("leveling_done"), true);
        level.playSound(null, owner.blockPosition(), net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.6F, 1.2F);
        if (owner instanceof ServerPlayer serverOwner) {
            sync(serverOwner);
        }
    }

    // ---- みんなで届かなかったブロック ----

    // たどり着けなかった(LevelingDigGoal があきらめた)ことを数える
    public void reportUnreachable(ServerLevel level, BlockPos pos) {
        long now = level.getGameTime();
        long[] u = this.unreachable.get(pos.asLong());
        if (u == null || now - u[1] > UNREACHABLE_FORGET_TICKS) {
            u = new long[]{0L, now};
            this.unreachable.put(pos.asLong(), u);
        }
        u[0]++;
        u[1] = now;
    }

    // UNREACHABLE_COUNT 回たどり着けなかったブロック(整地が終わったかの判定で、残っていても数えない)
    public boolean isUnreachable(ServerLevel level, BlockPos pos) {
        long[] u = this.unreachable.get(pos.asLong());
        return u != null && u[0] >= UNREACHABLE_COUNT && level.getGameTime() - u[1] <= UNREACHABLE_FORGET_TICKS;
    }

    // ---- 壊せるか ----

    // ★整地で水・溶岩の水源を消すか(ユーザーの指定で false: 消さない。true にすると、水は青・溶岩は赤ピクミンが消す)
    public static final boolean REMOVE_FLUIDS = false;

    public static Kind kindOf(BlockState state) {
        // 水・溶岩の水源(流れているものは、水源がなくなると消えるので数えない)
        net.minecraft.world.level.material.FluidState fluid = state.getFluidState();
        if (!fluid.isEmpty()) {
            if (!REMOVE_FLUIDS) {
                return Kind.NONE;   // 水・溶岩は消さない(ユーザーの指定)
            }
            if (!fluid.isSource() || !(state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) {
                return Kind.NONE;
            }
            if (fluid.is(net.minecraft.tags.FluidTags.WATER)) {
                return Kind.WATER;
            }
            return fluid.is(net.minecraft.tags.FluidTags.LAVA) ? Kind.LAVA : Kind.NONE;
        }
        if (state.is(PLANT)) {
            return Kind.PLANT;
        }
        if (state.is(SOIL)) {
            return Kind.SOIL;
        }
        if (state.is(STONE)) {
            return Kind.STONE;
        }
        return Kind.NONE;
    }

    // そのブロックを、ピクミンが壊してよいか(範囲は見ない)
    public static boolean canDig(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir() || kindOf(state) == Kind.NONE || state.hasBlockEntity()) {
            return false;
        }
        if (state.getDestroySpeed(level, pos) < 0.0F) {
            return false;   // 岩盤など、壊せないもの
        }
        return !PlacedBlocks.get(level).isPlaced(pos);   // プレイヤーが置いたブロックは壊さない
    }

    // ---- 壊れかけ ----

    // 1回たたく。壊れたら true(ヒビの表示もする)
    public boolean hit(ServerLevel level, BlockPos pos, BlockState state, PikminEntity pikmin) {
        long key = pos.asLong();
        long now = level.getGameTime();
        float[] p = this.progress.get(key);
        if (p == null || now - (long) p[1] > PROGRESS_RESET_TICKS) {
            p = new float[]{0.0F, now};
            this.progress.put(key, p);
        }
        Kind kind = kindOf(state);
        p[0] += isFluid(kind) ? 1.0F : power(pikmin, kind);
        p[1] = now;
        float need = isFluid(kind) ? FLUID_WORK : Math.max(MIN_WORK, state.getDestroySpeed(level, pos) * WORK_PER_HARDNESS);
        if (p[0] >= need) {
            this.progress.remove(key);
            level.destroyBlockProgress(crackId(pos), pos, -1);
            return true;
        }
        level.destroyBlockProgress(crackId(pos), pos, Math.min(9, (int) (p[0] / need * 10.0F)));
        return false;
    }

    public static boolean isFluid(Kind kind) {
        return kind == Kind.WATER || kind == Kind.LAVA;
    }

    // その色のピクミンが、その種類を扱えるか(水は青、溶岩は赤だけ。ほかはどの色でも)
    public static boolean canHandle(PikminColor color, Kind kind) {
        return switch (kind) {
            case WATER -> color == PikminColor.BLUE;
            case LAVA -> color == PikminColor.RED;
            default -> true;
        };
    }

    // 1回たたくと進む量(色ごとの得意)
    private static float power(PikminEntity pikmin, Kind kind) {
        if (kind == Kind.STONE) {
            return (float) pikmin.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)
                    * STONE_POWER_PER_ATTACK;
        }
        return pikmin.getPikminColor() == PikminColor.YELLOW ? SOIL_POWER_YELLOW : SOIL_POWER;
    }

    // ヒビの表示の番号(場所ごとに決まる。プレイヤーの番号とぶつからないように負の数)
    private static int crackId(BlockPos pos) {
        return -1 - (Long.hashCode(pos.asLong()) & 0x3FFFFFFF);
    }

    // 壊したときに出るアイテム(土はシャベル・石はツルハシで掘ったのと同じ。草・葉は素手)
    public static ItemStack dropTool(Kind kind) {
        return switch (kind) {
            case SOIL -> new ItemStack(Items.IRON_SHOVEL);
            case STONE -> new ItemStack(Items.IRON_PICKAXE);
            default -> ItemStack.EMPTY;
        };
    }

    // ---- 進み具合のバー(ユーザーの指定: ボスの体力バーと同じ形で「整地 65%」) ----

    // ★バーを数え直す間かく(tick。40 = 2秒)
    private static final int PROGRESS_INTERVAL = 40;
    // 持ち主ごとのバー(画面に出ているもの)
    private static final Map<UUID, net.minecraft.server.level.ServerBossEvent> BARS = new HashMap<>();

    // 範囲の中の、まだ残っている作業の数(削る・掘り下げ = 壊せるブロック、埋め立て = 埋めるマス)。
    // 届かないものも数えるので、終わる直前は100%にならないことがある(終わるとバーは消える)
    public static int countRemaining(ServerLevel level, Area area) {
        int count = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                for (int y = area.yMin(); y <= area.yMax(); y++) {
                    m.set(x, y, z);
                    if (!level.isLoaded(m) || area.keepsRamp(m)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(m);
                    if (area.mode() == Mode.FILL) {
                        if (state.canBeReplaced() && state.getFluidState().isEmpty() && !state.hasBlockEntity()) {
                            count++;
                        }
                    } else if (canDig(level, m, state)) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % PROGRESS_INTERVAL != 0) {
            return;
        }
        java.util.Set<UUID> shown = new java.util.HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel level = player.serverLevel();
            LevelingArea data = get(level);
            Area area = data.getArea(player.getUUID());
            if (area == null || CaveTravel.isCave(level)) {
                continue;
            }
            int remaining = countRemaining(level, area);
            int total = Math.max(remaining, data.totals.getOrDefault(area.id(), 0));
            if (total != data.totals.getOrDefault(area.id(), -1)) {
                data.totals.put(area.id(), total);   // 作業中になったときの数(高さを変えて増えたら、増やす)
                data.setDirty();
            }
            float progress = total <= 0 ? 1.0F : 1.0F - (float) remaining / total;
            int percent = (int) Math.floor(progress * 100.0F);
            net.minecraft.network.chat.Component name = PikminText.msg("leveling_progress",
                    net.minecraft.network.chat.Component.translatable(
                            "gui.pikmin_companions_mod.leveling.mode." + area.mode().name().toLowerCase()),
                    percent, remaining);
            net.minecraft.server.level.ServerBossEvent bar = BARS.computeIfAbsent(player.getUUID(),
                    k -> new net.minecraft.server.level.ServerBossEvent(name,
                            net.minecraft.world.BossEvent.BossBarColor.YELLOW,
                            net.minecraft.world.BossEvent.BossBarOverlay.PROGRESS));
            bar.setName(name);
            bar.setProgress(Math.max(0.0F, Math.min(1.0F, progress)));
            if (!bar.getPlayers().contains(player)) {
                bar.addPlayer(player);
            }
            shown.add(player.getUUID());
        }
        // 作業中の範囲がなくなった・ちがう世界に移った・抜けた人のバーは消す
        java.util.Iterator<Map.Entry<UUID, net.minecraft.server.level.ServerBossEvent>> it = BARS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, net.minecraft.server.level.ServerBossEvent> e = it.next();
            if (!shown.contains(e.getKey())) {
                e.getValue().removeAllPlayers();
                it.remove();
            }
        }
    }

    // サーバーを止めるとき: バーを忘れる(ひとり用で別のワールドを開いたときに、前のバーが残らないように)
    @SubscribeEvent
    public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        BARS.clear();
    }

    // ---- 画面(整地の設定タブ)へ知らせる ----

    // いまいる世界の、その人の予約・大きさの上限・届け先を、画面へ送る
    public static void sync(ServerPlayer player) {
        LevelingArea data = get(player.serverLevel());
        UUID id = player.getUUID();
        BlockPos chest = data.getChest(id);
        PikminNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new SyncPacket(new java.util.ArrayList<>(data.getAreas(id)), data.getMaxSize(id), chest,
                        data.isChestMode(id), data.fillBlocks.get(id), data.getFirstStake(id), data.getDefaultHeight(id),
                        data.getCollectors(id)));
    }

    @SubscribeEvent
    public static void onLogin(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    @SubscribeEvent
    public static void onChangeDimension(net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    // サーバー → 画面: 予約した範囲など(LevelingClientData に入れる)
    public static class SyncPacket {
        private final java.util.List<Area> areas;
        private final int maxSize;
        @Nullable
        private final BlockPos chest;
        private final boolean toChest;
        @Nullable
        private final ResourceLocation fillBlock;
        @Nullable
        private final BlockPos firstStake;
        private final int defaultHeight;
        private final int collectors;

        public SyncPacket(java.util.List<Area> areas, int maxSize, @Nullable BlockPos chest, boolean toChest,
                @Nullable ResourceLocation fillBlock, @Nullable BlockPos firstStake, int defaultHeight, int collectors) {
            this.collectors = collectors;
            this.firstStake = firstStake;
            this.defaultHeight = defaultHeight;
            this.areas = areas;
            this.maxSize = maxSize;
            this.chest = chest;
            this.toChest = toChest;
            this.fillBlock = fillBlock;
        }

        public void encode(net.minecraft.network.FriendlyByteBuf buf) {
            buf.writeVarInt(this.areas.size());
            for (Area a : this.areas) {
                buf.writeLong(a.id());
                buf.writeInt(a.minX());
                buf.writeInt(a.minZ());
                buf.writeInt(a.maxX());
                buf.writeInt(a.maxZ());
                buf.writeInt(a.baseY());
                buf.writeVarInt(a.height());
                buf.writeEnum(a.mode());
            }
            buf.writeVarInt(this.maxSize);
            buf.writeBoolean(this.chest != null);
            if (this.chest != null) {
                buf.writeBlockPos(this.chest);
            }
            buf.writeBoolean(this.toChest);
            buf.writeUtf(this.fillBlock == null ? "" : this.fillBlock.toString());
            buf.writeBoolean(this.firstStake != null);
            if (this.firstStake != null) {
                buf.writeBlockPos(this.firstStake);
            }
            buf.writeVarInt(this.defaultHeight);
            buf.writeVarInt(this.collectors);
        }

        public static SyncPacket decode(net.minecraft.network.FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            java.util.List<Area> areas = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) {
                areas.add(new Area(buf.readLong(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(),
                        buf.readInt(), buf.readVarInt(), buf.readEnum(Mode.class)));
            }
            int maxSize = buf.readVarInt();
            BlockPos chest = buf.readBoolean() ? buf.readBlockPos() : null;
            boolean toChest = buf.readBoolean();
            String fill = buf.readUtf();
            BlockPos first = buf.readBoolean() ? buf.readBlockPos() : null;
            return new SyncPacket(areas, maxSize, chest, toChest, fill.isEmpty() ? null : ResourceLocation.tryParse(fill), first,
                    buf.readVarInt(), buf.readVarInt());
        }

        public static void handle(SyncPacket msg, java.util.function.Supplier<net.minecraftforge.network.NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> LevelingClientData.set(msg.areas, msg.maxSize, msg.chest, msg.toChest, msg.fillBlock,
                    msg.firstStake, msg.defaultHeight, msg.collectors));
            ctx.get().setPacketHandled(true);
        }
    }

    // 画面 → サーバー: 整地の設定タブのボタン
    public enum Action { REMOVE, HEIGHT_UP, HEIGHT_DOWN, FRONT, SIZE_UP, SIZE_DOWN, DELIVERY, MODE, FILL_BLOCK, DEFAULT_HEIGHT_UP, DEFAULT_HEIGHT_DOWN,
        COLLECTORS_UP, COLLECTORS_DOWN }

    public static class ActionPacket {
        private final Action action;
        private final int index;

        public ActionPacket(Action action, int index) {
            this.action = action;
            this.index = index;
        }

        public void encode(net.minecraft.network.FriendlyByteBuf buf) {
            buf.writeEnum(this.action);
            buf.writeVarInt(this.index);
        }

        public static ActionPacket decode(net.minecraft.network.FriendlyByteBuf buf) {
            return new ActionPacket(buf.readEnum(Action.class), buf.readVarInt());
        }

        public static void handle(ActionPacket msg, java.util.function.Supplier<net.minecraftforge.network.NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) {
                    return;
                }
                LevelingArea data = get(player.serverLevel());
                UUID id = player.getUUID();
                switch (msg.action) {
                    case REMOVE -> data.removeArea(id, msg.index);
                    case HEIGHT_UP -> data.changeHeight(id, msg.index, 1);
                    case HEIGHT_DOWN -> data.changeHeight(id, msg.index, -1);
                    case FRONT -> data.moveToFront(id, msg.index);
                    case MODE -> data.cycleMode(id, msg.index);
                    case FILL_BLOCK -> data.cycleFillBlock(id);
                    case DEFAULT_HEIGHT_UP -> data.changeDefaultHeight(id, 1);
                    case DEFAULT_HEIGHT_DOWN -> data.changeDefaultHeight(id, -1);
                    case COLLECTORS_UP -> data.changeCollectors(id, 1);
                    case COLLECTORS_DOWN -> data.changeCollectors(id, -1);
                    case SIZE_UP -> data.changeMaxSize(id, MAX_SIZE_STEP);
                    case SIZE_DOWN -> data.changeMaxSize(id, -MAX_SIZE_STEP);
                    case DELIVERY -> {
                        if (data.getChest(id) != null) {
                            data.toggleMode(id);
                        }
                    }
                }
                sync(player);
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
