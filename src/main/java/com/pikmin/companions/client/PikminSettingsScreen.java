package com.pikmin.companions.client;

import java.util.ArrayList;
import java.util.List;

import com.pikmin.companions.PikminSettings;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;

// ピクミンの設定の画面(インベントリの「ピクミンの設定」タブから開く)。
// 上に PikminSettings.Option の on/off ボタン(設定を足すと、ボタンも自動で増える)、
// その下に「攻撃する中立mob を選ぶ」「攻撃する友好mob を選ぶ」ボタン(一覧の画面 TargetListScreen を開く)
public class PikminSettingsScreen extends Screen {

    // ★on/off ボタンの大きさと、ならべる間かく
    static final int BUTTON_WIDTH = 240;
    static final int BUTTON_HEIGHT = 20;
    static final int ROW_SPACING = 24;
    // ★タイトルと、1つめのボタンの高さ(画面の上から)
    static final int TITLE_Y = 30;
    static final int FIRST_ROW_Y = 50;
    // ★一覧を開くボタンとの、すきま
    private static final int SECTION_GAP = 10;
    // ★2列にならべるボタンの幅と、列のすきま(一覧を開くボタン・一覧の画面で使う)
    static final int HALF_BUTTON_WIDTH = 150;
    static final int COLUMN_GAP = 8;

    public PikminSettingsScreen() {
        super(Component.translatable("gui.pikmin_companions_mod.pikmin_settings"));
    }

    @Override
    protected void init() {
        int x = (this.width - BUTTON_WIDTH) / 2;
        int y = FIRST_ROW_Y;
        for (PikminSettings.Option option : PikminSettings.Option.values()) {
            Button button = Button.builder(label(option), b -> {
                        PikminSettings.changeFromClient(option, !PikminSettings.getClient(option));
                        b.setMessage(label(option));
                    })
                    .bounds(x, y, BUTTON_WIDTH, BUTTON_HEIGHT)
                    .tooltip(Tooltip.create(Component.translatable(
                            "gui.pikmin_companions_mod.setting." + option.key + ".desc")))
                    .build();
            this.addRenderableWidget(button);
            y += ROW_SPACING;
        }

        // 一覧を開くボタン(2列)
        y += SECTION_GAP;
        int left = (this.width - (HALF_BUTTON_WIDTH * 2 + COLUMN_GAP)) / 2;
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.pikmin_companions_mod.setting.open_neutral_list"),
                        b -> this.minecraft.setScreen(neutralList(this)))
                .bounds(left, y, HALF_BUTTON_WIDTH, BUTTON_HEIGHT).build());
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.pikmin_companions_mod.setting.open_passive_list"),
                        b -> this.minecraft.setScreen(passiveList(this)))
                .bounds(left + HALF_BUTTON_WIDTH + COLUMN_GAP, y, HALF_BUTTON_WIDTH, BUTTON_HEIGHT).build());
    }

    // 「攻撃する中立mob」の一覧の画面
    private static Screen neutralList(Screen parent) {
        List<TargetListScreen.Entry> entries = new ArrayList<>();
        for (String id : PikminSettings.NEUTRAL_MOBS) {
            entries.add(new TargetListScreen.Entry(id,
                    EntityType.byString(id).map(EntityType::getDescription).orElse(Component.literal(id)), null));
        }
        entries.add(new TargetListScreen.Entry(PikminSettings.OTHER_NEUTRAL,
                Component.translatable("gui.pikmin_companions_mod.setting.neutral_other"),
                Component.translatable("gui.pikmin_companions_mod.setting.neutral_other.desc")));
        return new TargetListScreen(parent, Component.translatable("gui.pikmin_companions_mod.setting.neutral_list"),
                PikminSettings.Option.ATTACK_NEUTRAL, entries);
    }

    // 「攻撃する友好mob」の一覧の画面(グループごと。説明に、入っている生き物の名前を出す)
    private static Screen passiveList(Screen parent) {
        List<TargetListScreen.Entry> entries = new ArrayList<>();
        PikminSettings.PASSIVE_GROUPS.forEach((group, ids) -> {
            Component members = Component.empty();
            for (int i = 0; i < ids.size(); i++) {
                if (i > 0) {
                    members = members.copy().append("、");
                }
                String id = ids.get(i);
                members = members.copy().append(
                        EntityType.byString(id).map(EntityType::getDescription).orElse(Component.literal(id)));
            }
            entries.add(new TargetListScreen.Entry(group,
                    Component.translatable("gui.pikmin_companions_mod.setting." + group.replace(':', '.')), members));
        });
        entries.add(new TargetListScreen.Entry(PikminSettings.PASSIVE_OTHER,
                Component.translatable("gui.pikmin_companions_mod.setting.passive.other"),
                Component.translatable("gui.pikmin_companions_mod.setting.passive.other.desc")));
        return new TargetListScreen(parent, Component.translatable("gui.pikmin_companions_mod.setting.passive_list"),
                PikminSettings.Option.ATTACK_PASSIVE, entries);
    }

    // ボタンの文字: 「中立mobも攻撃する: OFF」
    private static Component label(PikminSettings.Option option) {
        return Component.translatable("gui.pikmin_companions_mod.setting." + option.key)
                .append(": ")
                .append(PikminSettings.getClient(option) ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, TITLE_Y, 0xFFFFFF);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    // インベントリのキー(ふつうは E)でも閉じる(インベントリ・バッグなど、ほかのタブの画面と同じ)
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.minecraft != null && this.minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            this.minecraft.setScreen(null);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // 開いていても、ゲームは止めない(インベントリと同じ)
    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
