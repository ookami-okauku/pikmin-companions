package com.pikmin.companions.client;

import java.util.List;

import com.pikmin.companions.PastureArea;
import com.pikmin.companions.PastureClientData;
import com.pikmin.companions.PikminNetwork;

import com.pikmin.companions.PikminEntity;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

// 家畜の設定の画面(インベントリの「家畜の設定」タブから開く。ユーザーの指定)。
// 牧場ごとに: 1行目 = 番号・大きさ・場所・チェストがあるか・「削除」、その下 = 動物の種類ごとの上限(名前 [−] 数 [+])。
// 種類の並べ方は、名前の長さを測って決める。4種類が1行に入らなければ2種類ずつ2行(ユーザーの指定: 文字とボタンがかぶっていた)。
// 1ページの牧場の数も、画面の高さに合わせる。中身はサーバーから届く PastureClientData、ボタンは PastureArea.ActionPacket
public class LivestockScreen extends Screen {

    // ★画面の大きさ・並べ方
    private static final int PANEL_WIDTH = 440;
    private static final int SIDE_MARGIN = 8;
    private static final int TITLE_Y = 20;
    private static final int LIST_TOP_Y = 56;
    private static final int LINE_SPACING = 22;
    private static final int ENTRY_GAP = 6;        // 牧場どうしのすきま
    private static final int BUTTON_HEIGHT = 20;
    private static final int SMALL_BUTTON = 20;
    private static final int NUMBER_WIDTH = 22;    // −と+の間の数の幅
    private static final int LABEL_GAP = 4;        // 名前と−のすきま
    private static final int COLUMN_GAP = 12;      // 種類どうしのすきま
    private static final int REMOVE_BUTTON = 44;
    private static final int HEIGHT_BUTTON = 40;   // 「高さ」(範囲の高さの画面を開く。ユーザーの指定)
    private static final int CULL_BUTTON = 110;    // 「肉にする: ON/OFF」
    private static final int PAGE_BUTTON = 20;
    private static final int BOTTOM_SPACE = 30;    // ページ切りかえのぶん
    private static final int TEXT_COLOR = 0xFFFFFF;
    private static final int PASTURE_COLOR = 0xFFAA55;   // 牧場の文字(だいだい。牧場の枠の色と同じ)
    private static final int HINT_COLOR = 0xAAAAAA;

    private static int page = 0;
    private int seenVersion = -1;
    private int seenStorageVersion = -1;   // 倉庫のつながりが変わったらボタンを作り直す
    private int left;
    private int panelWidth = PANEL_WIDTH;
    // 並べ方(init で決める)
    private int labelWidth;     // 種類の名前のいちばん長いもの
    private int columnWidth;    // 種類1つぶん(名前・−・数・+・すきま)
    private int columns;        // 1行に並べる種類の数(4 か 2)
    private int entryHeight;    // 牧場1つぶんの高さ
    private int pageSize;       // 1ページの牧場の数

    public LivestockScreen() {
        super(Component.translatable("gui.pikmin_companions_mod.livestock.title"));
    }

    private static Component kindName(PastureArea.Kind kind) {
        return Component.translatable("gui.pikmin_companions_mod.livestock.kind." + kind.key);
    }

