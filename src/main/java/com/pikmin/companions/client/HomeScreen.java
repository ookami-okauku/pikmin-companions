package com.pikmin.companions.client;

import com.pikmin.companions.HomeBase;
import com.pikmin.companions.HomeClientData;
import com.pikmin.companions.PikminNetwork;
import com.pikmin.companions.WorkerAssign;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

// 拠点の設定の画面(インベントリの「拠点の設定」タブから開く。ユーザーの指定)。
// 拠点の大きさ・場所・住人と係の数、「住人 +1 / +10 / 全員解除」、拠点の高さ(下・上)、拠点を消す。中身は HomeClientData、ボタンは HomeBase.ActionPacket
public class HomeScreen extends Screen {

    // ★並べ方
    private static final int PANEL_WIDTH = 440;
    private static final int SIDE_MARGIN = 8;
    private static final int TITLE_Y = 20;
    private static final int INFO_Y = 48;
    private static final int RESIDENT_ROW_Y = 72;
    private static final int HEIGHT_ROW_Y = 104;   // 拠点の高さ(下・上 −/+。ユーザーの指定)
    private static final int REMOVE_ROW_Y = 136;
    private static final int HEIGHT_BUTTON_WIDTH = 20;
    private static final int HEIGHT_TEXT_WIDTH = 60;   // 「下 16」「上 32」の文字を書く幅
    private static final int HEIGHT_GROUP_GAP = 16;
    private static final int BUTTON_HEIGHT = 20;
    private static final int LABEL_WIDTH = 70;
    private static final int ADD_ONE_WIDTH = 28;
    private static final int ADD_MANY_WIDTH = 34;
    private static final int RELEASE_WIDTH = 64;
    private static final int REMOVE_WIDTH = 90;
    private static final int GAP = 4;
    private static final int TEXT_COLOR = 0xFFFFFF;
    private static final int HOME_COLOR = 0xEE77AA;   // 拠点の文字(ピンク。拠点の枠の色と同じ)
    private static final int HINT_COLOR = 0xAAAAAA;

    private int seenVersion = -1;
    private int left;
    private int panelWidth = PANEL_WIDTH;

    public HomeScreen() {
        super(Component.translatable("gui.pikmin_companions_mod.home.title"));
    }

    private boolean refreshed = false;

