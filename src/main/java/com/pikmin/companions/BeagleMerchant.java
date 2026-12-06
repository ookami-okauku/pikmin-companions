package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

import javax.annotation.Nullable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;

// ビーグル号の取引(シザイと、アイテムを交換する)。画面は、村人の取引画面を使う
public class BeagleMerchant implements Merchant {
    private static final Component TITLE = Component.translatable("container.pikmin_companions_mod.beagle");
    // 取引画面の枠の番号(マイクラの MerchantMenu と同じ): 2 = 結果、3〜38 = 持ち物とホットバー
    private static final int RESULT_SLOT = 2;
    private static final int INVENTORY_START = 3;
    private static final int INVENTORY_END = 39;

    private final MerchantOffers offers = new MerchantOffers();
    @Nullable
    private Player tradingPlayer;

    // ---- 解放で増える取引(ボスの証をビーグル号に渡すと増える。ボスを足したら、ここに1行足す) ----
    // id: 保存の名前 / keyItem: 渡す証の登録名 / cost: シザイの数 / resultItem: 交換で手に入るものの登録名
    // sellReward: 解放したあと、2つ目からの証1個をシザイ何個と交換できるか(★数を変えるときはここ)
    public enum Unlock {
        EMPRESS("empress", "empress_emblem", 128, "treasure_gauge", 20),   // 女王の証 → お宝センサー(シザイ128個)、証1個 → シザイ20個
        MAN_AT_LEGS("man_at_legs", "man_at_legs_emblem", 128, "sentry_turret", 20),   // 砲撃の証 → 見張り砲台(シザイ128個、ユーザーの指定)、証1個 → シザイ20個
        GROOVY_LONG_LEGS("groovy_long_legs", "groovy_long_legs_emblem", 128, "headlamp", 20);   // 演奏の証 → ヘッドランプ(シザイ128個)、証1個 → シザイ20個

        public final String id;
        public final String keyItem;
        public final int cost;
        public final String resultItem;
        public final int sellReward;

        Unlock(String id, String keyItem, int cost, String resultItem, int sellReward) {
            this.id = id;
            this.keyItem = keyItem;
            this.cost = cost;
            this.resultItem = resultItem;
            this.sellReward = sellReward;
        }

        // このアイテムが、どれかの証か(ちがえば null)
        @Nullable
        public static Unlock byKeyItem(ItemStack stack) {
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (key == null || !Beagles.MOD.equals(key.getNamespace())) {
                return null;
            }
            for (Unlock u : values()) {
                if (u.keyItem.equals(key.getPath())) {
                    return u;
                }
            }
            return null;
        }
    }

    private BeagleMerchant(ServerPlayer player) {
        this.addTrades();
        // 解放した取引を、いちばん後ろに足す(プレイヤーごと)
        BeagleData data = BeagleData.get(player.serverLevel());
        for (Unlock u : Unlock.values()) {
            if (data.hasUnlock(player.getUUID(), u.id)) {
                this.add(u.cost, u.resultItem);
                this.addSell(u.keyItem, u.sellReward);   // 2つ目からの証は、シザイと交換
            }
        }
        this.sortByCost();
    }

    // 並び順(ユーザーの指定): シザイで買う取引は、払うシザイが少ない順(同じ数なら、足した順のまま)。
    // 証をシザイに換える取引は、いちばん下にまとめる
    private void sortByCost() {
        List<MerchantOffer> buys = new ArrayList<>();
        List<MerchantOffer> sells = new ArrayList<>();
        for (MerchantOffer offer : this.offers) {
            (rawMaterialCost(offer) > 0 ? buys : sells).add(offer);
        }
        buys.sort((a, b) -> Integer.compare(rawMaterialCost(a), rawMaterialCost(b)));   // List.sort は同じ数の順を変えない
        this.offers.clear();
        this.offers.addAll(buys);
        this.offers.addAll(sells);
    }

