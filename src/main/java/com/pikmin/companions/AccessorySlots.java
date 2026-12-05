package com.pikmin.companions;

import java.util.function.Predicate;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

// インベントリ(E)の画面に足すアクセサリの枠(ユーザーの指定。前の「別の画面のアクセサリの枠」とは別のしくみ)。
// ・枠の中身はプレイヤーごとに、プレイヤーのセーブに `SAVE_KEY` で保存する(mixin/PlayerMixin)
// ・枠はマイクラのインベントリ(InventoryMenu)のいちばん後ろに足す(mixin/InventoryMenuMixin)。
//   画面への中身の送り方はマイクラのインベントリと同じ
// ・入れられるのはタグ `pikmin_companions_mod:accessories` のアイテムだけ。ここに入れても、持ち物と同じように効く
// ・クリエイティブのインベントリでは出さない(マイクラの並べ方だと、ホットバーに重なるため)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class AccessorySlots {

    // ★枠の数
    public static final int SLOT_COUNT = 3;
    // ★枠の場所(インベントリの画面の左上から。プレイヤーの絵とオフハンドの間の、縦1列の空いている所)
    public static final int SLOT_X = 77;
    public static final int SLOT_Y = 8;
    public static final int SLOT_SPACING = 18;

    // プレイヤーのセーブに書く名前(前のアクセサリの枠 "PikminAccessories" とは別にする)
    public static final String SAVE_KEY = "PikminAccessorySlots";

    // 枠に入れられるアイテム
    public static final TagKey<Item> TAG =
            ItemTags.create(new ResourceLocation(PikminCompanionsMod.MODID, "accessories"));

    // プレイヤー(mixin/PlayerMixin)が持つ、枠の中身
    public interface Holder {
        SimpleContainer pikmin$getAccessories();
    }

    public static SimpleContainer get(Player player) {
        return ((Holder) player).pikmin$getAccessories();
    }

    public static boolean isAccessory(ItemStack stack) {
        return !stack.isEmpty() && stack.is(TAG);
    }

    // 枠の中に、条件に合うアイテムがあるか
    public static boolean any(Player player, Predicate<ItemStack> test) {
        SimpleContainer box = get(player);
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack stack = box.getItem(i);
            if (!stack.isEmpty() && test.test(stack)) {
                return true;
            }
        }
        return false;
    }

    // ---- 保存 ----

    public static void save(Player player, CompoundTag tag) {
        SimpleContainer box = get(player);
        ListTag list = new ListTag();
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack stack = box.getItem(i);
            if (!stack.isEmpty()) {
                CompoundTag one = new CompoundTag();
                one.putByte("Slot", (byte) i);
                stack.save(one);
                list.add(one);
            }
        }
        tag.put(SAVE_KEY, list);
    }

    public static void load(Player player, CompoundTag tag) {
        SimpleContainer box = get(player);
        box.clearContent();
        ListTag list = tag.getList(SAVE_KEY, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag one = list.getCompound(i);
            int slot = one.getByte("Slot") & 255;
            ItemStack stack = ItemStack.of(one);
            if (slot < box.getContainerSize()) {
                box.setItem(slot, stack);
            } else if (!stack.isEmpty()) {
                // 枠の数を減らしたとき: 入りきらないものは持ち物へ(入らなければ足元に落とす)
                if (!player.getInventory().add(stack)) {
                    player.drop(stack, false);
                }
            }
        }
    }

    // 倒されたとき(mixin/PlayerMixin の dropEquipment から): 持ち物と同じく、落とす(keepInventory なら残す)
    public static void dropOnDeath(Player player) {
        if (player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
            return;
        }
        SimpleContainer box = get(player);
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack stack = box.removeItemNoUpdate(i);
            if (!stack.isEmpty()) {
                player.drop(stack, true, false);
            }
        }
    }

    // 生き返った・エンドから戻ったとき: 中身を新しいプレイヤーへ引きつぐ(落としたあとなら空)
    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        SimpleContainer from = get(event.getOriginal());
        SimpleContainer to = get(event.getEntity());
        for (int i = 0; i < SLOT_COUNT; i++) {
            to.setItem(i, from.getItem(i).copy());
        }
    }

    // ---- 枠 ----

    public static class AccessorySlot extends Slot {
        private final Player owner;

        public AccessorySlot(Player owner, SimpleContainer box, int index) {
            super(box, index, SLOT_X, SLOT_Y + index * SLOT_SPACING);
            this.owner = owner;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return isAccessory(stack);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        // クリエイティブのインベントリでは出さない(画面側だけ)
        @Override
        public boolean isActive() {
            if (FMLEnvironment.dist == Dist.CLIENT && owner.level().isClientSide) {
                return !com.pikmin.companions.client.AccessorySlotsClient.isCreativeScreenOpen();
            }
            return true;
        }
    }
}