    @Override
    protected void init() {
        this.seenStorageVersion = com.pikmin.companions.StorageClientData.getVersion();
        this.seenVersion = PastureClientData.getVersion();
        // タブ(画面の左はし)に重ならないように
        this.panelWidth = Math.min(PANEL_WIDTH, this.width - InventoryTabs.CONTENT_LEFT - SIDE_MARGIN);
        this.left = Math.max(InventoryTabs.CONTENT_LEFT, (this.width - this.panelWidth) / 2);
        // 種類の名前の長さを測って、名前の右にボタンを置く
        this.labelWidth = 0;
        for (PastureArea.Kind kind : PastureArea.Kind.values()) {
            this.labelWidth = Math.max(this.labelWidth, this.font.width(kindName(kind)));
        }
        this.columnWidth = this.labelWidth + LABEL_GAP + SMALL_BUTTON + NUMBER_WIDTH + SMALL_BUTTON + COLUMN_GAP;
        int kinds = PastureArea.Kind.values().length;
        this.columns = this.columnWidth * kinds <= this.panelWidth + COLUMN_GAP ? kinds : (kinds + 1) / 2;
        int kindRows = (kinds + this.columns - 1) / this.columns;
        this.entryHeight = LINE_SPACING * (2 + kindRows) + ENTRY_GAP;   // 1行目・係の行・種類の行
        this.pageSize = Math.max(1, (this.height - LIST_TOP_Y - BOTTOM_SPACE) / this.entryHeight);

        List<PastureArea.Pasture> list = PastureClientData.getPastures();
        int pages = Math.max(1, (list.size() + this.pageSize - 1) / this.pageSize);
        page = Math.max(0, Math.min(page, pages - 1));
        int right = this.left + this.panelWidth;

        for (int row = 0; row < this.pageSize; row++) {
            int i = page * this.pageSize + row;
            if (i >= list.size()) {
                break;
            }
            PastureArea.Pasture p = list.get(i);
            int y = LIST_TOP_Y + row * this.entryHeight;
            final int index = i;
            // 2行目: 係のまとめて任命・解除(ユーザーの指定)
            WorkerButtons.addStorage(this::addRenderableWidget, PikminEntity.WORK_PASTURE, index, p.id(),
                    new int[]{p.minX(), p.minZ(), p.maxX(), p.maxZ()}, this.left, right, y + LINE_SPACING);
            WorkerButtons.add(this::addRenderableWidget, PikminEntity.WORK_PASTURE, index, this.left, y + LINE_SPACING,
                    PastureClientData.getWorkers(i));
            this.addRenderableWidget(Button.builder(Component.translatable("gui.pikmin_companions_mod.farm.remove"),
                    b -> send(PastureArea.Action.REMOVE, index, 0)).bounds(right - REMOVE_BUTTON, y, REMOVE_BUTTON, BUTTON_HEIGHT).build());
            // 増えすぎた分を肉にする(牧場ごと、初めはオフ)
            this.addRenderableWidget(Button.builder(Component.translatable(p.cull()
                                    ? "gui.pikmin_companions_mod.livestock.cull_on" : "gui.pikmin_companions_mod.livestock.cull_off"),
                            b -> send(PastureArea.Action.CULL, index, 0))
                    .bounds(right - REMOVE_BUTTON - 4 - CULL_BUTTON, y, CULL_BUTTON, BUTTON_HEIGHT)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(
                            Component.translatable("gui.pikmin_companions_mod.livestock.cull.desc")))
                    .build());
            this.addRenderableWidget(AreaHeightScreen.button(this, com.pikmin.companions.AreaHeight.KIND_PASTURE, index,
                    Component.translatable("gui.pikmin_companions_mod.storage.area_pasture", i + 1), PASTURE_COLOR, p.height(), p.baseY(),
                    right - REMOVE_BUTTON - 4 - CULL_BUTTON - 4 - HEIGHT_BUTTON, y, HEIGHT_BUTTON, BUTTON_HEIGHT));
            for (PastureArea.Kind kind : PastureArea.Kind.values()) {
                int x = this.kindX(kind) + this.labelWidth + LABEL_GAP;
                int ky = this.kindY(y, kind);
                int limit = p.limit(kind);
                Button minus = Button.builder(Component.literal("−"),
                        b -> send(PastureArea.Action.LIMIT_DOWN, index, kind.ordinal())).bounds(x, ky, SMALL_BUTTON, BUTTON_HEIGHT).build();
                minus.active = limit > 0;
                this.addRenderableWidget(minus);
                Button plus = Button.builder(Component.literal("+"),
                        b -> send(PastureArea.Action.LIMIT_UP, index, kind.ordinal()))
                        .bounds(x + SMALL_BUTTON + NUMBER_WIDTH, ky, SMALL_BUTTON, BUTTON_HEIGHT).build();
                plus.active = limit < PastureArea.MAX_LIMIT;
                this.addRenderableWidget(plus);
            }
        }

