package com.pikmin.companions.client;

import com.pikmin.companions.PikminChargeItem;
import com.pikmin.companions.PikminColor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import com.pikmin.companions.PikminText;
import net.minecraft.network.chat.Component;

// トツゲキ笛を持っている間、照準の下に、フラッシュバーストのクールタイムを出す
public class FlashCooldownOverlay implements IGuiOverlay {

    private static final int BAR_WIDTH = 80;
    private static final int BAR_HEIGHT = 5;

    // 照準から、どれだけ下に出すか(オッチンの突進のバーと同じ位置)
    private static final int OFFSET_Y = 44;

    @Override
    public void render(ForgeGui gui, GuiGraphics g, float partialTick, int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.options.hideGui) {
            return;
        }
        boolean holdingHorn = player.getMainHandItem().getItem() instanceof PikminChargeItem
                || player.getOffhandItem().getItem() instanceof PikminChargeItem;
        if (!holdingHorn) {
            return;
        }
        // オッチンの突進のバーが出ているとき(オッチンに乗っている・オッチンを選んでいる)は、同じ場所なので出さない
        if (player.getVehicle() instanceof com.pikmin.companions.OatchiEntity || ClientThrowHud.isSelectedOatchi()) {
            return;
        }

        float remaining = ClientFlashCooldown.remainingRatio();
        boolean cooling = remaining > 0.0F;

        // 使えるときは、ヒカリを選んでいるときだけ出す
        if (!cooling && ClientThrowHud.getSelected() != PikminColor.GLOW) {
            return;
        }

        int x = (screenWidth - BAR_WIDTH) / 2;
        int y = screenHeight / 2 + OFFSET_Y;

        Component text = cooling
                ? PikminText.msg("hud_flash_cooldown", ClientFlashCooldown.remainingSeconds())
                : PikminText.msg("hud_flash_ok");
        g.drawCenteredString(mc.font, text, screenWidth / 2, y - 11, cooling ? 0xFFAAAAAA : 0xFF8DF00C);

        // バー(クールタイムが進むほど、右へのびる)
        g.fill(x - 1, y - 1, x + BAR_WIDTH + 1, y + BAR_HEIGHT + 1, 0xA0000000);
        int filled = Math.round(BAR_WIDTH * (1.0F - remaining));
        g.fill(x, y, x + filled, y + BAR_HEIGHT, cooling ? 0xFF5E9E08 : 0xFF8DF00C);
    }
}