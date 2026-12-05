package com.pikmin.companions;

import java.util.EnumSet;
import java.util.List;
import javax.annotation.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.network.chat.MutableComponent;

// オニヨンのアイテム。使える色の一覧を、アイテムのNBTに持つ
public class OnionBlockItem extends BlockItem {

    public static final String COLORS_TAG = "OnionColors";

    public OnionBlockItem(Block block, Item.Properties properties) {
        super(block, properties);
    }

    // アイテムから、使える色を読む。何も入っていなければ赤にする
    public static EnumSet<PikminColor> readColors(ItemStack stack) {
        EnumSet<PikminColor> result = EnumSet.noneOf(PikminColor.class);
        CompoundTag tag = stack.getTag();
        if (tag != null) {
            ListTag list = tag.getList(COLORS_TAG, Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                PikminColor color = PikminColor.fromId(list.getString(i));
                if (color != null) {
                    result.add(color);
                }
            }
        }
        if (result.isEmpty()) {
            result.add(PikminColor.RED);
        }
        return result;
    }

    // 指定した色が使えるオニヨンのアイテムを作る
    public static ItemStack withColors(Item item, PikminColor... colors) {
        ItemStack stack = new ItemStack(item);
        ListTag list = new ListTag();
        for (PikminColor color : colors) {
            list.add(StringTag.valueOf(color.getId()));
        }
        stack.getOrCreateTag().put(COLORS_TAG, list);
        return stack;
    }

    // まわりに芽が埋まれる場所(PikminSprouts.MIN_SPROUT_SPOTS 以上)がなければ置けない(ユーザーの指定。メッセージを出す)
    @Override
    public InteractionResult place(BlockPlaceContext context) {
        BlockPlaceContext placeContext = this.updatePlacementContext(context);
        if (placeContext != null && this.getPlacementState(placeContext) != null
                && !PikminSprouts.hasRoomForSprouts(placeContext.getLevel(), placeContext.getClickedPos())) {
            Player player = placeContext.getPlayer();
            if (player != null && !placeContext.getLevel().isClientSide) {
                player.displayClientMessage(PikminText.msg("onion_no_sprout_room"), true);
            }
            return InteractionResult.FAIL;
        }
        return super.place(context);
    }

    @Override
    public Component getName(ItemStack stack) {
        EnumSet<PikminColor> colors = readColors(stack);
        if (colors.size() == 1) {
            return Component.translatable("item.pikmin_companions_mod.onion.single",
                    colorName(colors.iterator().next()));
        }
        return Component.translatable("item.pikmin_companions_mod.onion.combined");
    }

    // 色の名前(言語ファイルから取る)
    private static Component colorName(PikminColor color) {
        return Component.translatable("color.pikmin_companions_mod." + color.getId());
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        MutableComponent list = Component.empty();
        boolean first = true;
        for (PikminColor color : readColors(stack)) {
            if (!first) {
                list.append(Component.translatable("tooltip.pikmin_companions_mod.onion.separator"));
            }
            list.append(colorName(color));
            first = false;
        }
        tooltip.add(Component.translatable("tooltip.pikmin_companions_mod.onion.colors", list)
                .withStyle(ChatFormatting.GRAY));
    }
}