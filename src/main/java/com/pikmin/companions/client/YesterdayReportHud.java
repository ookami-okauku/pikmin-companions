package com.pikmin.companions.client;

import java.util.List;

import javax.annotation.Nullable;

import com.pikmin.companions.HomeLog;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

// 朝の「きのうの成果」(ユーザーの指定: チャットではなく、画面の上にしばらく出る表示)。HomeLog.ReportPacket で届く。
// 画面の上のまん中に、種類ごと(畑・牧場・木こり・おみやげ)の行で、アイテムの絵と数を出す。SHOW_TICKS たつと、ふわっと消える
public class YesterdayReportHud implements IGuiOverlay {

    // ★出している時間(tick)・消えるまでの時間(tick)・画面の上からのすきま
    private static final int SHOW_TICKS = 240;
    private static final int FADE_TICKS = 30;
    private static final int TOP = 8;
    // ★大きさ: 行の高さ・アイテム1つの幅・左の見出しの幅・まわりのすきま
    private static final int ROW_HEIGHT = 20;
    private static final int ITEM_WIDTH = 40;
    private static final int LABEL_WIDTH = 56;
    private static final int PAD = 6;
    // ★色: 背景・枠・見出し・数
    private static final int BACKGROUND = 0xB0201810;
    private static final int FRAME = 0xFFE8C060;
    private static final int TITLE_COLOR = 0xFFFFE8A0;
    private static final int LABEL_COLOR = 0xFFFFFFFF;
    private static final int COUNT_COLOR = 0xFFFFFFFF;
    private static final String[] LABEL_KEYS = {"farm", "pasture", "lumber", "gift"};

    @Nullable
    private static HomeLog.ReportPacket report;
    private static long shownAt = 0L;

    public static void show(HomeLog.ReportPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        report = packet;
        shownAt = mc.level == null ? 0L : mc.level.getGameTime();
    }

    @Override
    public void render(ForgeGui gui, GuiGraphics g, float partialTick, int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        HomeLog.ReportPacket r = report;
        if (r == null || mc.level == null || mc.options.hideGui) {
            return;
        }
        float age = mc.level.getGameTime() - shownAt + partialTick;
        if (age < 0.0F || age > SHOW_TICKS) {
            if (age > SHOW_TICKS) {
                report = null;
            }
            return;
        }
        float alpha = Mth.clamp((SHOW_TICKS - age) / FADE_TICKS, 0.0F, 1.0F) * Mth.clamp(age / 10.0F, 0.0F, 1.0F);
        if (alpha <= 0.02F) {
            return;
        }
        Font font = mc.font;
        int rows = 0;
        int maxItems = 0;
        for (List<ItemStack> row : r.rows) {
            if (!row.isEmpty()) {
                rows++;
                maxItems = Math.max(maxItems, row.size());
            }
        }
        int width = PAD * 2 + LABEL_WIDTH + maxItems * ITEM_WIDTH;
        int height = PAD * 2 + 12 + rows * ROW_HEIGHT;
        int x = (screenWidth - width) / 2;
        int y = TOP;
        int a = (int) (alpha * 255.0F) << 24;
        g.fill(x - 1, y - 1, x + width + 1, y + height + 1, (FRAME & 0x00FFFFFF) | a);
        g.fill(x, y, x + width, y + height, (BACKGROUND & 0x00FFFFFF) | ((int) (alpha * ((BACKGROUND >>> 24) & 0xFF)) << 24));
        if (alpha < 0.25F) {
            return;   // 文字・アイテムは薄く描けないので、消える直前は枠だけ
        }
        Component title = Component.translatable("gui.pikmin_companions_mod.report.title");
        g.drawString(font, title, x + (width - font.width(title)) / 2, y + PAD, (TITLE_COLOR & 0x00FFFFFF) | a, true);
        int ry = y + PAD + 14;
        for (int i = 0; i < r.rows.size(); i++) {
            List<ItemStack> row = r.rows.get(i);
            if (row.isEmpty()) {
                continue;
            }
            Component label = Component.translatable("gui.pikmin_companions_mod.report." + LABEL_KEYS[Math.min(i, LABEL_KEYS.length - 1)]);
            g.drawString(font, label, x + PAD, ry + 5, (LABEL_COLOR & 0x00FFFFFF) | a, true);
            int ix = x + PAD + LABEL_WIDTH;
            for (int k = 0; k < row.size(); k++) {
                g.renderItem(row.get(k), ix, ry);
                String n = "×" + r.counts.get(i).get(k);
                g.drawString(font, n, ix + 17, ry + 5, (COUNT_COLOR & 0x00FFFFFF) | a, true);
                ix += ITEM_WIDTH;
            }
            ry += ROW_HEIGHT;
        }
    }
}
