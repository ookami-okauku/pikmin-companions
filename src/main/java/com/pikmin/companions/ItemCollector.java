package com.pikmin.companions;

import javax.annotation.Nullable;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

// アイテムを拾って持ち主に運べる生き物(ピクミン・オッチン)。ItemCarrier が使う
public interface ItemCollector {

    // アイテム拾いのしくみ(1匹ごとに1つ)
    ItemCarrier getItemCarrier();

    // 運ぶ先の持ち主(同じ世界にいるとき)
    @Nullable
    Player getOwner();

    // いま、拾い・運びを続けられる状態か(解散中で、ほかのことをしていない)。持ち主がいるかは ItemCarrier が見る
    boolean canCollectItems();

    // 1回に運べる量(スタックの数)
    int getCarryStacks();

    // 持ち主に渡したあと
    void afterDeliver();

    // 指示されたアイテム(ItemCarrier.orderFetch)を拾ったあと(ふつうは何もしない)
    default void afterPickUp() {
    }

    // 画面側に、運んでいるアイテムを知らせる(持つ姿・アイテムの表示に使う)
    void setCarriedDisplay(ItemStack stack);

    // 持ち主の UUID(いなければ null)。係のピクミンは、持ち主がいなくても UUID を持つ
    @Nullable
    default java.util.UUID getOwnerId() {
        Player owner = this.getOwner();
        return owner == null ? null : owner.getUUID();
    }

    // 持ち主がいなくても、拾い・運び(チェストへ)を続けるか(係のピクミン)
    default boolean worksWithoutOwner() {
        return false;
    }

    // 休んでいる(夕方・夜・眠っている)。新しくアイテムを拾いに行かない
    default boolean isResting() {
        return false;
    }

    // 整地で出たアイテムを拾ったあと(整地の回収役は、運び終わったら範囲へ戻る)
    default void afterLevelingPickUp() {
    }

    // 回収役が受け持つアイテムか(整地・木こりの回収役。持ち主の距離・持ち物の空きを見ずに拾う。整地の途中のものも拾う)
    default boolean collectsFromArea(net.minecraft.world.entity.item.ItemEntity item) {
        return false;
    }

    // 持ち主の整地で出たアイテムを、持ち主の距離を見ずに運んでくれるか(拠点の住人: 整地のチェストが拠点の中にあるか、
    // 持ち主が拠点の中にいるとき。ユーザーの指定)
    default boolean fetchesLevelingDrops() {
        return false;
    }

    // そのアイテムを拾ってよいか(係のピクミンは、自分の畑・牧場の中のものだけ)
    default boolean acceptsItem(net.minecraft.world.entity.item.ItemEntity item) {
        return true;
    }
}
