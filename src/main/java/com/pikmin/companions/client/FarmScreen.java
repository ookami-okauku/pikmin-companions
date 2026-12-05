package com.pikmin.companions.client;

import java.util.List;

import com.pikmin.companions.FarmArea;
import com.pikmin.companions.FarmClientData;
import com.pikmin.companions.PikminNetwork;

import com.pikmin.companions.PikminEntity;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;

// 畑の設定の画面(インベントリの「畑の設定」タブから開く。ユーザーの指定: 植える作物や範囲を管理)。
// 畑の一覧(番号・大きさ・場所・チェストがあるか)・植える作物(押すたびに 自動 → 小麦の種 → …)・削除。
// 画面の高さに合わせた数(最大 MAX_PAGE_SIZE)ずつのページ。範囲ごとに2行目で係のまとめて任命・解除(WorkerButtons)。中身はサーバーから届く FarmClientData、ボタンは FarmArea.ActionPacket
public class FarmScreen extends Screen {

    // ★画面の大きさ・並べ方
    private static final int PANEL_WIDTH = 440;
    // ★画面の右はしとのすきま(幅をちぢめるとき)
    private static final int SIDE_MARGIN = 8;
    private static final int TITLE_Y = 20;
    private static final int LIST_TOP_Y = 56;
    private static final int ROW_SPACING = 24;
    private static final int BUTTON_HEIGHT = 20;
    private static final int CROP_BUTTON = 150;
    private static final int REMOVE_BUTTON = 44;
    private static final int HEIGHT_BUTTON = 40;   // 「高さ」(範囲の高さの画面を開く。ユーザーの指定)
    private static final int PAGE_BUTTON = 20;
    private static final int GAP = 4;
    // ★1ページに出す畑の数
    private static final int MAX_PAGE_SIZE = 8;
    // ★範囲1つぶんの高さ(1行目 = 範囲・ボタン、2行目 = 係の数と「+1」「+10」「全員解除」)と、下のページ切りかえのぶん
    private static final int ENTRY_HEIGHT = ROW_SPACING + 22;
    private static final int BOTTOM_SPACE = 30;
    private static final int TEXT_COLOR = 0xFFFFFF;
    private static final int FARM_COLOR = 0x77FF77;   // 畑の文字(緑。畑の枠の色と同じ)
    private static final int HINT_COLOR = 0xAAAAAA;

    private static int page = 0;   // 開き直しても同じページ
    private int seenVersion = -1;
    private int seenStorageVersion = -1;   // 倉庫のつながりが変わったらボタンを作り直す
    private int left;
    private int panelWidth = PANEL_WIDTH;
    private int pageSize = MAX_PAGE_SIZE;   // 1ページの範囲の数(画面の高さに合わせる)

    public FarmScreen() {
        super(Component.translatable("gui.pikmin_companions_mod.farm.title"));
    }

