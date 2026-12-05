package com.pikmin.companions.client;

import java.util.List;

import com.pikmin.companions.PikminNetwork;
import com.pikmin.companions.StorageClientData;
import com.pikmin.companions.StorageData;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

// 保管庫の設定の画面(インベントリの「保管庫の設定」タブから開く。ユーザーの指定: 高さ・削除・範囲内のチェストの数を確かめる)。
// 倉庫の一覧(番号・大きさ・場所・チェストの数・つながっている範囲の数)・高さ −/+・削除。
// チェストの数はサーバーが数える(開いたとき・REFRESH_TICKS ごとに数え直してもらう。遠くて読みこまれていなければ「？」)。
// 1ページの数は画面の高さに合わせる。中身は StorageClientData、ボタンは StorageData.ActionPacket
public class StorageScreen extends Screen {

    // ★画面の大きさ・並べ方
    private static final int PANEL_WIDTH = 440;
    private static final int SIDE_MARGIN = 8;
    private static final int TITLE_Y = 20;
    private static final int LIST_TOP_Y = 56;
    private static final int ROW_SPACING = 24;
    private static final int BUTTON_HEIGHT = 20;
    private static final int SMALL_BUTTON = 20;
    private static final int HEIGHT_TEXT_WIDTH = 50;   // −と+の間の「高さ 6」の幅
    private static final int REMOVE_BUTTON = 44;
    private static final int PAGE_BUTTON = 20;
    private static final int GAP = 4;
    private static final int BOTTOM_SPACE = 30;
    private static final int MAX_PAGE_SIZE = 8;
    // ★開いている間、チェストの数を数え直してもらう間かく(tick)
    private static final int REFRESH_TICKS = 40;
    private static final int TEXT_COLOR = 0xFFFFFF;
    private static final int STORAGE_COLOR = 0x5599FF;   // 倉庫の文字(青。倉庫の枠の色と同じ)
    private static final int HINT_COLOR = 0xAAAAAA;

    private static int page = 0;   // 開き直しても同じページ
    private int seenVersion = -1;
    private int left;
    private int panelWidth = PANEL_WIDTH;
    private int pageSize = MAX_PAGE_SIZE;
    private int refreshTimer = 0;

    public StorageScreen() {
        super(Component.translatable("gui.pikmin_companions_mod.storage.title"));
    }

    // ボタンの並び(右から): 削除・+・高さの文字・−
    private int buttonsWidth() {
        return REMOVE_BUTTON + GAP + SMALL_BUTTON + HEIGHT_TEXT_WIDTH + SMALL_BUTTON + GAP;
    }

