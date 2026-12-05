package com.pikmin.companions.client;

import java.util.List;

import javax.annotation.Nullable;

import com.pikmin.companions.AreaHeight;
import com.pikmin.companions.FarmClientData;
import com.pikmin.companions.LumberClientData;
import com.pikmin.companions.PastureClientData;
import com.pikmin.companions.PikminNetwork;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

// 畑・牧場・木こりの範囲の高さの画面(ユーザーの指定)。各設定タブの範囲の「高さ」ボタンから開く。
// 下・上の −/+(シフトを押しながらは AreaHeight.STEP_MANY ずつ)と「自動にする」(拠点の高さと同じ)。完了・Esc で前の画面へ。
// 中身は FarmClientData などから毎回読む(ボタンは AreaHeight.SetPacket)
public class AreaHeightScreen extends Screen {

    // ★並べ方
    private static final int TITLE_Y = 20;
    private static final int MODE_Y = 50;
    private static final int RANGE_Y = 64;
    private static final int BELOW_Y = 84;
    private static final int ABOVE_Y = 108;
    private static final int AUTO_Y = 140;
    private static final int DONE_Y = 172;
    private static final int LABEL_WIDTH = 40;
    private static final int SMALL_BUTTON = 20;
    private static final int NUMBER_WIDTH = 40;
    private static final int WIDE_BUTTON = 160;
    private static final int BUTTON_HEIGHT = 20;
    private static final int TEXT_COLOR = 0xFFFFFF;
    private static final int HINT_COLOR = 0xAAAAAA;

    private final Screen parent;
    private final byte kind;
    private final int index;
    private final int color;
    private int seenVersion = -1;

    public AreaHeightScreen(Screen parent, byte kind, int index, Component areaName, int color) {
        super(Component.translatable("gui.pikmin_companions_mod.area_height.title", areaName));
        this.parent = parent;
        this.kind = kind;
        this.index = index;
        this.color = color;
    }

