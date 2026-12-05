package com.pikmin.companions.client;

import java.util.List;

import com.pikmin.companions.LumberData;
import com.pikmin.companions.LumberClientData;
import com.pikmin.companions.PikminNetwork;

import com.pikmin.companions.PikminEntity;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

// 木こりの設定の画面(インベントリの「木こりの設定」タブから開く。ユーザーの指定: 苗木を植えるかを ON/OFF)。
// 範囲の一覧(番号・大きさ・場所・チェストがあるか・係の数)・苗木を植える(ON/OFF)・削除。
// 画面の高さに合わせた数(最大 MAX_PAGE_SIZE)ずつのページ。範囲ごとに2行目で係のまとめて任命・解除(WorkerButtons)。中身はサーバーから届く LumberClientData、ボタンは LumberData.ActionPacket
public class LumberScreen extends Screen {

    // ★画面の大きさ・並べ方
    private static final int PANEL_WIDTH = 440;
    // ★画面の右はしとのすきま(幅をちぢめるとき)
    private static final int SIDE_MARGIN = 8;
    private static final int TITLE_Y = 20;
    private static final int LIST_TOP_Y = 56;
    private static final int ROW_SPACING = 24;
    private static final int BUTTON_HEIGHT = 20;
    private static final int CROP_BUTTON = 110;
    // ★回収役の −/+ と、その間の文字の幅
    private static final int SMALL_BUTTON = 20;
    private static final int COLLECTOR_TEXT_WIDTH = 56;
    private static final int REMOVE_BUTTON = 44;
    private static final int HEIGHT_BUTTON = 40;   // 「高さ」(範囲の高さの画面を開く。ユーザーの指定)
    private static final int PAGE_BUTTON = 20;
    private static final int GAP = 4;
    // ★1ページに出す範囲の数
    private static final int MAX_PAGE_SIZE = 8;
    // ★範囲1つぶんの高さ(1行目 = 範囲・ボタン、2行目 = 係の数と「+1」「+10」「全員解除」)と、下のページ切りかえのぶん
    private static final int ENTRY_HEIGHT = ROW_SPACING + 22;
    private static final int BOTTOM_SPACE = 30;
    private static final int TEXT_COLOR = 0xFFFFFF;
    private static final int FARM_COLOR = 0xCC9966;   // 範囲の文字(茶色。範囲の枠の色と同じ)
    private static final int HINT_COLOR = 0xAAAAAA;

    private static int page = 0;   // 開き直しても同じページ
    private int seenVersion = -1;
    private int seenStorageVersion = -1;   // 倉庫のつながりが変わったらボタンを作り直す
    private int left;
    private int panelWidth = PANEL_WIDTH;
    private int pageSize = MAX_PAGE_SIZE;   // 1ページの範囲の数(画面の高さに合わせる)

    public LumberScreen() {
        super(Component.translatable("gui.pikmin_companions_mod.lumber.title"));
    }

    @Override
    protected void init() {
        this.seenStorageVersion = com.pikmin.companions.StorageClientData.getVersion();
        this.seenVersion = LumberClientData.getVersion();
        // タブ(画面の左はし)に重ならないように、InventoryTabs.CONTENT_LEFT より右に置く。せまければ幅をちぢめる
        this.panelWidth = Math.min(PANEL_WIDTH, this.width - InventoryTabs.CONTENT_LEFT - SIDE_MARGIN);
        this.left = Math.max(InventoryTabs.CONTENT_LEFT, (this.width - this.panelWidth) / 2);
        this.pageSize = Math.max(1, Math.min(MAX_PAGE_SIZE, (this.height - LIST_TOP_Y - BOTTOM_SPACE) / ENTRY_HEIGHT));
        List<LumberData.Forest> forests = LumberClientData.getForests();
        int pages = Math.max(1, (forests.size() + this.pageSize - 1) / this.pageSize);
        page = Math.max(0, Math.min(page, pages - 1));

        int right = this.left + this.panelWidth;
        for (int row = 0; row < this.pageSize; row++) {
            int i = page * this.pageSize + row;
            if (i >= forests.size()) {
                break;
            }
            LumberData.Forest f = forests.get(i);
            int y = LIST_TOP_Y + row * ENTRY_HEIGHT;
            final int index = i;
            // 2行目: 係のまとめて任命・解除(ユーザーの指定)
            WorkerButtons.addStorage(this::addRenderableWidget, PikminEntity.WORK_LUMBER, index, f.id(),
                    new int[]{f.minX(), f.minZ(), f.maxX(), f.maxZ()}, this.left, right, y + ROW_SPACING);
            WorkerButtons.add(this::addRenderableWidget, PikminEntity.WORK_LUMBER, index, this.left, y + ROW_SPACING,
                    LumberClientData.getWorkers(i));
            this.addRenderableWidget(Button.builder(Component.translatable("gui.pikmin_companions_mod.farm.remove"),
                    b -> send(LumberData.Action.REMOVE, index)).bounds(right - REMOVE_BUTTON, y, REMOVE_BUTTON, BUTTON_HEIGHT).build());
            // 苗木を植える: ON/OFF(初めは OFF。ユーザーの指定)
            this.addRenderableWidget(Button.builder(Component.translatable(f.replant()
                                    ? "gui.pikmin_companions_mod.lumber.replant_on" : "gui.pikmin_companions_mod.lumber.replant_off"),
                            b -> send(LumberData.Action.REPLANT, index))
                    .bounds(right - REMOVE_BUTTON - GAP - CROP_BUTTON, y, CROP_BUTTON, BUTTON_HEIGHT)
                    .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.lumber.replant.desc")))
                    .build());
            // 回収役: [−] 回収役 3 [+](ユーザーの指定。0 = 回収役なし)
            int cPlusX = right - REMOVE_BUTTON - GAP - CROP_BUTTON - GAP - SMALL_BUTTON;
            int cMinusX = cPlusX - COLLECTOR_TEXT_WIDTH - SMALL_BUTTON;
            int c = LumberClientData.getCollectors(i);
            Tooltip collectorTip = Tooltip.create(Component.translatable("gui.pikmin_companions_mod.lumber.collectors.desc"));
            Button cMinus = Button.builder(Component.literal("−"), b -> send(LumberData.Action.COLLECTORS_DOWN, index))
                    .bounds(cMinusX, y, SMALL_BUTTON, BUTTON_HEIGHT).tooltip(collectorTip).build();
            cMinus.active = c > 0;
            this.addRenderableWidget(cMinus);
            Button cPlus = Button.builder(Component.literal("+"), b -> send(LumberData.Action.COLLECTORS_UP, index))
                    .bounds(cPlusX, y, SMALL_BUTTON, BUTTON_HEIGHT).tooltip(collectorTip).build();
            cPlus.active = c < LumberData.MAX_COLLECTORS;
            this.addRenderableWidget(cPlus);
            this.addRenderableWidget(AreaHeightScreen.button(this, com.pikmin.companions.AreaHeight.KIND_LUMBER, index,
                    Component.translatable("gui.pikmin_companions_mod.storage.area_lumber", i + 1), FARM_COLOR, f.height(), f.baseY(),
                    cMinusX - GAP - HEIGHT_BUTTON, y, HEIGHT_BUTTON, BUTTON_HEIGHT));
        }

        // ページの切りかえ(2ページ以上のとき)
        if (pages > 1) {
            int y = LIST_TOP_Y + this.pageSize * ENTRY_HEIGHT + 4;
            Button prev = Button.builder(Component.literal("◀"), b -> {
                page--;
                this.rebuildWidgets();
            }).bounds(this.width / 2 - 40 - PAGE_BUTTON, y, PAGE_BUTTON, BUTTON_HEIGHT).build();
            prev.active = page > 0;
            this.addRenderableWidget(prev);
            Button next = Button.builder(Component.literal("▶"), b -> {
                page++;
                this.rebuildWidgets();
            }).bounds(this.width / 2 + 40, y, PAGE_BUTTON, BUTTON_HEIGHT).build();
            next.active = page < pages - 1;
            this.addRenderableWidget(next);
        }
    }

