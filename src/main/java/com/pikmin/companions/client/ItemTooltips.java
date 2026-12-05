package com.pikmin.companions.client;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/** このMODのアイテムに、説明文(言語ファイルの tooltip.… の鍵)を付ける */
@Mod.EventBusSubscriber(modid = "pikmin_companions_mod", value = Dist.CLIENT)
public class ItemTooltips {
    private static final String MOD_ID = "pikmin_companions_mod";

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(event.getItemStack().getItem());
        if (id == null || !MOD_ID.equals(id.getNamespace())) {
            return;
        }
        String name = id.getPath();
        if (name.endsWith("_pellet_one")) {
            name = "pellet";   // 8色のペレットは、共通の説明
        } else if (name.endsWith("_pellet_five")) {
            name = "pellet_five";
        } else if (name.endsWith("_pellet_ten")) {
            name = "pellet_ten";
        }
        String base = "tooltip." + MOD_ID + "." + name + ".";

        List<Component> tips = event.getToolTip();
        int at = 1;   // アイテム名の、すぐ下に入れる
        for (int i = 1; I18n.exists(base + i); i++) {
            tips.add(at++, Component.translatable(base + i).withStyle(ChatFormatting.GRAY));
        }
    }
}