    @Override
    protected void init() {
        this.seenVersion = StorageClientData.getVersion();
        // タブ(画面の左はし)に重ならないように、InventoryTabs.CONTENT_LEFT より右に置く。せまければ幅をちぢめる
        this.panelWidth = Math.min(PANEL_WIDTH, this.width - InventoryTabs.CONTENT_LEFT - SIDE_MARGIN);
        this.left = Math.max(InventoryTabs.CONTENT_LEFT, (this.width - this.panelWidth) / 2);
        this.pageSize = Math.max(1, Math.min(MAX_PAGE_SIZE, (this.height - LIST_TOP_Y - BOTTOM_SPACE) / ROW_SPACING));
        List<StorageData.Warehouse> list = StorageClientData.getWarehouses();
        int pages = Math.max(1, (list.size() + this.pageSize - 1) / this.pageSize);
        page = Math.max(0, Math.min(page, pages - 1));

        int right = this.left + this.panelWidth;
        for (int row = 0; row < this.pageSize; row++) {
            int i = page * this.pageSize + row;
            if (i >= list.size()) {
                break;
            }
            StorageData.Warehouse w = list.get(i);
            int y = LIST_TOP_Y + row * ROW_SPACING;
            final int index = i;
            this.addRenderableWidget(Button.builder(Component.translatable("gui.pikmin_companions_mod.farm.remove"),
                    b -> send(StorageData.Action.REMOVE, index)).bounds(right - REMOVE_BUTTON, y, REMOVE_BUTTON, BUTTON_HEIGHT).build());
            int plusX = right - REMOVE_BUTTON - GAP - SMALL_BUTTON;
            int minusX = plusX - HEIGHT_TEXT_WIDTH - SMALL_BUTTON;
            Tooltip heightTip = Tooltip.create(Component.translatable("gui.pikmin_companions_mod.storage.height.desc"));
            Button plus = Button.builder(Component.literal("+"), b -> send(StorageData.Action.HEIGHT_UP, index))
                    .bounds(plusX, y, SMALL_BUTTON, BUTTON_HEIGHT).tooltip(heightTip).build();
            plus.active = w.height() < StorageData.MAX_HEIGHT;
            this.addRenderableWidget(plus);
            Button minus = Button.builder(Component.literal("−"), b -> send(StorageData.Action.HEIGHT_DOWN, index))
                    .bounds(minusX, y, SMALL_BUTTON, BUTTON_HEIGHT).tooltip(heightTip).build();
            minus.active = w.height() > StorageData.MIN_HEIGHT;
            this.addRenderableWidget(minus);
        }

        // ページの切りかえ(2ページ以上のとき)
        if (pages > 1) {
            int y = LIST_TOP_Y + this.pageSize * ROW_SPACING + 4;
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

    private static void send(StorageData.Action action, int index) {
        PikminNetwork.CHANNEL.sendToServer(new StorageData.ActionPacket(action, index));
    }

    @Override
    public void tick() {
        super.tick();
        // 開いたとき・開いている間ときどき、チェストの数を数え直してもらう
        if (--this.refreshTimer <= 0) {
            this.refreshTimer = REFRESH_TICKS;
            send(StorageData.Action.REFRESH, 0);
        }
        if (this.seenVersion != StorageClientData.getVersion()) {
            this.rebuildWidgets();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, TITLE_Y, TEXT_COLOR);
        List<StorageData.Warehouse> list = StorageClientData.getWarehouses();
        graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.storage.list", list.size(),
                StorageData.MAX_WAREHOUSES), this.left, LIST_TOP_Y - 16, TEXT_COLOR);
        if (list.isEmpty()) {
            graphics.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                            this.font.substrByWidth(Component.translatable("gui.pikmin_companions_mod.storage.empty"), this.panelWidth)),
                    this.left, LIST_TOP_Y + 6, HINT_COLOR);
        }
        int right = this.left + this.panelWidth;
        for (int row = 0; row < this.pageSize; row++) {
            int i = page * this.pageSize + row;
            if (i >= list.size()) {
                break;
            }
            StorageData.Warehouse w = list.get(i);
            int y = LIST_TOP_Y + row * ROW_SPACING + 6;
            int count = StorageClientData.getChestCount(i);
            Component chests = count >= 0 ? Component.translatable("gui.pikmin_companions_mod.storage.chests", count)
                    : Component.translatable("gui.pikmin_companions_mod.storage.chests_unknown");
            Component rowText = Component.translatable("gui.pikmin_companions_mod.storage.row", i + 1, w.sizeX(), w.sizeZ(),
                    (w.minX() + w.maxX()) / 2, (w.minZ() + w.maxZ()) / 2, chests, StorageClientData.linkCount(w.id()))
                    .append(com.pikmin.companions.HomeClientData.stoppedSuffix(w.minX(), w.minZ(), w.maxX(), w.maxZ()));
            // ボタンにかからないように、はみ出す分は切る
            int max = this.panelWidth - this.buttonsWidth() - GAP;
            graphics.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                            this.font.substrByWidth(rowText, Math.max(0, max))),
                    this.left, y, STORAGE_COLOR);
            // 高さ(−と+の間)
            int textCenter = right - REMOVE_BUTTON - GAP - SMALL_BUTTON - HEIGHT_TEXT_WIDTH / 2;
            graphics.drawCenteredString(this.font, Component.translatable("gui.pikmin_companions_mod.storage.height", w.height()),
                    textCenter, y, TEXT_COLOR);
            // 「？」にマウスを乗せたら、わからない理由
            if (count < 0 && mouseY >= y - 2 && mouseY < y + 10 && mouseX >= this.left && mouseX < this.left + max) {
                graphics.renderTooltip(this.font, Component.translatable("gui.pikmin_companions_mod.storage.chests_unknown.desc"),
                        mouseX, mouseY);
            }
        }
        int pages = Math.max(1, (list.size() + this.pageSize - 1) / this.pageSize);
        if (pages > 1) {
            graphics.drawCenteredString(this.font, (page + 1) + " / " + pages, this.width / 2,
                    LIST_TOP_Y + this.pageSize * ROW_SPACING + 10, TEXT_COLOR);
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