    @Override
    protected void init() {
        this.seenStorageVersion = com.pikmin.companions.StorageClientData.getVersion();
        this.seenVersion = FarmClientData.getVersion();
        // タブ(画面の左はし)に重ならないように、InventoryTabs.CONTENT_LEFT より右に置く。せまければ幅をちぢめる
        this.panelWidth = Math.min(PANEL_WIDTH, this.width - InventoryTabs.CONTENT_LEFT - SIDE_MARGIN);
        this.left = Math.max(InventoryTabs.CONTENT_LEFT, (this.width - this.panelWidth) / 2);
        this.pageSize = Math.max(1, Math.min(MAX_PAGE_SIZE, (this.height - LIST_TOP_Y - BOTTOM_SPACE) / ENTRY_HEIGHT));
        List<FarmArea.Farm> farms = FarmClientData.getFarms();
        int pages = Math.max(1, (farms.size() + this.pageSize - 1) / this.pageSize);
        page = Math.max(0, Math.min(page, pages - 1));

        int right = this.left + this.panelWidth;
        for (int row = 0; row < this.pageSize; row++) {
            int i = page * this.pageSize + row;
            if (i >= farms.size()) {
                break;
            }
            FarmArea.Farm f = farms.get(i);
            int y = LIST_TOP_Y + row * ENTRY_HEIGHT;
            final int index = i;
            // 2行目: 係のまとめて任命・解除(ユーザーの指定)
            WorkerButtons.addStorage(this::addRenderableWidget, PikminEntity.WORK_FARM, index, f.id(),
                    new int[]{f.minX(), f.minZ(), f.maxX(), f.maxZ()}, this.left, right, y + ROW_SPACING);
            WorkerButtons.add(this::addRenderableWidget, PikminEntity.WORK_FARM, index, this.left, y + ROW_SPACING,
                    FarmClientData.getWorkers(i));
            this.addRenderableWidget(Button.builder(Component.translatable("gui.pikmin_companions_mod.farm.remove"),
                    b -> send(FarmArea.Action.REMOVE, index)).bounds(right - REMOVE_BUTTON, y, REMOVE_BUTTON, BUTTON_HEIGHT).build());
            Item crop = f.cropItem();
            Component cropName = crop == null
                    ? Component.translatable("gui.pikmin_companions_mod.farm.crop_auto")
                    : crop.getDescription();
            this.addRenderableWidget(Button.builder(Component.translatable("gui.pikmin_companions_mod.farm.crop", cropName),
                            b -> send(FarmArea.Action.CROP, index))
                    .bounds(right - REMOVE_BUTTON - GAP - CROP_BUTTON, y, CROP_BUTTON, BUTTON_HEIGHT)
                    .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.farm.crop.desc")))
                    .build());
            this.addRenderableWidget(AreaHeightScreen.button(this, com.pikmin.companions.AreaHeight.KIND_FARM, index,
                    Component.translatable("gui.pikmin_companions_mod.storage.area_farm", i + 1), FARM_COLOR, f.height(), f.baseY(),
                    right - REMOVE_BUTTON - GAP - CROP_BUTTON - GAP - HEIGHT_BUTTON, y, HEIGHT_BUTTON, BUTTON_HEIGHT));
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

    private static void send(FarmArea.Action action, int index) {
        PikminNetwork.CHANNEL.sendToServer(new FarmArea.ActionPacket(action, index));
    }

    @Override
    public void tick() {
        super.tick();
        if (this.seenVersion != FarmClientData.getVersion()
                || this.seenStorageVersion != com.pikmin.companions.StorageClientData.getVersion()) {
            this.rebuildWidgets();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, TITLE_Y, TEXT_COLOR);
        List<FarmArea.Farm> farms = FarmClientData.getFarms();
        graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.farm.list", farms.size(),
                FarmArea.MAX_FARMS), this.left, LIST_TOP_Y - 16, TEXT_COLOR);
        if (farms.isEmpty()) {
            graphics.drawString(this.font, Component.translatable("gui.pikmin_companions_mod.farm.empty"),
                    this.left, LIST_TOP_Y + 6, HINT_COLOR);
        }
        for (int row = 0; row < this.pageSize; row++) {
            int i = page * this.pageSize + row;
            if (i >= farms.size()) {
                break;
            }
            FarmArea.Farm f = farms.get(i);
            int y = LIST_TOP_Y + row * ENTRY_HEIGHT + 6;
            Component chest = com.pikmin.companions.StorageClientData.destination(PikminEntity.WORK_FARM, f.id(), f.chest() != null);
            Component rowText = Component.translatable("gui.pikmin_companions_mod.farm.row", i + 1,
                    f.sizeX(), f.sizeZ(), (f.minX() + f.maxX()) / 2, (f.minZ() + f.maxZ()) / 2, chest)
                    .append(com.pikmin.companions.HomeClientData.stoppedSuffix(f.minX(), f.minZ(), f.maxX(), f.maxZ()));
            // ボタンにかからないように、はみ出す分は切る
            int max = this.panelWidth - REMOVE_BUTTON - CROP_BUTTON - HEIGHT_BUTTON - GAP * 3;
            graphics.drawString(this.font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                            this.font.substrByWidth(rowText, Math.max(0, max))),
                    this.left, y, FARM_COLOR);
            WorkerButtons.drawLabel(graphics, this.font, this.left, y - 6 + ROW_SPACING, FarmClientData.getWorkers(i));
        }
        int pages = Math.max(1, (farms.size() + this.pageSize - 1) / this.pageSize);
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
