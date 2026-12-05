package com.pikmin.companions.client;

import java.util.List;

import com.pikmin.companions.LevelingArea;
import com.pikmin.companions.LevelingClientData;
import com.pikmin.companions.PikminNetwork;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

// 整地の設定の画面(インベントリの「整地の設定」タブから開く。ユーザーの指定)。
// ・範囲の大きさの上限(−/+)・届け先(持ち主/チェスト)
// ・予約した範囲の一覧: 番号・作業中か待ちか・大きさ・場所・高さ(−/+)・「先に」(作業中にする)・「削除」
// 中身はサーバーから届く LevelingClientData。届くたびに作り直す(ボタンはサーバーへ LevelingArea.ActionPacket を送る)
public class LevelingScreen extends Screen {

    // ★画面の大きさ・並べ方
    private static final int PANEL_WIDTH = 440;
    // ★画面の右はしとのすきま(幅をちぢめるとき)
    private static final int SIDE_MARGIN = 8;
    private static final int TITLE_Y = 20;
    private static final int TOP_ROW_Y = 40;
    private static final int FILL_ROW_Y = 64;
    private static final int COLLECTOR_ROW_Y = 88;   // 回収役の人数の行
    private static final int LIST_TOP_Y = 136;
    private static final int ROW_SPACING = 24;
    private static final int BUTTON_HEIGHT = 20;
    private static final int SMALL_BUTTON = 20;     // −/+ のボタン
    private static final int HEIGHT_LABEL_WIDTH = 50;
    private static final int ACTION_BUTTON = 44;    // 「先に」「削除」
    private static final int MODE_BUTTON = 64;      // モード(削る/掘り下げ)
    private static final int GAP = 4;
    private static final int TEXT_COLOR = 0xFFFFFF;
    private static final int ACTIVE_COLOR = 0xFFDD55;   // 作業中の範囲の文字(黄色)
    private static final int WAITING_COLOR = 0x99CCFF;  // 待っている範囲の文字(水色。杭の枠の色と同じ)

    private int seenVersion = -1;
    private int left;
    private int panelWidth = PANEL_WIDTH;
    // 一覧の行の文字の幅の上限(ボタンにかからないように、はみ出す分は切る)
    private int rowTextMax = PANEL_WIDTH;
    private int sizeLabelX;
    private int heightRowLabelX;
    private int heightLabelX;
    private int collectorLabelX;

    public LevelingScreen() {
        super(Component.translatable("gui.pikmin_companions_mod.leveling.title"));
    }

