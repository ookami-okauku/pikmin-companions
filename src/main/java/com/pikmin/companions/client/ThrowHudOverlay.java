package com.pikmin.companions.client;

import java.util.EnumMap;
import java.util.Map;
import javax.annotation.Nullable;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pikmin.companions.PikminChargeItem;
import com.pikmin.companions.PikminColor;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.PikminHandItem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import com.pikmin.companions.OatchiEntity;
import net.minecraft.world.item.ItemStack;
import com.pikmin.companions.PikminText;
import net.minecraft.network.chat.Component;

// ピクミンの手を持っているとき、画面の右下に「対象」と「次の候補」を出す
public class ThrowHudOverlay implements IGuiOverlay {

    // 絵のファイルの大きさ(32x32の絵なら32。16x16の絵なら16)
    private static final int ICON_TEX = 32;

    // 画面に描く大きさ(ドット)。ファイルの大きさとは別に、自由に決められる
    private static final int MAIN_SIZE = 24;   // 対象
    private static final int NEXT_SIZE = 16;   // 次の候補

    // 画面の中央から、右にどれだけ離すか(ホットバーの右側に置く)
    private static final int OFFSET_X = 122;

    // 画面の下の余白
    private static final int BOTTOM_MARGIN = 6;

    // 全体の横幅(対象 + 隙間 + 「>」 + 次の候補)
    private static final int TOTAL_W = Math.max(MAIN_SIZE + 6 + 10 + NEXT_SIZE, 90);

    // オッチンの絵
    private static final ResourceLocation OATCHI_ICON = new ResourceLocation(
            PikminCompanionsMod.MODID, "textures/gui/hud_oatchi.png");

    // 色ごとの絵のファイル(textures/gui/hud_○○.png)。一度作ったら使い回す
    private static final Map<PikminColor, ResourceLocation> ICONS = new EnumMap<>(PikminColor.class);

    // color が null のときは、オッチンの絵
    private static ResourceLocation iconOf(@Nullable PikminColor color) {
        if (color == null) {
            return OATCHI_ICON;
        }
        return ICONS.computeIfAbsent(color, c -> new ResourceLocation(
                PikminCompanionsMod.MODID, "textures/gui/hud_" + c.getId() + ".png"));
    }

    @Override
    public void render(ForgeGui gui, GuiGraphics g, float partialTick, int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }

        // ピクミンの手か、トツゲキ笛を持っているときだけ
        boolean holding = isHolding(mc.player.getMainHandItem())
                || isHolding(mc.player.getOffhandItem());
        if (!holding) {
            return;
        }

        PikminColor selected = ClientThrowHud.getSelected();
        boolean selectedOatchi = ClientThrowHud.isSelectedOatchi();

        // オッチンに乗っているとき: 笛はオッチン、ハンドはピクミンの色だけ(次の候補は、出さない)
        boolean showNext = true;
        if (mc.player.getVehicle() instanceof OatchiEntity) {
            ItemStack main = mc.player.getMainHandItem();
            ItemStack off = mc.player.getOffhandItem();
            boolean horn = main.getItem() instanceof PikminChargeItem
                    || (!isHolding(main) && off.getItem() instanceof PikminChargeItem);
            showNext = !horn;   // ハンドのときだけ、次の候補を出す
            if (horn) {
                selected = null;
                selectedOatchi = true;
            } else if (selectedOatchi) {
                return;   // サーバーからの色の情報が届くまで、出さない
            }
        }

        if (selected == null && !selectedOatchi) {
            return;
        }

        // 右端が画面からはみ出さないようにする
        int x = Math.min(screenWidth / 2 + OFFSET_X, screenWidth - 4 - TOTAL_W);
        int y = screenHeight - BOTTOM_MARGIN - MAIN_SIZE;

        RenderSystem.enableBlend();

        // 対象(左・大きく)
        drawIcon(g, iconOf(selectedOatchi ? null : selected), x, y, MAIN_SIZE, 1.0F);
        Component label = selectedOatchi
                ? PikminText.oatchiName()
                : PikminText.msg("hud_count", PikminText.pikminName(selected),
                ClientThrowHud.getSelectedCount());
        g.drawString(mc.font, label, x, y - 10, 0xFFFFFF, true);

        // 次の候補(右・小さく・半透明)。対象が1つしかないときは出さない
        PikminColor next = ClientThrowHud.getNext();
        boolean nextOatchi = ClientThrowHud.isNextOatchi();
        if (showNext && (next != null || nextOatchi)) {
            int arrowX = x + MAIN_SIZE + 6;
            g.drawString(mc.font, ">", arrowX, y + MAIN_SIZE / 2 - 4, 0xFFAAAAAA, true);
            drawIcon(g, iconOf(nextOatchi ? null : next),
                    arrowX + 10, y + MAIN_SIZE - NEXT_SIZE, NEXT_SIZE, 0.6F);
        }
    }

    private static boolean isHolding(net.minecraft.world.item.ItemStack stack) {
        return stack.getItem() instanceof PikminHandItem
                || stack.getItem() instanceof PikminChargeItem;
    }

    // 絵を、そのまま描く(alpha は透明度。1.0で不透明)
    private static void drawIcon(GuiGraphics g, ResourceLocation icon, int x, int y, int size, float alpha) {
        g.setColor(1.0F, 1.0F, 1.0F, alpha);
        g.blit(icon, x, y, size, size, 0, 0, ICON_TEX, ICON_TEX, ICON_TEX, ICON_TEX);
        g.setColor(1.0F, 1.0F, 1.0F, 1.0F);   // 透明度を元に戻す
    }
}