package com.pikmin.companions.client;

import com.pikmin.companions.OpenOnionScreenPacket;

import net.minecraft.client.Minecraft;

// 画面側でだけ実行する処理(サーバーが画面のクラスを読み込まないように分けている)
public class OnionClientHooks {

    public static void openOnionScreen(OpenOnionScreenPacket packet) {
        Minecraft.getInstance().setScreen(new OnionScreen(packet));
    }
}