        if (pages > 1) {
            int y = LIST_TOP_Y + this.pageSize * this.entryHeight;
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

    // 種類の左はし・上はし(牧場の1行目の y から)
    private int kindX(PastureArea.Kind kind) {
        return this.left + (kind.ordinal() % this.columns) * this.columnWidth;
    }

    private int kindY(int entryY, PastureArea.Kind kind) {
        return entryY + LINE_SPACING * (2 + kind.ordinal() / this.columns);
    }

    private static void send(PastureArea.Action action, int index, int kind) {
        PikminNetwork.CHANNEL.sendToServer(new PastureArea.ActionPacket(action, index, kind));
    }

    @Override
    public void tick() {
        super.tick();
        if (this.seenVersion != PastureClientData.getVersion()
                || this.seenStorageVersion != com.pikmin.companions.StorageClientData.getVersion()) {
            this.rebuildWidgets();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, TITLE_Y, TEXT_COLOR);
        List<PastureArea.Pasture> list = PastureClientData.getPastures();
        Component header = Component.translatable("gui.pikmin_companions_mod.livestock.list", list.size(),
                PastureArea.MAX_PASTURES);
        graphics.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                this.font.substrByWidth(header, this.panelWidth)), this.left, LIST_TOP_Y - 16, TEXT_COLOR);
        if (list.isEmpty()) {
            graphics.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                    this.font.substrByWidth(Component.translatable("gui.pikmin_companions_mod.livestock.empty"), this.panelWidth)),
                    this.left, LIST_TOP_Y + 6, HINT_COLOR);
        }
        for (int row = 0; row < this.pageSize; row++) {
            int i = page * this.pageSize + row;
            if (i >= list.size()) {
                break;
            }
            PastureArea.Pasture p = list.get(i);
            int y = LIST_TOP_Y + row * this.entryHeight;
            Component chest = com.pikmin.companions.StorageClientData.destination(PikminEntity.WORK_PASTURE, p.id(), p.chest() != null);
            Component rowText = Component.translatable("gui.pikmin_companions_mod.livestock.row", i + 1,
                    p.sizeX(), p.sizeZ(), (p.minX() + p.maxX()) / 2, (p.minZ() + p.maxZ()) / 2, chest)
                    .append(com.pikmin.companions.HomeClientData.stoppedSuffix(p.minX(), p.minZ(), p.maxX(), p.maxZ()));
            graphics.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                            this.font.substrByWidth(rowText, Math.max(0, this.panelWidth - REMOVE_BUTTON - CULL_BUTTON - HEIGHT_BUTTON - 12))),
                    this.left, y + 6, PASTURE_COLOR);
            WorkerButtons.drawLabel(graphics, this.font, this.left, y + LINE_SPACING, PastureClientData.getWorkers(i));
            for (PastureArea.Kind kind : PastureArea.Kind.values()) {
                int x = this.kindX(kind);
                int ky = this.kindY(y, kind) + 6;
                graphics.drawString(this.font, kindName(kind), x, ky, TEXT_COLOR);
                graphics.drawCenteredString(this.font, String.valueOf(p.limit(kind)),
                        x + this.labelWidth + LABEL_GAP + SMALL_BUTTON + NUMBER_WIDTH / 2, ky, TEXT_COLOR);
            }
        }
        int pages = Math.max(1, (list.size() + this.pageSize - 1) / this.pageSize);
        if (pages > 1) {
            graphics.drawCenteredString(this.font, (page + 1) + " / " + pages, this.width / 2,
                    LIST_TOP_Y + this.pageSize * this.entryHeight + 6, TEXT_COLOR);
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