    // 設定タブの範囲の行に置く「高さ」ボタン(押すと、この画面を開く。マウスを乗せると、いまの高さ)
    public static Button button(Screen parent, byte kind, int index, Component areaName, int color,
                                AreaHeight height, int baseY, int x, int y, int w, int h) {
        Component state = Component.translatable(height.manual()
                ? "gui.pikmin_companions_mod.area_height.manual_mode" : "gui.pikmin_companions_mod.area_height.auto_mode");
        return Button.builder(Component.translatable("gui.pikmin_companions_mod.area_height.button"),
                        b -> net.minecraft.client.Minecraft.getInstance().setScreen(new AreaHeightScreen(parent, kind, index, areaName, color)))
                .bounds(x, y, w, h)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.area_height.button.desc", state,
                        height.below(), height.above(), height.yMin(baseY), height.yMax(baseY))))
                .build();
    }

    // いまの範囲の高さと杭の地面の高さ(範囲がなくなっていたら null)
    @Nullable
    private int[] current() {
        switch (this.kind) {
            case AreaHeight.KIND_FARM -> {
                List<com.pikmin.companions.FarmArea.Farm> list = FarmClientData.getFarms();
                if (this.index < list.size()) {
                    com.pikmin.companions.FarmArea.Farm f = list.get(this.index);
                    return pack(f.height(), f.baseY());
                }
            }
            case AreaHeight.KIND_PASTURE -> {
                List<com.pikmin.companions.PastureArea.Pasture> list = PastureClientData.getPastures();
                if (this.index < list.size()) {
                    com.pikmin.companions.PastureArea.Pasture p = list.get(this.index);
                    return pack(p.height(), p.baseY());
                }
            }
            case AreaHeight.KIND_LUMBER -> {
                List<com.pikmin.companions.LumberData.Forest> list = LumberClientData.getForests();
                if (this.index < list.size()) {
                    com.pikmin.companions.LumberData.Forest f = list.get(this.index);
                    return pack(f.height(), f.baseY());
                }
            }
            default -> { }
        }
        return null;
    }

    private static int[] pack(AreaHeight h, int baseY) {
        return new int[]{h.manual() ? 1 : 0, h.below(), h.above(), h.yMin(baseY), h.yMax(baseY)};
    }

    private int version() {
        return switch (this.kind) {
            case AreaHeight.KIND_FARM -> FarmClientData.getVersion();
            case AreaHeight.KIND_PASTURE -> PastureClientData.getVersion();
            default -> LumberClientData.getVersion();
        };
    }

    @Override
    protected void init() {
        this.seenVersion = this.version();
        int[] h = this.current();
        int cx = this.width / 2;
        int rowLeft = cx - (LABEL_WIDTH + SMALL_BUTTON * 2 + NUMBER_WIDTH) / 2 + LABEL_WIDTH;
        if (h != null) {
            Tooltip tip = Tooltip.create(Component.translatable("gui.pikmin_companions_mod.area_height.step.desc",
                    AreaHeight.STEP, AreaHeight.STEP_MANY));
            this.addStepButtons(rowLeft, BELOW_Y, h[1] > AreaHeight.MIN_BELOW || h[0] == 0, h[1] < AreaHeight.MAX_BELOW,
                    AreaHeight.Op.BELOW_DOWN, AreaHeight.Op.BELOW_UP, tip);
            this.addStepButtons(rowLeft, ABOVE_Y, h[2] > AreaHeight.MIN_ABOVE || h[0] == 0, h[2] < AreaHeight.MAX_ABOVE,
                    AreaHeight.Op.ABOVE_DOWN, AreaHeight.Op.ABOVE_UP, tip);
            Button auto = Button.builder(Component.translatable("gui.pikmin_companions_mod.area_height.auto"),
                            b -> this.send(AreaHeight.Op.AUTO, false))
                    .bounds(cx - WIDE_BUTTON / 2, AUTO_Y, WIDE_BUTTON, BUTTON_HEIGHT)
                    .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.area_height.auto.desc"))).build();
            auto.active = h[0] == 1;
            this.addRenderableWidget(auto);
        }
        this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> this.onClose())
                .bounds(cx - WIDE_BUTTON / 2, DONE_Y, WIDE_BUTTON, BUTTON_HEIGHT).build());
    }

    private void addStepButtons(int x, int y, boolean canDown, boolean canUp, AreaHeight.Op down, AreaHeight.Op up, Tooltip tip) {
        Button minus = Button.builder(Component.literal("−"), b -> this.send(down, Screen.hasShiftDown()))
                .bounds(x, y, SMALL_BUTTON, BUTTON_HEIGHT).tooltip(tip).build();
        minus.active = canDown;
        this.addRenderableWidget(minus);
        Button plus = Button.builder(Component.literal("+"), b -> this.send(up, Screen.hasShiftDown()))
                .bounds(x + SMALL_BUTTON + NUMBER_WIDTH, y, SMALL_BUTTON, BUTTON_HEIGHT).tooltip(tip).build();
        plus.active = canUp;
        this.addRenderableWidget(plus);
    }

    private void send(AreaHeight.Op op, boolean many) {
        PikminNetwork.CHANNEL.sendToServer(new AreaHeight.SetPacket(this.kind, this.index, op, many));
    }

    @Override
    public void tick() {
        super.tick();
        if (this.seenVersion != this.version()) {
            this.rebuildWidgets();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        int cx = this.width / 2;
        graphics.drawCenteredString(this.font, this.title, cx, TITLE_Y, this.color);
        int[] h = this.current();
        if (h == null) {
            graphics.drawCenteredString(this.font, Component.translatable("gui.pikmin_companions_mod.area_height.gone"),
                    cx, MODE_Y, HINT_COLOR);
        } else {
            graphics.drawCenteredString(this.font, Component.translatable(h[0] == 1
                    ? "gui.pikmin_companions_mod.area_height.manual_mode" : "gui.pikmin_companions_mod.area_height.auto_mode"),
                    cx, MODE_Y, TEXT_COLOR);
            graphics.drawCenteredString(this.font, Component.translatable("gui.pikmin_companions_mod.area_height.range", h[3], h[4]),
                    cx, RANGE_Y, HINT_COLOR);
            int rowStart = cx - (LABEL_WIDTH + SMALL_BUTTON * 2 + NUMBER_WIDTH) / 2;
            int numberX = rowStart + LABEL_WIDTH + SMALL_BUTTON + NUMBER_WIDTH / 2;
            graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.area_height.below"),
                    rowStart, BELOW_Y + 6, TEXT_COLOR);
            graphics.drawCenteredString(this.font, String.valueOf(h[1]), numberX, BELOW_Y + 6, this.color);
            graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.area_height.above"),
                    rowStart, ABOVE_Y + 6, TEXT_COLOR);
            graphics.drawCenteredString(this.font, String.valueOf(h[2]), numberX, ABOVE_Y + 6, this.color);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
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
}