    @Override
    protected void init() {
        this.seenVersion = LevelingClientData.getVersion();
        // タブ(画面の左はし)に重ならないように、InventoryTabs.CONTENT_LEFT より右に置く。せまければ幅をちぢめる
        this.panelWidth = Math.min(PANEL_WIDTH, this.width - InventoryTabs.CONTENT_LEFT - SIDE_MARGIN);
        this.left = Math.max(InventoryTabs.CONTENT_LEFT, (this.width - this.panelWidth) / 2);

        // 範囲の大きさの上限: [−] 32×32 [+]
        int x = this.left;
        this.addRenderableWidget(small("−", x, TOP_ROW_Y, LevelingArea.Action.SIZE_DOWN, 0,
                LevelingClientData.getMaxSize() > LevelingArea.MIN_MAX_SIZE));
        this.sizeLabelX = x + SMALL_BUTTON + GAP;
        int plusX = this.sizeLabelX + 150;
        this.addRenderableWidget(small("+", plusX, TOP_ROW_Y, LevelingArea.Action.SIZE_UP, 0,
                LevelingClientData.getMaxSize() < LevelingArea.MAX_MAX_SIZE));

        // 届け先(チェストを決めていなければ押せない)
        BlockPos chest = LevelingClientData.getChest();
        Component delivery = LevelingClientData.isToChest()
                ? Component.translatable("gui.pikmin_companions_mod.leveling.delivery_chest", chest.getX(), chest.getY(), chest.getZ())
                : Component.translatable(chest == null ? "gui.pikmin_companions_mod.leveling.delivery_none"
                        : "gui.pikmin_companions_mod.leveling.delivery_owner");
        Button deliveryButton = Button.builder(delivery, b -> send(LevelingArea.Action.DELIVERY, 0))
                .bounds(plusX + SMALL_BUTTON + GAP * 2, TOP_ROW_Y, this.panelWidth - (plusX + SMALL_BUTTON + GAP * 2 - this.left), BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.leveling.delivery.desc")))
                .build();
        deliveryButton.active = chest != null;
        this.addRenderableWidget(deliveryButton);

        // 埋め立てに使うブロック(押すたびに 自動 → 土 → 丸石 → …)
        net.minecraft.resources.ResourceLocation fill = LevelingClientData.getFillBlock();
        Component fillName = fill == null
                ? Component.translatable("gui.pikmin_companions_mod.leveling.fill_auto")
                : net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(fill).getDescription();
        // 新しい範囲の高さ: [−] 新しい範囲の高さ 8 [+](ユーザーの指定)
        int hd = LevelingClientData.getDefaultHeight();
        this.addRenderableWidget(small("−", this.left, FILL_ROW_Y, LevelingArea.Action.DEFAULT_HEIGHT_DOWN, 0,
                hd > LevelingArea.MIN_HEIGHT));
        this.heightRowLabelX = this.left + SMALL_BUTTON + GAP + 75;
        int hPlusX = this.left + SMALL_BUTTON + GAP + 150;
        this.addRenderableWidget(small("+", hPlusX, FILL_ROW_Y, LevelingArea.Action.DEFAULT_HEIGHT_UP, 0,
                hd < LevelingArea.MAX_HEIGHT));
        int fillX = hPlusX + SMALL_BUTTON + GAP * 2;
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.pikmin_companions_mod.leveling.fill_block", fillName),
                        b -> send(LevelingArea.Action.FILL_BLOCK, 0))
                .bounds(fillX, FILL_ROW_Y, this.left + this.panelWidth - fillX, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.leveling.fill_block.desc")))
                .build());

        // 回収役: [−] 回収役 3匹 [+](ユーザーの指定。0 = 回収役なし)
        int c = LevelingClientData.getCollectors();
        Tooltip collectorTip = Tooltip.create(Component.translatable("gui.pikmin_companions_mod.leveling.collectors.desc"));
        Button cMinus = small("−", this.left, COLLECTOR_ROW_Y, LevelingArea.Action.COLLECTORS_DOWN, 0, c > 0);
        cMinus.setTooltip(collectorTip);
        this.addRenderableWidget(cMinus);
        this.collectorLabelX = this.left + SMALL_BUTTON + GAP + 75;
        Button cPlus = small("+", this.left + SMALL_BUTTON + GAP + 150, COLLECTOR_ROW_Y, LevelingArea.Action.COLLECTORS_UP, 0,
                c < LevelingArea.MAX_COLLECTORS);
        cPlus.setTooltip(collectorTip);
        this.addRenderableWidget(cPlus);

        // 予約した範囲の一覧
        List<LevelingArea.Area> areas = LevelingClientData.getAreas();
        int right = this.left + this.panelWidth;
        for (int i = 0; i < areas.size(); i++) {
            LevelingArea.Area a = areas.get(i);
            int y = LIST_TOP_Y + i * ROW_SPACING;
            int bx = right - ACTION_BUTTON;
            this.addRenderableWidget(Button.builder(Component.translatable("gui.pikmin_companions_mod.leveling.remove"),
                    b -> send(LevelingArea.Action.REMOVE, index(b))).bounds(bx, y, ACTION_BUTTON, BUTTON_HEIGHT).build());
            bx -= ACTION_BUTTON + GAP;
            Button front = Button.builder(Component.translatable("gui.pikmin_companions_mod.leveling.front"),
                    b -> send(LevelingArea.Action.FRONT, index(b))).bounds(bx, y, ACTION_BUTTON, BUTTON_HEIGHT)
                    .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.leveling.front.desc")))
                    .build();
            front.active = i > 0;
            this.addRenderableWidget(front);
            bx -= SMALL_BUTTON + GAP;
            this.addRenderableWidget(small("+", bx, y, LevelingArea.Action.HEIGHT_UP, i, a.height() < LevelingArea.MAX_HEIGHT));
            this.heightLabelX = bx - HEIGHT_LABEL_WIDTH / 2;
            bx -= HEIGHT_LABEL_WIDTH + SMALL_BUTTON;
            this.addRenderableWidget(small("−", bx, y, LevelingArea.Action.HEIGHT_DOWN, i, a.height() > LevelingArea.MIN_HEIGHT));
            bx -= MODE_BUTTON + GAP;
            this.rowTextMax = bx - GAP - this.left;
            this.addRenderableWidget(Button.builder(
                            Component.translatable("gui.pikmin_companions_mod.leveling.mode." + a.mode().name().toLowerCase()),
                            b -> send(LevelingArea.Action.MODE, index(b)))
                    .bounds(bx, y, MODE_BUTTON, BUTTON_HEIGHT)
                    .tooltip(Tooltip.create(Component.translatable(
                            "gui.pikmin_companions_mod.leveling.mode." + a.mode().name().toLowerCase() + ".desc")))
                    .build());
        }
    }

