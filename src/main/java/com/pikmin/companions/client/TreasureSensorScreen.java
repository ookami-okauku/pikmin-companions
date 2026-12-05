package com.pikmin.companions.client;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import com.pikmin.companions.TreasureSensorItem;
import com.pikmin.companions.TreasureSensorSettings;
import com.pikmin.companions.TreasureTargets;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

// お宝センサーの設定の画面(インベントリの「お宝センサー」タブから開く)。
// 探知の on/off・カテゴリ(鉱石/ピクミン)・探知対象を選ぶ。選んでいるものは金色の枠で囲む。
// 設定はプレイヤーごと(TreasureSensorSettings、ユーザーの指定)。センサーを持っていないときは、ボタンを押せない
public class TreasureSensorScreen extends Screen {

    // ★on/off ボタン・カテゴリのボタンの大きさ
    private static final int WIDE_BUTTON_WIDTH = 240;
    private static final int HALF_BUTTON_WIDTH = 118;
    private static final int BUTTON_HEIGHT = 20;
    // ★探知対象のボタン(アイコン+名前)の大きさと、列の数・すきま
    private static final int CELL_WIDTH = 124;
    private static final int CELL_HEIGHT = 20;
    private static final int COLUMNS = 3;
    // ★画面のはしに残すすきま(左のタブと重ならないように)。入らないときは列を1つずつ減らす
    private static final int SIDE_MARGIN = 30;
    private static final int CELL_GAP = 4;
    // ★たての間かく(タイトル → on/off → カテゴリ → 対象の一覧 → いまの対象 → 戻るボタン)
    private static final int TITLE_TO_FIRST = 16;
    private static final int ROW_SPACING = 26;
    private static final int GRID_ROW_SPACING = 22;
    private static final int GRID_TO_CURRENT = 8;
    private static final int CURRENT_TO_BACK = 16;
    private static final int ICON_SIZE = 16;
    // ★選んでいるものの、枠と背景の色(金色。センサーの絵に合わせる)
    private static final int SELECT_FRAME = 0xFFF0C040;
    private static final int SELECT_FILL = 0x40F0C040;
    // ★文字の色
    private static final int TEXT_WHITE = 0xFFFFFF;
    private static final int TEXT_GOLD = 0xF0C040;
    private static final int TEXT_RED = 0xFF5555;

    private TreasureTargets.Category category = TreasureTargets.Category.ORE;
    private boolean categoryChosen = false;

    private Button toggleButton;
    private final List<Button> controls = new ArrayList<>();
    private int currentY;

    public TreasureSensorScreen() {
        super(Component.translatable("gui.pikmin_companions_mod.sensor.title"));
    }

    // センサーを持っているか(なくしたら、設定を変えられない)
    private boolean hasSensor() {
        return this.minecraft != null && this.minecraft.player != null
                && TreasureSensorItem.hasAny(this.minecraft.player);
    }

