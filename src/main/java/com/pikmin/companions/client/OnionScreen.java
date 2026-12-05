package com.pikmin.companions.client;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pikmin.companions.OnionActions;
import com.pikmin.companions.OnionConfirmPacket;
import com.pikmin.companions.OpenOnionScreenPacket;
import com.pikmin.companions.PikminColor;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.PikminNetwork;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import com.pikmin.companions.PikminText;

// オニヨンの出し入れの画面。色ごとに「連れていく数」を選ぶ(色が多いときは、ホイールでスクロール)
public class OnionScreen extends Screen {

    private static final int PANEL_W = 290;
    private static final int HEADER_H = 36;
    private static final int ROW_H = 54;
    private static final int FOOTER_H = 34;

    // 画面の上下に残す余白
    private static final int SCREEN_MARGIN = 4;

    // パネルの画像(24x24。枠の太さ6ドット)
    private static final ResourceLocation PANEL_TEXTURE =
            new ResourceLocation(PikminCompanionsMod.MODID, "textures/gui/onion_panel.png");
    private static final int PANEL_TEX_SIZE = 24;
    private static final int PANEL_BORDER = 6;

    // 色の見本のアイコン(16x16)。土台は色を付けず、球根にだけ色を掛ける
    private static final ResourceLocation ICON_BASE =
            new ResourceLocation(PikminCompanionsMod.MODID, "textures/gui/onion_base.png");
    private static final ResourceLocation ICON_BULB =
            new ResourceLocation(PikminCompanionsMod.MODID, "textures/gui/onion_bulb.png");
    private static final int ICON_SIZE = 16;

    private final OpenOnionScreenPacket data;

    // 色ごとに、いま選んでいる「連れていく数」(最初は、今連れている数)
    private final Map<PikminColor, Integer> amounts = new EnumMap<>(PikminColor.class);

    // このオニヨンで使えない色の連れ歩き数(合計100匹の枠を使っている分)
    private final int otherFollowing;

    private int panelLeft;
    private int panelTop;
    private int panelHeight;

    // ★追加: 色の行が見える部分の高さ・スクロールの量
    private int listHeight;
    private int maxScroll;
    private int scrollY = 0;

    // ★追加: スクロールで動かす、各行のボタン(最初の高さを覚えておく)
    private record RowButton(Button button, int baseY) {
    }

    private final List<RowButton> rowButtons = new ArrayList<>();

    private Button confirmButton;

    public OnionScreen(OpenOnionScreenPacket data) {
        super(placeNameOf(data));
        this.data = data;

        int shownFollowing = 0;
        for (OpenOnionScreenPacket.ColorInfo info : data.getColors()) {
            this.amounts.put(info.color(), info.following());
            shownFollowing += info.following();
        }
        this.otherFollowing = Math.max(0, data.getTotalFollowing() - shownFollowing);
    }

    // 画面の名前。ヒカリだけを扱うときは、ヒカリヅカ
    private static Component placeNameOf(OpenOnionScreenPacket data) {
        if (data.getColors().isEmpty()) {
            return Component.translatable("block.pikmin_companions_mod.onion");
        }
        for (OpenOnionScreenPacket.ColorInfo info : data.getColors()) {
            if (info.color() != PikminColor.GLOW) {
                return Component.translatable("block.pikmin_companions_mod.onion");
            }
        }
        return Component.translatable("block.pikmin_companions_mod.lumiknoll");
    }