    // その取引で払うシザイの数(2つのスロットの合計。シザイで払わない取引は 0)
    private static int rawMaterialCost(MerchantOffer offer) {
        int cost = 0;
        for (ItemStack stack : new ItemStack[]{offer.getBaseCostA(), offer.getCostB()}) {
            if (stack.is(Beagles.RAW_MATERIAL.get())) {
                cost += stack.getCount();
            }
        }
        return cost;
    }

    // 証を持ってビーグル号を右クリックしたとき(サーバー)。解放したら true(証を1個へらす)。
    // もう解放していたら false(証はへらさない。ふつうに取引画面を開く)
    public static boolean tryUnlock(ServerPlayer player, ItemStack held, Unlock unlock) {
        BeagleData data = BeagleData.get(player.serverLevel());
        if (!data.addUnlock(player.getUUID(), unlock.id)) {
            player.displayClientMessage(PikminText.msg("beagle_unlock_already"), true);
            return false;
        }
        if (!player.getAbilities().instabuild) {
            held.shrink(1);
        }
        Item result = ForgeRegistries.ITEMS.getValue(new ResourceLocation(Beagles.MOD, unlock.resultItem));
        player.displayClientMessage(PikminText.msg("beagle_unlocked",
                result == null ? unlock.resultItem : result.getDescription()), false);
        player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 1.0F);
        return true;
    }

    // ---- 取引の一覧(ここに足すと、取引が増える。名前は、アイテムの登録名) ----
    private void addTrades() {
        this.add(10, "pikmin_whistle");   // ピクミンホイッスル
        this.add(120, "power_whistle");   // ワイド笛
        this.add(80, "dodge_whistle");    // カイヒ笛
        this.add(120, "plucking_whistle");   // ヒッコヌキ笛(ユーザーの指定: シザイ120個。240個は取引の枠に入らないので変えた)
        this.add(10, "pikmin_hand");      // ピクミンハンド
        this.add(80, "lock_on_lens");     // ロックオンレンズ
        this.add(20, "charging_horn");    // トツゲキ笛
        this.add(80, "homesick_signal");  // ホームシック笛
        this.add(80, "idlers_alert");
        this.add(8, "bomb_rock");         // バクダン岩
        this.add(40, "leveling_stake");   // 整地の杭(ユーザーの指定: シザイ40個。作業台のレシピはなくした)
        this.add(40, "farm_stake");       // 畑の杭(ユーザーの指定: 整地の杭と同じく取引で)
        this.add(40, "pasture_stake");    // 牧場の杭(畑の杭と同じ)
        this.add(40, "lumber_stake");     // 木こりの杭(畑の杭と同じ)
        this.add(30, "home_stake");       // 拠点の杭(ユーザーの指定: シザイ30個)
        this.add(40, "storage_stake");    // 保管庫の杭(ユーザーの指定: ほかの杭と同じ)
        this.add(10, "fire_guard");       // 焚き火ガード(ユーザーの指定: シザイ10個)
    }

    // シザイ(cost個) → アイテム1つ(何回でも)。64個を超える分は、2つ目のスロットに分ける
    private void add(int cost, String itemName) {
        Item result = ForgeRegistries.ITEMS.getValue(new ResourceLocation(Beagles.MOD, itemName));
        if (result == null || result == net.minecraft.world.item.Items.AIR) {
            return;   // 登録名が間違っているときは、その取引を、出さない
        }
        int max = Beagles.RAW_MATERIAL.get().getMaxStackSize(new ItemStack(Beagles.RAW_MATERIAL.get()));
        ItemStack costA = new ItemStack(Beagles.RAW_MATERIAL.get(), Math.min(cost, max));
        ItemStack costB = cost > max
                ? new ItemStack(Beagles.RAW_MATERIAL.get(), cost - max)
                : ItemStack.EMPTY;
        this.offers.add(new MerchantOffer(costA, costB, new ItemStack(result),
                Integer.MAX_VALUE, 0, 0.0F));
    }

    // アイテム1つ → シザイ(count個)(何回でも)
    private void addSell(String itemName, int count) {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(Beagles.MOD, itemName));
        if (item == null || item == net.minecraft.world.item.Items.AIR || count <= 0) {
            return;
        }
        this.offers.add(new MerchantOffer(new ItemStack(item), ItemStack.EMPTY,
                new ItemStack(Beagles.RAW_MATERIAL.get(), count), Integer.MAX_VALUE, 0, 0.0F));
    }

    // 取引画面を開く
    public static void open(ServerPlayer player) {
        BeagleMerchant merchant = new BeagleMerchant(player);
        merchant.tradingPlayer = player;
        OptionalInt containerId = player.openMenu(new SimpleMenuProvider(
                (id, inventory, p) -> new MerchantMenu(id, inventory, merchant) {
                    // タブが押されたら、インベントリ画面に切り替える
                    @Override
                    public boolean clickMenuButton(Player pl, int buttonId) {
                        if (buttonId == BeagleStorageMenu.TAB_BUTTON_ID && pl instanceof ServerPlayer sp) {
                            BeagleStorageMenu.open(sp);
                            return true;
                        }
                        return false;
                    }

                    // 取引の結果を Shift+クリックで受け取ったとき。マイクラの処理は、途中で取引相手を生き物(Entity)として
                    // 音を鳴らそうとして、ビーグル号(生き物ではない)だとエラーで止まる。そのとき、受け取ったものは持ち物に
                    // 入っているのに、払うもの(証・シザイ)が減らず、画面を閉じると戻ってきて、何度でも交換できた。
                    // なので、結果の枠だけは、音を鳴らさない同じ処理を ここで行う(サーバーでは、その音はもともと聞こえない)
                    @Override
                    public ItemStack quickMoveStack(Player pl, int index) {
                        if (index != RESULT_SLOT) {
                            return super.quickMoveStack(pl, index);
                        }
                        Slot slot = this.slots.get(index);
                        if (slot == null || !slot.hasItem()) {
                            return ItemStack.EMPTY;
                        }
                        ItemStack moving = slot.getItem();
                        ItemStack before = moving.copy();
                        if (!this.moveItemStackTo(moving, INVENTORY_START, INVENTORY_END, true)) {
                            return ItemStack.EMPTY;
                        }
                        slot.onQuickCraft(moving, before);
                        if (moving.isEmpty()) {
                            slot.setByPlayer(ItemStack.EMPTY);
                        } else {
                            slot.setChanged();
                        }
                        if (moving.getCount() == before.getCount()) {
                            return ItemStack.EMPTY;
                        }
                        slot.onTake(pl, moving);   // ここで、払うもの(証・シザイ)が減る
                        return before;
                    }
                }, TITLE));
        if (containerId.isPresent()) {
            player.sendMerchantOffers(containerId.getAsInt(), merchant.offers, 1, 0, false, false);
        }
    }

    // ---- Merchant ----

    @Override
    public void setTradingPlayer(@Nullable Player player) {
        this.tradingPlayer = player;
    }

    @Nullable
    @Override
    public Player getTradingPlayer() {
        return this.tradingPlayer;
    }

    @Override
    public MerchantOffers getOffers() {
        return this.offers;
    }

    @Override
    public void overrideOffers(MerchantOffers offers) {
    }

    @Override
    public void notifyTrade(MerchantOffer offer) {
        offer.increaseUses();
    }

    @Override
    public void notifyTradeUpdated(ItemStack stack) {
    }

    @Override
    public int getVillagerXp() {
        return 0;
    }

    @Override
    public void overrideXp(int xp) {
    }

    @Override
    public boolean showProgressBar() {
        return false;
    }

    @Override
    public SoundEvent getNotifyTradeSound() {
        return SoundEvents.EXPERIENCE_ORB_PICKUP;
    }

    @Override
    public boolean isClientSide() {
        return false;
    }
}