    @Override
    protected void init() {
        this.controls.clear();
        if (!this.categoryChosen) {
            TreasureTargets.Target current = TreasureSensorSettings.getTargetClient();
            if (current != null) {
                this.category = current.category;   // いまの対象のカテゴリから見せる
            }
        }

        int cols = COLUMNS;
        while (cols > 1 && CELL_WIDTH * cols + CELL_GAP * (cols - 1) + SIDE_MARGIN * 2 > this.width) {
            cols--;
        }
        int rows = 0;
        for (TreasureTargets.Category c : TreasureTargets.Category.values()) {
            rows = Math.max(rows, (TreasureTargets.inCategory(c).size() + cols - 1) / cols);
        }
        int totalHeight = TITLE_TO_FIRST + ROW_SPACING * 2 + rows * GRID_ROW_SPACING
                + GRID_TO_CURRENT + CURRENT_TO_BACK + BUTTON_HEIGHT + this.font.lineHeight;
        int top = Math.max(4, (this.height - totalHeight) / 2);   // 画面が小さくても上からはみ出さない
        int center = this.width / 2;
        int y = top + TITLE_TO_FIRST;

        // 探知の on/off
        this.toggleButton = Button.builder(this.toggleLabel(), b -> {
                    if (this.hasSensor()) {
                        this.send(!TreasureSensorSettings.isEnabledClient(), TreasureSensorSettings.getTargetClient());
                    }
                })
                .bounds(center - WIDE_BUTTON_WIDTH / 2, y, WIDE_BUTTON_WIDTH, BUTTON_HEIGHT).build();
        this.addRenderableWidget(this.toggleButton);
        this.controls.add(this.toggleButton);
        y += ROW_SPACING;

        // カテゴリ(画面の中だけで切りかえる)
        TreasureTargets.Category[] categories = TreasureTargets.Category.values();
        int catWidth = HALF_BUTTON_WIDTH * categories.length + CELL_GAP * (categories.length - 1);
        int cx = center - catWidth / 2;
        for (TreasureTargets.Category c : categories) {
            Button b = new FramedButton(cx, y, HALF_BUTTON_WIDTH, BUTTON_HEIGHT,
                    Component.translatable("gui.pikmin_companions_mod.sensor.category." + c.key), null,
                    btn -> {
                        this.category = c;
                        this.categoryChosen = true;
                        this.rebuildWidgets();
                    }, () -> this.category == c);
            this.addRenderableWidget(b);
            this.controls.add(b);
            cx += HALF_BUTTON_WIDTH + CELL_GAP;
        }
        y += ROW_SPACING;

        // 探知対象(アイコン+名前)。もう一度押すと、選ぶのをやめる
        int gridWidth = CELL_WIDTH * cols + CELL_GAP * (cols - 1);
        int left = center - gridWidth / 2;
        List<TreasureTargets.Target> targets = TreasureTargets.inCategory(this.category);
        for (int i = 0; i < targets.size(); i++) {
            TreasureTargets.Target t = targets.get(i);
            int bx = left + (i % cols) * (CELL_WIDTH + CELL_GAP);
            int by = y + (i / cols) * GRID_ROW_SPACING;
            Button b = new FramedButton(bx, by, CELL_WIDTH, CELL_HEIGHT, t.name(), t.icon(), btn -> {
                if (this.hasSensor()) {
                    TreasureTargets.Target now = TreasureSensorSettings.getTargetClient();
                    this.send(TreasureSensorSettings.isEnabledClient(), now == t ? null : t);
                }
            }, () -> TreasureSensorSettings.getTargetClient() == t);
            this.addRenderableWidget(b);
            this.controls.add(b);
        }
        y += rows * GRID_ROW_SPACING + GRID_TO_CURRENT;
        this.currentY = y;
        y += this.font.lineHeight + CURRENT_TO_BACK;

        // インベントリに戻る
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.pikmin_companions_mod.sensor.back"),
                        b -> InventoryTabs.openInventory())
                .bounds(center - WIDE_BUTTON_WIDTH / 2, y, WIDE_BUTTON_WIDTH, BUTTON_HEIGHT).build());
        this.updateActive();
    }

    // サーバーへ送る(画面の表示は、すぐ変わる)
    private void send(boolean enabled, @Nullable TreasureTargets.Target target) {
        TreasureSensorSettings.changeFromClient(enabled, target);
        this.toggleButton.setMessage(this.toggleLabel());
    }

    private Component toggleLabel() {
        boolean on = TreasureSensorSettings.isEnabledClient();
        return Component.translatable("gui.pikmin_companions_mod.sensor.enabled")
                .append(": ").append(on ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
    }

    // センサーがなくなったら、設定のボタンを押せなくする
    private void updateActive() {
        boolean has = this.hasSensor();
        for (Button b : this.controls) {
            b.active = has;
        }
    }

    @Override
    public void tick() {
        super.tick();
        this.updateActive();
        this.toggleButton.setMessage(this.toggleLabel());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        int center = this.width / 2;
        int top = this.toggleButton.getY() - TITLE_TO_FIRST;
        graphics.drawCenteredString(this.font, this.title, center, top + 2, TEXT_GOLD);
        super.render(graphics, mouseX, mouseY, partialTick);

        Component line;
        int color;
        if (!this.hasSensor()) {
            line = Component.translatable("gui.pikmin_companions_mod.sensor.missing");
            color = TEXT_RED;
        } else {
            TreasureTargets.Target t = TreasureSensorSettings.getTargetClient();
            line = Component.translatable("gui.pikmin_companions_mod.sensor.current",
                    t == null ? Component.translatable("gui.pikmin_companions_mod.sensor.none") : t.name());
            color = TEXT_WHITE;
        }
        graphics.drawCenteredString(this.font, line, center, this.currentY, color);
    }

    // インベントリのキー(ふつうは E)でも閉じる(ほかのタブの画面と同じ)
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

    // 選んでいると金色の枠で囲むボタン(アイコンがあれば、左にアイコン、右に名前)
    private static class FramedButton extends Button {
        @Nullable
        private final ItemStack icon;
        private final java.util.function.BooleanSupplier selected;

        FramedButton(int x, int y, int w, int h, Component name, @Nullable ItemStack icon, OnPress onPress,
                     java.util.function.BooleanSupplier selected) {
            super(x, y, w, h, name, onPress, DEFAULT_NARRATION);
            this.icon = icon;
            this.selected = selected;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(graphics, mouseX, mouseY, partialTick);
            if (this.selected.getAsBoolean()) {
                int x0 = this.getX();
                int y0 = this.getY();
                int x1 = x0 + this.getWidth();
                int y1 = y0 + this.getHeight();
                graphics.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, SELECT_FILL);
                graphics.fill(x0, y0, x1, y0 + 1, SELECT_FRAME);
                graphics.fill(x0, y1 - 1, x1, y1, SELECT_FRAME);
                graphics.fill(x0, y0, x0 + 1, y1, SELECT_FRAME);
                graphics.fill(x1 - 1, y0, x1, y1, SELECT_FRAME);
            }
        }

        @Override
        public void renderString(GuiGraphics graphics, Font font, int color) {
            if (this.icon == null) {
                super.renderString(graphics, font, color);
                return;
            }
            int ix = this.getX() + 2;
            int iy = this.getY() + (this.getHeight() - ICON_SIZE) / 2;
            graphics.renderItem(this.icon, ix, iy);
            int textX = ix + ICON_SIZE + 3;
            renderScrollingString(graphics, font, this.getMessage(), textX, this.getY(),
                    this.getX() + this.getWidth() - 2, this.getY() + this.getHeight(), color);
        }
    }
}
