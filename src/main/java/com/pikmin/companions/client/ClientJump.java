package com.pikmin.companions.client;

import net.minecraft.client.Minecraft;

// 画面側: ジャンプキー(スペース)が押されているか
public class ClientJump {

    public static boolean isJumpDown() {
        return Minecraft.getInstance().options.keyJump.isDown();
    }
}