    private static void send(LumberData.Action action, int index) {
        PikminNetwork.CHANNEL.sendToServer(new LumberData.ActionPacket(action, index));
    }

    @Override
    public void tick() {
        super.tick();
        if (this.seenVersion != LumberClientData.getVersion()
                || this.seenStorageVersion != com.pikmin.companions.StorageClientData.getVersion()) {
            this.rebuildWidgets();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, TITLE_Y, TEXT_COLOR);
        List<LumberData.Forest> forests = LumberClientData.getForests();
        graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.lumber.list", forests.size(),
                LumberData.MAX_FORESTS), this.left, LIST_TOP_Y - 16, TEXT_COLOR);
        if (forests.isEmpty()) {
            graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.lumber.empty"),
                    this.left, LIST_TOP_Y + 6, HINT_COLOR);
        }
        for (int row = 0; row < this.pageSize; row++) {
            int i = page * this.pageSize + row;
            if (i >= forests.size()) {
                break;
            }
            LumberData.Forest f = forests.get(i);
            int y = LIST_TOP_Y + row * ENTRY_HEIGHT + 6;
            Component chest = com.pikmin.companions.StorageClientData.destination(PikminEntity.WORK_LUMBER, f.id(), f.chest() != null);
            Component rowText = Component.translatable("gui.pikmin_companions_mod.lumber.row", i + 1,
                    f.sizeX(), f.sizeZ(), (f.minX() + f.maxX()) / 2, (f.minZ() + f.maxZ()) / 2, chest)
                    .append(com.pikmin.companions.HomeClientData.stoppedSuffix(f.minX(), f.minZ(), f.maxX(), f.maxZ()));
            // ボタンにかからないように、はみ出す分は切る
            int max = this.panelWidth - REMOVE_BUTTON - CROP_BUTTON - GAP * 3 - SMALL_BUTTON * 2 - COLLECTOR_TEXT_WIDTH - GAP
                    - HEIGHT_BUTTON - GAP;
            int collectors = LumberClientData.getCollectors(i);
            int cTextX = this.left + this.panelWidth - REMOVE_BUTTON - GAP - CROP_BUTTON - GAP - SMALL_BUTTON - COLLECTOR_TEXT_WIDTH / 2;
            graphics.drawCenteredString(this.font, collectors > 0
                            ? Component.translatable("gui.pikmin_companions_mod.collectors_short", collectors)
                            : Component.translatable("gui.pikmin_companions_mod.collectors_short_none"),
                    cTextX, y, TEXT_COLOR);
            graphics.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                            this.font.substrByWidth(rowText, Math.max(0, max))),
                    this.left, y, FARM_COLOR);
            WorkerButtons.drawLabel(graphics, this.font, this.left, y - 6 + ROW_SPACING, LumberClientData.getWorkers(i));
        }
        int pages = Math.max(1, (forests.size() + this.pageSize - 1) / this.pageSize);
        if (pages > 1) {
            graphics.drawCenteredString(this.font, (page + 1) + " / " + pages, this.width / 2,
                    LIST_TOP_Y + this.pageSize * ENTRY_HEIGHT + 10, TEXT_COLOR);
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

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
