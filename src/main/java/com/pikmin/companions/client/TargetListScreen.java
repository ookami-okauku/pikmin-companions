package com.pikmin.companions.client;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import com.pikmin.companions.PikminSettings;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

// 「攻撃する中立mob / 友好mob」の一覧の画面(ピクミンの設定の画面から開く)。
// 1つずつ「攻撃する / 攻撃しない」を選べる(2列)。もとになる設定(gate)が off の間は押せない。
// 「完了」か Esc で、ピクミンの設定の画面に戻る
public class TargetListScreen extends Screen {

    // 一覧の1行: 覚えるときの名前・ボタンの名前・マウスを乗せたときの説明(なければ null)
    public record Entry(String id, Component name, @Nullable Component description) {
    }

    // ★見出しから、一覧までのすきま
    private static final int LIST_TOP_GAP = 20;

    private final Screen parent;
    private final PikminSettings.Option gate;
    private final List<Entry> entries;
    private final List<Button> buttons = new ArrayList<>();

    public TargetListScreen(Screen parent, Component title, PikminSettings.Option gate, List<Entry> entries) {
        super(title);
        this.parent = parent;
        this.gate = gate;
        this.entries = entries;
    }

    @Override
    protected void init() {
        this.buttons.clear();
        boolean on = PikminSettings.getClient(this.gate);
        int width = PikminSettingsScreen.HALF_BUTTON_WIDTH;
        int gap = PikminSettingsScreen.COLUMN_GAP;
        int left = (this.width - (width * 2 + gap)) / 2;
        int top = PikminSettingsScreen.TITLE_Y + LIST_TOP_GAP;
        for (int i = 0; i < this.entries.size(); i++) {
            Entry entry = this.entries.get(i);
            int bx = left + (i % 2) * (width + gap);
            int by = top + (i / 2) * PikminSettingsScreen.ROW_SPACING;
            Button button = Button.builder(label(entry), b -> {
                        PikminSettings.changeExcludedFromClient(entry.id(), !PikminSettings.isExcludedClient(entry.id()));
                        b.setMessage(label(entry));
                    })
                    .bounds(bx, by, width, PikminSettingsScreen.BUTTON_HEIGHT)
                    .build();
            if (entry.description() != null) {
                button.setTooltip(Tooltip.create(entry.description()));
            }
            button.active = on;
            this.addRenderableWidget(button);
            this.buttons.add(button);
        }

        // 完了(ピクミンの設定の画面に戻る)
        int rows = (this.entries.size() + 1) / 2;
        int doneY = top + rows * PikminSettingsScreen.ROW_SPACING + 8;
        this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> this.onClose())
                .bounds((this.width - PikminSettingsScreen.BUTTON_WIDTH) / 2, doneY,
                        PikminSettingsScreen.BUTTON_WIDTH, PikminSettingsScreen.BUTTON_HEIGHT)
                .build());
    }

    // ボタンの文字: 「家畜: 攻撃する」
    private static Component label(Entry entry) {
        return entry.name().copy().append(": ").append(Component.translatable(
                PikminSettings.isExcludedClient(entry.id())
                        ? "gui.pikmin_companions_mod.setting.neutral_skip"
                        : "gui.pikmin_companions_mod.setting.neutral_attack"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, PikminSettingsScreen.TITLE_Y, 0xFFFFFF);
        if (!PikminSettings.getClient(this.gate)) {
            // もとになる設定が off のときの、お知らせ
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.pikmin_companions_mod.setting.list_disabled"),
                    this.width / 2, PikminSettingsScreen.TITLE_Y + 10, 0xA0A0A0);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    // インベントリのキー(ふつうは E): 設定の画面にも戻らず、ぜんぶ閉じる
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.minecraft != null && this.minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            this.minecraft.setScreen(null);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // Esc・完了: ピクミンの設定の画面に戻る
    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
