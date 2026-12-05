package com.pikmin.companions;

import net.minecraft.network.chat.Component;

/** メッセージや名前を、言語ファイルから作る道具 */
public class PikminText {

    /** message.pikmin_companions_mod.<key> の文章(%s の部分に args が入る) */
    public static Component msg(String key, Object... args) {
        return Component.translatable("message.pikmin_companions_mod." + key, args);
    }

    /** 「赤ピクミン」のような名前(entity の名前を使う) */
    public static Component pikminName(PikminColor color) {
        return Component.translatable("entity.pikmin_companions_mod." + color.getId() + "_pikmin");
    }

    /** 「赤」のような色だけの名前 */
    public static Component colorName(PikminColor color) {
        return Component.translatable("color.pikmin_companions_mod." + color.getId());
    }

    /** 「オッチン」の名前 */
    public static Component oatchiName() {
        return Component.translatable("entity.pikmin_companions_mod.oatchi");
    }
}