    @Override
    protected void init() {
        int rows = this.data.getColors().size();

        // ★変更: パネルの高さは、画面に収まる大きさまで
        int fullList = rows * ROW_H;
        int maxList = Math.max(ROW_H, this.height - SCREEN_MARGIN * 2 - HEADER_H - FOOTER_H);
        this.listHeight = Math.min(fullList, maxList);
        this.maxScroll = Math.max(0, fullList - this.listHeight);
        this.scrollY = Mth.clamp(this.scrollY, 0, this.maxScroll);

        this.panelHeight = HEADER_H + this.listHeight + FOOTER_H;
        this.panelLeft = (this.width - PANEL_W) / 2;
        this.panelTop = (this.height - this.panelHeight) / 2;

        this.rowButtons.clear();

        int index = 0;
        for (OpenOnionScreenPacket.ColorInfo info : this.data.getColors()) {
            PikminColor color = info.color();
            int x = this.panelLeft + 10;
            int y = this.panelTop + HEADER_H + index * ROW_H + 22;   // スクロール前の高さ

            this.addAmountButton(x, y, 30, "-10", color, -10);
            this.addAmountButton(x + 32, y, 26, "-1", color, -1);
            // x+60 〜 x+90 には、選んでいる数を表示する
            this.addAmountButton(x + 92, y, 26, "+1", color, 1);
            this.addAmountButton(x + 120, y, 30, "+10", color, 10);

            index++;
        }

        // 決定ボタン(数が変わっているときだけ押せる)
        this.confirmButton = new OnionButton(
                this.panelLeft + PANEL_W / 2 - 84, this.panelTop + this.panelHeight - 26, 80, 20,
                Component.translatable("gui.pikmin_companions_mod.confirm"), b -> this.sendConfirm());
        this.confirmButton.active = this.hasChange();
        this.addRenderableWidget(this.confirmButton);

        this.addRenderableWidget(new OnionButton(
                this.panelLeft + PANEL_W / 2 + 4, this.panelTop + this.panelHeight - 26, 80, 20,
                Component.translatable("gui.pikmin_companions_mod.close"), b -> this.onClose()));

        this.updateRowButtons();
    }

    private void addAmountButton(int x, int y, int w, String label, PikminColor color, int delta) {
        Button button = new OnionButton(x, y, w, 20, Component.literal(label),
                b -> this.change(color, delta));
        this.addRenderableWidget(button);
        this.rowButtons.add(new RowButton(button, y));
    }

    // ★追加: スクロールの量に合わせて、各行のボタンを動かす。見える範囲の外は隠す
    private void updateRowButtons() {
        int listTop = this.panelTop + HEADER_H;
        int listBottom = listTop + this.listHeight;
        for (RowButton row : this.rowButtons) {
            int y = row.baseY() - this.scrollY;
            row.button().setY(y);
            row.button().visible = y >= listTop && y + 20 <= listBottom;
        }
    }

