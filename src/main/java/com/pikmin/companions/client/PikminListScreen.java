package com.pikmin.companions.client;

import java.util.ArrayList;
import java.util.List;

import com.pikmin.companions.PikminNetwork;
import com.pikmin.companions.PikminRoster;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

// ピクミン一覧の画面(インベントリの「ピクミン一覧」タブから開く。ユーザーの指定)。
// 地上に出ている(読みこまれている)自分のピクミンを、名前・色・役職・ベテランの星とポイントで並べる(ポイントの多い順)。
// 開いたとき・REFRESH_TICKS ごとに PikminRoster.RequestPacket で取り直す
public class PikminListScreen extends Screen {

    // ★並べ方
    private static final int PANEL_WIDTH = 460;
    private static final int SIDE_MARGIN = 8;
    private static final int TITLE_Y = 14;
    private static final int HEADER_Y = 36;
    private static final int LIST_Y = 50;
    private static final int ROW_HEIGHT = 12;
    private static final int BOTTOM_MARGIN = 34;
    private static final int BUTTON_HEIGHT = 20;
    private static final int PAGE_BUTTON_WIDTH = 20;
    // ★列の位置(パネルの幅に対する割合): 名前・色・役職・性格・なつき度・ポイント
    private static final float COL_COLOR = 0.27F;
    private static final float COL_ROLE = 0.39F;
    private static final float COL_PERSONALITY = 0.58F;
    private static final float COL_AFFECTION = 0.71F;
    private static final float COL_POINTS = 0.80F;
    // ★なつき度のハートの色
    private static final int HEART_COLOR = 0xFF7090;
    // ★取り直す間かく(tick)
    private static final int REFRESH_TICKS = 40;
    private static final int TEXT_COLOR = 0xFFFFFF;
    private static final int HEADER_COLOR = 0xFFE8A0;
    private static final int HINT_COLOR = 0xAAAAAA;
    private static final int[] STAR_COLORS = {0xD08850, 0xD8E0E8, 0xFFD040};
    // ★マウスを乗せた行の背景の色
    private static final int HOVER_COLOR = 0x40FFFFFF;

    private static List<PikminRoster.Entry> entries = new ArrayList<>();
    private static int version = 0;
    private static boolean received = false;

    private int seenVersion = -1;
    private int left;
    private int panelWidth = PANEL_WIDTH;
    private int page = 0;
    private int ticks = 0;

    public PikminListScreen() {
        super(Component.translatable("gui.pikmin_companions_mod.roster.title"));
    }

    public static void receive(List<PikminRoster.Entry> list) {
        entries = list;
        version++;
        received = true;
    }

    private int pageSize() {
        return Math.max(1, (this.height - LIST_Y - BOTTOM_MARGIN) / ROW_HEIGHT);
    }

    private int pageCount() {
        return Math.max(1, (entries.size() + this.pageSize() - 1) / this.pageSize());
    }

    @Override
    protected void init() {
        if (this.seenVersion < 0) {
            PikminNetwork.CHANNEL.sendToServer(new PikminRoster.RequestPacket());
        }
        this.seenVersion = version;
        this.panelWidth = Math.min(PANEL_WIDTH, this.width - InventoryTabs.CONTENT_LEFT - SIDE_MARGIN);
        this.left = Math.max(InventoryTabs.CONTENT_LEFT, (this.width - this.panelWidth) / 2);
        this.page = Math.min(this.page, this.pageCount() - 1);
        int y = this.height - BOTTOM_MARGIN + 8;
        Button prev = Button.builder(Component.literal("◀"), b -> {
            this.page--;
            this.rebuildWidgets();
        }).bounds(this.left, y, PAGE_BUTTON_WIDTH, BUTTON_HEIGHT).build();
        prev.active = this.page > 0;
        this.addRenderableWidget(prev);
        Button next = Button.builder(Component.literal("▶"), b -> {
            this.page++;
            this.rebuildWidgets();
        }).bounds(this.left + PAGE_BUTTON_WIDTH + 60, y, PAGE_BUTTON_WIDTH, BUTTON_HEIGHT).build();
        next.active = this.page < this.pageCount() - 1;
        this.addRenderableWidget(next);
    }

    @Override
    public void tick() {
        super.tick();
        if (++this.ticks % REFRESH_TICKS == 0) {
            PikminNetwork.CHANNEL.sendToServer(new PikminRoster.RequestPacket());
        }
        if (this.seenVersion != version) {
            this.rebuildWidgets();
        }
    }

