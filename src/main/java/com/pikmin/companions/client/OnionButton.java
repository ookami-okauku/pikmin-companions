package com.pikmin.companions.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pikmin.companions.PikminCompanionsMod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

// 画像で描くボタン(オニヨンの画面で使う)
public class OnionButton extends Button {

    // 16x48。上から 通常 / ポインタが乗った / 押せない
    private static final ResourceLocation TEXTURE =
            new ResourceLocation(PikminCompanionsMod.MODID, "textures/gui/onion_button.png");
    private static final int TILE = 16;
    private static final int BORDER = 4;
    private static final int TEX_W = 16;
    private static final int TEX_H = 48;

    public OnionButton(int x, int y, int width, int height, Component message, OnPress onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int v;
        if (!this.active) {
            v = TILE * 2;
        } else if (this.isHoveredOrFocused()) {
            v = TILE;
        } else {
            v = 0;
        }

        RenderSystem.enableBlend();
        drawNineSlice(g, this.getX(), this.getY(), this.getWidth(), this.getHeight(), v);

        // 文字(押せないときは暗くする)
        int textColor = this.active ? 0xFFFFFF : 0xA0A0A0;
        g.drawCenteredString(Minecraft.getInstance().font, this.getMessage(),
                this.getX() + this.getWidth() / 2,
                this.getY() + (this.getHeight() - 8) / 2,
                textColor);
    }

    // 9分割で描く(v は、画像の中の何段目か)
    private static void drawNineSlice(GuiGraphics g, int x, int y, int w, int h, int v) {
        final int b = BORDER;
        final int inner = TILE - b * 2;

        // 四隅
        g.blit(TEXTURE, x, y, 0, v, b, b, TEX_W, TEX_H);
        g.blit(TEXTURE, x + w - b, y, TILE - b, v, b, b, TEX_W, TEX_H);
        g.blit(TEXTURE, x, y + h - b, 0, v + TILE - b, b, b, TEX_W, TEX_H);
        g.blit(TEXTURE, x + w - b, y + h - b, TILE - b, v + TILE - b, b, b, TEX_W, TEX_H);

        // 上・下の辺
        g.blit(TEXTURE, x + b, y, w - b * 2, b, b, v, inner, b, TEX_W, TEX_H);
        g.blit(TEXTURE, x + b, y + h - b, w - b * 2, b, b, v + TILE - b, inner, b, TEX_W, TEX_H);

        // 左・右の辺
        g.blit(TEXTURE, x, y + b, b, h - b * 2, 0, v + b, b, inner, TEX_W, TEX_H);
        g.blit(TEXTURE, x + w - b, y + b, b, h - b * 2, TILE - b, v + b, b, inner, TEX_W, TEX_H);

        // 真ん中
        g.blit(TEXTURE, x + b, y + b, w - b * 2, h - b * 2, b, v + b, inner, inner, TEX_W, TEX_H);
    }
}