    @Override
    protected void init() {
        if (!this.refreshed) {
            this.refreshed = true;
            send(HomeBase.Action.REFRESH);   // 開いたとき、住人・係の数を数え直してもらう
        }
        this.seenVersion = HomeClientData.getVersion();
        this.panelWidth = Math.min(PANEL_WIDTH, this.width - InventoryTabs.CONTENT_LEFT - SIDE_MARGIN);
        this.left = Math.max(InventoryTabs.CONTENT_LEFT, (this.width - this.panelWidth) / 2);
        if (HomeClientData.getBase() == null) {
            return;
        }
        int x = this.left + LABEL_WIDTH;
        // −10・−1(ユーザーの指定: 係でない住人を連れ歩きに戻す)
        Button minusMany = Button.builder(Component.literal("−" + WorkerAssign.ADD_MANY_COUNT), b -> send(HomeBase.Action.RELEASE_MANY))
                .bounds(x, RESIDENT_ROW_Y, ADD_MANY_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.home.release_many.desc", WorkerAssign.ADD_MANY_COUNT)))
                .build();
        minusMany.active = HomeClientData.getResidents() > 0;
        this.addRenderableWidget(minusMany);
        x += ADD_MANY_WIDTH + GAP;
        Button minusOne = Button.builder(Component.literal("−1"), b -> send(HomeBase.Action.RELEASE_ONE))
                .bounds(x, RESIDENT_ROW_Y, ADD_ONE_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.home.release_one.desc"))).build();
        minusOne.active = HomeClientData.getResidents() > 0;
        this.addRenderableWidget(minusOne);
        x += ADD_ONE_WIDTH + GAP;
        this.addRenderableWidget(Button.builder(Component.literal("+1"), b -> send(HomeBase.Action.ADD_ONE))
                .bounds(x, RESIDENT_ROW_Y, ADD_ONE_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.home.add_one.desc"))).build());
        x += ADD_ONE_WIDTH + GAP;
        this.addRenderableWidget(Button.builder(Component.literal("+" + WorkerAssign.ADD_MANY_COUNT), b -> send(HomeBase.Action.ADD_MANY))
                .bounds(x, RESIDENT_ROW_Y, ADD_MANY_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.home.add_many.desc", WorkerAssign.ADD_MANY_COUNT)))
                .build());
        x += ADD_MANY_WIDTH + GAP;
        Button release = Button.builder(Component.translatable("gui.pikmin_companions_mod.worker.release_all"),
                        b -> send(HomeBase.Action.RELEASE_ALL))
                .bounds(x, RESIDENT_ROW_Y, RELEASE_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.home.release_all.desc"))).build();
        release.active = HomeClientData.getResidents() > 0;
        this.addRenderableWidget(release);
        // 拠点の高さ: [−] 下 N [+]　[−] 上 N [+]
        HomeBase.Base base = HomeClientData.getBase();
        x = this.left + LABEL_WIDTH;
        x = this.addHeightButtons(x, base.below() > HomeBase.MIN_BELOW, base.below() < HomeBase.MAX_BELOW,
                HomeBase.Action.BELOW_DOWN, HomeBase.Action.BELOW_UP, "below");
        this.addHeightButtons(x + HEIGHT_GROUP_GAP, base.above() > HomeBase.MIN_ABOVE, base.above() < HomeBase.MAX_ABOVE,
                HomeBase.Action.ABOVE_DOWN, HomeBase.Action.ABOVE_UP, "above");
        this.addRenderableWidget(Button.builder(Component.translatable("gui.pikmin_companions_mod.home.remove"),
                        b -> send(HomeBase.Action.REMOVE))
                .bounds(this.left, REMOVE_ROW_Y, REMOVE_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.home.remove.desc"))).build());
    }

    // 高さの [−] と [+](あいだに文字を書くすき間)を置いて、次の x を返す
    private int addHeightButtons(int x, boolean canDown, boolean canUp, HomeBase.Action down, HomeBase.Action up, String key) {
        Button minus = Button.builder(Component.literal("−"), b -> send(down))
                .bounds(x, HEIGHT_ROW_Y, HEIGHT_BUTTON_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.home." + key + ".desc", HomeBase.HEIGHT_STEP)))
                .build();
        minus.active = canDown;
        this.addRenderableWidget(minus);
        x += HEIGHT_BUTTON_WIDTH + HEIGHT_TEXT_WIDTH;
        Button plus = Button.builder(Component.literal("+"), b -> send(up))
                .bounds(x, HEIGHT_ROW_Y, HEIGHT_BUTTON_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.home." + key + ".desc", HomeBase.HEIGHT_STEP)))
                .build();
        plus.active = canUp;
        this.addRenderableWidget(plus);
        return x + HEIGHT_BUTTON_WIDTH;
    }

    private static void send(HomeBase.Action action) {
        PikminNetwork.CHANNEL.sendToServer(new HomeBase.ActionPacket(action));
    }

    @Override
    public void tick() {
        super.tick();
        if (this.seenVersion != HomeClientData.getVersion()) {
            this.rebuildWidgets();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, TITLE_Y, TEXT_COLOR);
        HomeBase.Base base = HomeClientData.getBase();
        if (base == null) {
            graphics.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                            this.font.substrByWidth(Component.translatable("gui.pikmin_companions_mod.home.none"), this.panelWidth)),
                    this.left, INFO_Y, HINT_COLOR);
        } else {
            graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.home.info", base.sizeX(), base.sizeZ(),
                    (base.minX() + base.maxX()) / 2, (base.minZ() + base.maxZ()) / 2)
                    .append("　").append(Component.translatable("gui.pikmin_companions_mod.home.counts",
                            HomeClientData.getResidents(), HomeClientData.getWorkers())), this.left, INFO_Y, HOME_COLOR);
            graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.home.residents", HomeClientData.getResidents()),
                    this.left, RESIDENT_ROW_Y + 6, TEXT_COLOR);
            // 拠点の高さ
            graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.home.height"),
                    this.left, HEIGHT_ROW_Y + 6, TEXT_COLOR);
            int belowX = this.left + LABEL_WIDTH + HEIGHT_BUTTON_WIDTH;
            int aboveX = belowX + HEIGHT_TEXT_WIDTH + HEIGHT_BUTTON_WIDTH + HEIGHT_GROUP_GAP + HEIGHT_BUTTON_WIDTH;
            graphics.drawCenteredString(this.font, Component.translatable("gui.pikmin_companions_mod.home.below", base.below()),
                    belowX + HEIGHT_TEXT_WIDTH / 2, HEIGHT_ROW_Y + 6, HOME_COLOR);
            graphics.drawCenteredString(this.font, Component.translatable("gui.pikmin_companions_mod.home.above", base.above()),
                    aboveX + HEIGHT_TEXT_WIDTH / 2, HEIGHT_ROW_Y + 6, HOME_COLOR);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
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