    // ★追加: マウスホイールでスクロール
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (this.maxScroll > 0) {
            this.scrollY = Mth.clamp(this.scrollY - (int) (delta * 30.0D), 0, this.maxScroll);
            this.updateRowButtons();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    // 選んでいる数を変える。下限・上限・合計100匹の枠に収める
    private void change(PikminColor color, int delta) {
        OpenOnionScreenPacket.ColorInfo info = this.infoOf(color);
        if (info == null) {
            return;
        }
        int current = this.amounts.getOrDefault(color, 0);
        int next = current + delta;

        // 増やすときは、合計100匹の残りの枠までしか増やせない
        if (delta > 0) {
            next = Math.min(next, current + Math.max(0, this.remainingCapacity()));
        }
        this.amounts.put(color, Mth.clamp(next, this.minOf(info), this.maxOf(info)));
    }

    // 下限: 遠くにいる連れ歩き中のピクミンは、しまえない
    private int minOf(OpenOnionScreenPacket.ColorInfo info) {
        return Math.max(0, info.following() - info.nearby());
    }

    // 上限: 今連れている数 + オニヨン内の数
    private int maxOf(OpenOnionScreenPacket.ColorInfo info) {
        return info.following() + info.inOnion();
    }

    private int totalSelected() {
        int sum = 0;
        for (int n : this.amounts.values()) {
            sum += n;
        }
        return sum;
    }

    // 合計100匹まで、あと何匹増やせるか
    private int remainingCapacity() {
        return this.data.getMaxFollowing() - this.otherFollowing - this.totalSelected();
    }

    private OpenOnionScreenPacket.ColorInfo infoOf(PikminColor color) {
        for (OpenOnionScreenPacket.ColorInfo info : this.data.getColors()) {
            if (info.color() == color) {
                return info;
            }
        }
        return null;
    }

    // 選んだ数が、今の連れている数と違うか
    private boolean hasChange() {
        for (OpenOnionScreenPacket.ColorInfo info : this.data.getColors()) {
            if (this.amounts.getOrDefault(info.color(), 0) != info.following()) {
                return true;
            }
        }
        return false;
    }

    // 決定: 選んだ数をサーバーへ送って、画面を閉じる
    private void sendConfirm() {
        if (!this.hasChange()) {
            return;
        }
        PikminNetwork.CHANNEL.sendToServer(
                new OnionConfirmPacket(this.data.getPos(), new EnumMap<>(this.amounts)));
        this.onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        this.confirmButton.active = this.hasChange();

        // パネル(画像)
        this.drawPanel(g, this.panelLeft, this.panelTop, PANEL_W, this.panelHeight);

        g.drawCenteredString(this.font, this.title, this.width / 2, this.panelTop + 8, 0xFFFFFF);

        // ★追加: スクロールできるときのヒント
        if (this.maxScroll > 0) {
            Component hint = Component.translatable("gui.pikmin_companions_mod.scroll_hint");
            g.drawString(this.font, hint,
                    this.panelLeft + PANEL_W - 10 - this.font.width(hint), this.panelTop + 8,
                    0xFF999999, false);
        }

        int after = this.otherFollowing + this.totalSelected();
        g.drawString(this.font,
                Component.translatable("gui.pikmin_companions_mod.followers",
                        this.data.getTotalFollowing(), after, this.data.getMaxFollowing()),
                this.panelLeft + 10, this.panelTop + 22, 0xDDDDDD, false);

        int listTop = this.panelTop + HEADER_H;
        int listBottom = listTop + this.listHeight;

        // ★追加: 色の行は、見える範囲の中だけに描く
        g.enableScissor(this.panelLeft + 4, listTop, this.panelLeft + PANEL_W - 4, listBottom);

        int index = 0;
        for (OpenOnionScreenPacket.ColorInfo info : this.data.getColors()) {
            PikminColor color = info.color();
            int x = this.panelLeft + 10;
            int rowTop = listTop + index * ROW_H - this.scrollY;   // ★変更: スクロール分ずらす
            int selected = this.amounts.getOrDefault(color, 0);

            // 区切り線
            g.fill(this.panelLeft + 6, rowTop, this.panelLeft + PANEL_W - 14, rowTop + 1, 0x40FFFFFF);

            // 色の見本のオニヨンのアイコンと、名前
            int rgb = rgbOf(color);
            RenderSystem.enableBlend();

            // 土台(色を付けない)
            g.blit(ICON_BASE, x, rowTop + 2, 0, 0, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);

            // 球根(その色に塗る)
            g.setColor(((rgb >> 16) & 0xFF) / 255.0F, ((rgb >> 8) & 0xFF) / 255.0F,
                    (rgb & 0xFF) / 255.0F, 1.0F);
            g.blit(ICON_BULB, x, rowTop + 2, 0, 0, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);
            g.setColor(1.0F, 1.0F, 1.0F, 1.0F);   // 色を元に戻す

            g.drawString(this.font, PikminText.colorName(color), x + 20, rowTop + 6, 0xFFFFFF, false);

            // 数の表示(色の名前が長いときは、名前の右までずらす)
            int countX = x + Math.max(40, 20 + this.font.width(PikminText.colorName(color)) + 8);
            g.drawString(this.font,
                    Component.translatable("gui.pikmin_companions_mod.row",
                            this.title, info.inOnion(), info.following()),
                    countX, rowTop + 6, 0xDDDDDD, false);

            // 選んでいる数(ボタンの間)
            g.drawCenteredString(this.font, String.valueOf(selected),
                    x + 75, rowTop + 22 + 6, 0xFFFFFF);

            // 決定したときの変化
            int diff = selected - info.following();
            Component change;
            int changeColor;
            if (diff > 0) {
                change = Component.translatable("gui.pikmin_companions_mod.take_out", diff);
                changeColor = 0xFF8CE68C;
            } else if (diff < 0) {
                change = Component.translatable("gui.pikmin_companions_mod.put_in", -diff);
                changeColor = 0xFFE6C88C;
            } else {
                change = Component.translatable("gui.pikmin_companions_mod.no_change");
                changeColor = 0xFF999999;
            }
            g.drawString(this.font, change, x + 164, rowTop + 22 + 6, changeColor, false);

            // 遠くの連れ歩きは、しまえない
            int far = this.minOf(info);
            if (far > 0) {
                g.drawString(this.font,
                        Component.translatable("gui.pikmin_companions_mod.far_warning", far),
                        x, rowTop + 46, 0xFF999999, false);
            }

            index++;
        }

        g.disableScissor();

        // ★追加: スクロールバー
        if (this.maxScroll > 0) {
            int fullList = this.data.getColors().size() * ROW_H;
            int barX = this.panelLeft + PANEL_W - 11;
            int thumbH = Math.max(12, this.listHeight * this.listHeight / fullList);
            int thumbY = listTop + (this.listHeight - thumbH) * this.scrollY / this.maxScroll;
            g.fill(barX, listTop, barX + 3, listBottom, 0x60000000);
            g.fill(barX, thumbY, barX + 3, thumbY + thumbH, 0xFFA0C890);
        }

        super.render(g, mouseX, mouseY, partialTick);
    }

    // 色の見本に使う色(色を増やしたら、ここにも足す)
    static int rgbOf(PikminColor color) {
        return switch (color) {
            case RED -> 0xFFD32F2F;
            case BLUE -> 0xFF1976D2;
            case YELLOW -> 0xFFFBC02D;
            case ROCK -> 0xFF616161;
            case ICE -> 0xFF4FC3F7;
            case WHITE -> 0xFFEEEEEE;
            case PURPLE -> 0xFFAB47BC;
            case WING -> 0xFFEC407A;
            case GLOW -> 0xFF8DF00C;
            default -> 0xFFAAAAAA;
        };
    }

    // 9分割でパネルを描く。四隅はそのまま、辺と中は伸ばす
    private void drawPanel(GuiGraphics g, int x, int y, int w, int h) {
        final int t = PANEL_TEX_SIZE;
        final int b = PANEL_BORDER;
        final int inner = t - b * 2;   // 画像の中の「伸ばす部分」の大きさ

        RenderSystem.enableBlend();

        // 四隅
        g.blit(PANEL_TEXTURE, x, y, 0, 0, b, b, t, t);
        g.blit(PANEL_TEXTURE, x + w - b, y, t - b, 0, b, b, t, t);
        g.blit(PANEL_TEXTURE, x, y + h - b, 0, t - b, b, b, t, t);
        g.blit(PANEL_TEXTURE, x + w - b, y + h - b, t - b, t - b, b, b, t, t);

        // 上・下の辺(横に伸ばす)
        g.blit(PANEL_TEXTURE, x + b, y, w - b * 2, b, b, 0, inner, b, t, t);
        g.blit(PANEL_TEXTURE, x + b, y + h - b, w - b * 2, b, b, t - b, inner, b, t, t);

        // 左・右の辺(縦に伸ばす)
        g.blit(PANEL_TEXTURE, x, y + b, b, h - b * 2, 0, b, b, inner, t, t);
        g.blit(PANEL_TEXTURE, x + w - b, y + b, b, h - b * 2, t - b, b, b, inner, t, t);

        // 真ん中(縦横に伸ばす)
        g.blit(PANEL_TEXTURE, x + b, y + b, w - b * 2, h - b * 2, b, b, inner, inner, t, t);
    }

    // 画面を開いている間も、ゲームは止めない
    @Override
    public boolean isPauseScreen() {
        return false;
    }
}