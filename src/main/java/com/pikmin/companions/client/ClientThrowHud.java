package com.pikmin.companions.client;

import javax.annotation.Nullable;

import com.pikmin.companions.PikminColor;

// 画面側で覚えておく「対象(ピクミンの色・オッチン)」(サーバーからの手紙で更新される)
public class ClientThrowHud {

    @Nullable
    private static PikminColor selected;
    private static boolean selectedOatchi;
    private static int selectedCount;
    @Nullable
    private static PikminColor next;
    private static boolean nextOatchi;
    private static int nextCount;

    public static void set(@Nullable PikminColor selected, boolean selectedOatchi, int selectedCount,
                           @Nullable PikminColor next, boolean nextOatchi, int nextCount) {
        ClientThrowHud.selected = selected;
        ClientThrowHud.selectedOatchi = selectedOatchi;
        ClientThrowHud.selectedCount = selectedCount;
        ClientThrowHud.next = next;
        ClientThrowHud.nextOatchi = nextOatchi;
        ClientThrowHud.nextCount = nextCount;
    }

    // 選んでいるピクミンの色(オッチンのときは null)
    @Nullable
    public static PikminColor getSelected() {
        return selected;
    }

    public static boolean isSelectedOatchi() {
        return selectedOatchi;
    }

    public static int getSelectedCount() {
        return selectedCount;
    }

    @Nullable
    public static PikminColor getNext() {
        return next;
    }

    public static boolean isNextOatchi() {
        return nextOatchi;
    }

    public static int getNextCount() {
        return nextCount;
    }
}