package com.pikmin.companions.client;

import java.util.function.Consumer;

import com.pikmin.companions.PikminNetwork;
import com.pikmin.companions.WorkerAssign;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

// 畑・家畜・木こりの設定タブの、係の行(ユーザーの指定: まとめて任命・解除)。
// 「係 N匹」[+1] [+10] [全員解除]。押すと WorkerAssign.BulkPacket をサーバーへ送る
public final class WorkerButtons {

    // ★並べ方(文字「係 N匹」の幅・ボタンの幅・すきま)
    private static final int LABEL_WIDTH = 64;
    private static final int REMOVE_MANY_WIDTH = 34;
    private static final int REMOVE_ONE_WIDTH = 28;
    private static final int ADD_ONE_WIDTH = 28;
    private static final int ADD_MANY_WIDTH = 34;
    private static final int RELEASE_WIDTH = 64;
    private static final int GAP = 4;
    private static final int BUTTON_HEIGHT = 20;
    private static final int LABEL_COLOR = 0xFFFFFF;

    private WorkerButtons() {
    }

    // 係の行のボタンを置く(x, y = 行の左上)
    public static void add(Consumer<Button> adder, byte kind, int index, int x, int y, int workers) {
        int bx = x + LABEL_WIDTH;
        // −10: 係を10匹やめさせる(住人のまま。ユーザーの指定)
        Button removeMany = Button.builder(Component.literal("−" + WorkerAssign.ADD_MANY_COUNT),
                        b -> send(kind, index, WorkerAssign.BulkAction.RELEASE_MANY))
                .bounds(bx, y, REMOVE_MANY_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.worker.release_many.desc",
                        WorkerAssign.ADD_MANY_COUNT)))
                .build();
        removeMany.active = workers > 0;
        adder.accept(removeMany);
        bx += REMOVE_MANY_WIDTH + GAP;
        // −1: 係を1匹やめさせる(住人のまま。ユーザーの指定)
        Button removeOne = Button.builder(Component.literal("−1"), b -> send(kind, index, WorkerAssign.BulkAction.RELEASE_ONE))
                .bounds(bx, y, REMOVE_ONE_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.worker.release_one.desc")))
                .build();
        removeOne.active = workers > 0;
        adder.accept(removeOne);
        bx += REMOVE_ONE_WIDTH + GAP;
        adder.accept(Button.builder(Component.literal("+1"), b -> send(kind, index, WorkerAssign.BulkAction.ADD_ONE))
                .bounds(bx, y, ADD_ONE_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.worker.add_one.desc")))
                .build());
        bx += ADD_ONE_WIDTH + GAP;
        adder.accept(Button.builder(Component.literal("+" + WorkerAssign.ADD_MANY_COUNT),
                        b -> send(kind, index, WorkerAssign.BulkAction.ADD_MANY))
                .bounds(bx, y, ADD_MANY_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.worker.add_many.desc",
                        WorkerAssign.ADD_MANY_COUNT)))
                .build());
        bx += ADD_MANY_WIDTH + GAP;
        Button release = Button.builder(Component.translatable("gui.pikmin_companions_mod.worker.release_all"),
                        b -> send(kind, index, WorkerAssign.BulkAction.RELEASE_ALL))
                .bounds(bx, y, RELEASE_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.worker.release_all.desc")))
                .build();
        release.active = workers > 0;
        adder.accept(release);
    }

    // ★「届け先」ボタンの幅(係の行の右はしに置く。ステップ3: 押すたびに なし → 倉庫1 → 倉庫2 → … → なし)
    private static final int STORAGE_WIDTH = 110;
    private static final int STORAGE_MIN_WIDTH = 60;

    // box = 範囲の {minX, minZ, maxX, maxZ}(近い倉庫があるかを見る)
    public static void addStorage(Consumer<Button> adder, byte kind, int index, long site, int[] box, int left, int right, int y) {
        // 画面がせまいときは、係のボタンにかからない幅にちぢめる
        int workersRight = left + LABEL_WIDTH + REMOVE_MANY_WIDTH + REMOVE_ONE_WIDTH + ADD_ONE_WIDTH + ADD_MANY_WIDTH + RELEASE_WIDTH + GAP * 5;
        int width = Math.max(STORAGE_MIN_WIDTH, Math.min(STORAGE_WIDTH, right - workersRight - GAP));
        int n = com.pikmin.companions.StorageClientData.warehouseNumber(kind, site);
        Component label = n > 0 ? Component.translatable("gui.pikmin_companions_mod.storage.button", n)
                : Component.translatable("gui.pikmin_companions_mod.storage.button_none");
        Button button = Button.builder(label,
                        b -> PikminNetwork.CHANNEL.sendToServer(new com.pikmin.companions.StorageData.CyclePacket(kind, index)))
                .bounds(right - width, y, width, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.pikmin_companions_mod.storage.button.desc",
                        (int) com.pikmin.companions.StorageData.LINK_RANGE)))
                .build();
        boolean anyNear = com.pikmin.companions.StorageClientData.getWarehouses().stream()
                .anyMatch(w -> w.canLink(box[0], box[1], box[2], box[3]));
        button.active = anyNear || n > 0;
        adder.accept(button);
    }

    // 「係 N匹」の文字(y = 行の上)
    public static void drawLabel(GuiGraphics graphics, Font font, int x, int y, int workers) {
        graphics.drawString(font, Component.translatable("gui.pikmin_companions_mod.worker.label", workers), x, y + 6, LABEL_COLOR);
    }

    private static void send(byte kind, int index, WorkerAssign.BulkAction action) {
        PikminNetwork.CHANNEL.sendToServer(new WorkerAssign.BulkPacket(kind, index, action));
    }
}