    private static Component roleText(PikminRoster.Entry e) {
        return switch (e.role()) {
            case PikminRoster.ROLE_FOLLOWING -> Component.translatable("gui.pikmin_companions_mod.roster.role.following");
            case PikminRoster.ROLE_DISMISSED -> Component.translatable("gui.pikmin_companions_mod.roster.role.dismissed");
            case PikminRoster.ROLE_RESIDENT -> Component.translatable("gui.pikmin_companions_mod.roster.role.resident");
            case PikminRoster.ROLE_FARM -> Component.translatable("gui.pikmin_companions_mod.farm.worker_label", e.site());
            case PikminRoster.ROLE_PASTURE -> Component.translatable("gui.pikmin_companions_mod.pasture.worker_label", e.site());
            default -> Component.translatable("gui.pikmin_companions_mod.lumber.worker_label", e.site());
        };
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        g.drawCenteredString(this.font, this.title, this.width / 2, TITLE_Y, TEXT_COLOR);
        if (!received) {
            g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.roster.loading"), this.left, LIST_Y, HINT_COLOR);
            super.render(g, mouseX, mouseY, partialTick);
            return;
        }
        g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.roster.count", entries.size()),
                this.left, TITLE_Y + 12, HINT_COLOR);
        Component click = Component.translatable("gui.pikmin_companions_mod.roster.click");
        g.drawString(this.font, click, this.left + this.panelWidth - this.font.width(click), TITLE_Y + 12, HINT_COLOR);
        int cColor = this.left + (int) (this.panelWidth * COL_COLOR);
        int cRole = this.left + (int) (this.panelWidth * COL_ROLE);
        int cPoints = this.left + (int) (this.panelWidth * COL_POINTS);
        int cPersonality = this.left + (int) (this.panelWidth * COL_PERSONALITY);
        int cAffection = this.left + (int) (this.panelWidth * COL_AFFECTION);
        g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.roster.col.personality"), cPersonality, HEADER_Y, HEADER_COLOR);
        g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.roster.col.affection"), cAffection, HEADER_Y, HEADER_COLOR);
        g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.roster.col.name"), this.left, HEADER_Y, HEADER_COLOR);
        g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.roster.col.color"), cColor, HEADER_Y, HEADER_COLOR);
        g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.roster.col.role"), cRole, HEADER_Y, HEADER_COLOR);
        g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.roster.col.points"), cPoints, HEADER_Y, HEADER_COLOR);
        if (entries.isEmpty()) {
            g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.roster.none"), this.left, LIST_Y, HINT_COLOR);
        }
        int size = this.pageSize();
        int from = this.page * size;
        int hovered = this.rowAt(mouseX, mouseY);
        for (int i = from; i < Math.min(entries.size(), from + size); i++) {
            PikminRoster.Entry e = entries.get(i);
            int y = LIST_Y + (i - from) * ROW_HEIGHT;
            if (i == hovered) {
                g.fill(this.left - 2, y - 2, this.left + this.panelWidth, y + ROW_HEIGHT - 2, HOVER_COLOR);   // クリックできる行
            }
            MutableComponent name = e.name().copy();
            if (e.veteran() > 0) {
                name.append(Component.literal(" ★").withStyle(s -> s.withColor(STAR_COLORS[Math.min(e.veteran(), STAR_COLORS.length) - 1])));
            }
            g.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                    this.font.substrByWidth(name, cColor - this.left - 6)), this.left, y, TEXT_COLOR);
            g.drawString(this.font, Component.translatable("color.pikmin_companions_mod." + e.color()), cColor, y, TEXT_COLOR);
            g.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                    this.font.substrByWidth(roleText(e), cPersonality - cRole - 4)), cRole, y, TEXT_COLOR);
            if (e.personality() > 0) {
                g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.personality." + e.personality()), cPersonality, y, TEXT_COLOR);
            } else {
                g.drawString(this.font, "-", cPersonality, y, HINT_COLOR);
            }
            g.drawString(this.font, com.pikmin.companions.PikminEntity.affectionHearts(e.affection()), cAffection, y, HEART_COLOR);
            String pts = e.nextPoints() > 0 ? e.points() + " / " + e.nextPoints() : e.points() + " (MAX)";
            g.drawString(this.font, pts, cPoints, y, TEXT_COLOR);
        }
        g.drawCenteredString(this.font, (this.page + 1) + " / " + this.pageCount(),
                this.left + PAGE_BUTTON_WIDTH + 30, this.height - BOTTOM_MARGIN + 14, TEXT_COLOR);
        g.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.roster.hint"),
                this.left + PAGE_BUTTON_WIDTH * 2 + 70, this.height - BOTTOM_MARGIN + 14, HINT_COLOR);
        super.render(g, mouseX, mouseY, partialTick);
    }

    // マウスの下の行の番号(行がなければ -1)
    private int rowAt(double mouseX, double mouseY) {
        if (!received || mouseX < this.left - 2 || mouseX >= this.left + this.panelWidth || mouseY < LIST_Y - 2) {
            return -1;
        }
        int row = (int) ((mouseY - LIST_Y + 2) / ROW_HEIGHT);
        if (row >= this.pageSize()) {
            return -1;
        }
        int i = this.page * this.pageSize() + row;
        return i < entries.size() ? i : -1;
    }

    // 名前(行)をクリック: 画面を閉じて、そのピクミンをしばらく光らせる(ユーザーの指定)
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        int i = this.rowAt(mouseX, mouseY);
        if (button == 0 && i >= 0) {
            PikminNetwork.CHANNEL.sendToServer(new PikminRoster.HighlightPacket(entries.get(i).id()));
            if (this.minecraft != null) {
                this.minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                        net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                this.minecraft.setScreen(null);
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.minecraft != null && this.minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            this.minecraft.setScreen(null);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