    // −/+ の小さいボタン(何番目の範囲かは、ボタンの位置から決める)
    private Button small(String label, int x, int y, LevelingArea.Action action, int index, boolean active) {
        Button b = Button.builder(Component.literal(label), btn -> send(action, index))
                .bounds(x, y, SMALL_BUTTON, BUTTON_HEIGHT).build();
        b.active = active;
        return b;
    }

    // 一覧のボタンが何番目の範囲のものか(ボタンの高さから)
    private static int index(Button b) {
        return (b.getY() - LIST_TOP_Y) / ROW_SPACING;
    }

    private static void send(LevelingArea.Action action, int index) {
        PikminNetwork.CHANNEL.sendToServer(new LevelingArea.ActionPacket(action, index));
    }

    // サーバーから新しい中身が届いたら、作り直す
    @Override
    public void tick() {
        super.tick();
        if (this.seenVersion != LevelingClientData.getVersion()) {
            this.rebuildWidgets();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, TITLE_Y, TEXT_COLOR);

        int size = LevelingClientData.getMaxSize();
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.pikmin_companions_mod.leveling.max_size", size, size),
                this.sizeLabelX + 75, TOP_ROW_Y + 6, TEXT_COLOR);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.pikmin_companions_mod.leveling.default_height", LevelingClientData.getDefaultHeight()),
                this.heightRowLabelX, FILL_ROW_Y + 6, TEXT_COLOR);
        int collectors = LevelingClientData.getCollectors();
        graphics.drawCenteredString(this.font, collectors > 0
                        ? Component.translatable("gui.pikmin_companions_mod.collectors", collectors)
                        : Component.translatable("gui.pikmin_companions_mod.collectors_none"),
                this.collectorLabelX, COLLECTOR_ROW_Y + 6, TEXT_COLOR);

        List<LevelingArea.Area> areas = LevelingClientData.getAreas();
        graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.leveling.list", areas.size(),
                LevelingArea.MAX_AREAS), this.left, LIST_TOP_Y - 16, TEXT_COLOR);
        if (areas.isEmpty()) {
            graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.leveling.empty"),
                    this.left, LIST_TOP_Y + 6, WAITING_COLOR);
        }
        for (int i = 0; i < areas.size(); i++) {
            LevelingArea.Area a = areas.get(i);
            int y = LIST_TOP_Y + i * ROW_SPACING + 6;
            Component state = Component.translatable(i == 0 ? "gui.pikmin_companions_mod.leveling.active"
                    : "gui.pikmin_companions_mod.leveling.waiting");
            Component rowText = Component.translatable("gui.pikmin_companions_mod.leveling.row", i + 1, state,
                    a.sizeX(), a.sizeZ(), (a.minX() + a.maxX()) / 2, (a.minZ() + a.maxZ()) / 2);
            graphics.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                            this.font.substrByWidth(rowText, Math.max(0, this.rowTextMax))),
                    this.left, y, i == 0 ? ACTIVE_COLOR : WAITING_COLOR);
            graphics.drawCenteredString(this.font, Component.translatable(a.mode() != LevelingArea.Mode.CUT
                            ? "gui.pikmin_companions_mod.leveling.depth" : "gui.pikmin_companions_mod.leveling.height", a.height()),
                    this.heightLabelX, y, TEXT_COLOR);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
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

    // 開いていても、ゲームは止めない
    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
