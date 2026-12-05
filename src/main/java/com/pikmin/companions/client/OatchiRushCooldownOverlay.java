package com.pikmin.companions.client;

import java.util.List;

import com.pikmin.companions.OatchiEntity;
import com.pikmin.companions.PikminChargeItem;
import com.pikmin.companions.PikminText;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

// オッチンに乗っている間と、トツゲキ笛でオッチンを選んでいる間、照準の下に、ためた突進のクールタイムを出す
public class OatchiRushCooldownOverlay implements IGuiOverlay {

    // ★バーの大きさ(横・縦)と、照準からどれだけ下に出すか(フラッシュバーストのバーと重ならないように、その下)
    private static final int BAR_WIDTH = 80;
    private static final int BAR_HEIGHT = 5;
    private static final int OFFSET_Y = 44;
    // ★乗っていないとき、自分のオッチンを探す範囲(ブロック)
    private static final double SEARCH_RANGE = 16.0D;

    // ★色: クールタイム中の文字・バー、使えるときの文字・バー(オッチンのだいだい色)
    private static final int COLOR_COOLING_TEXT = 0xFFAAAAAA;
    private static final int COLOR_COOLING_BAR = 0xFFB0602A;
    private static final int COLOR_READY = 0xFFFFA040;

    @Override
    public void render(ForgeGui gui, GuiGraphics g, float partialTick, int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.options.hideGui) {
            return;
        }
        OatchiEntity oatchi = this.findOatchi(player);
        if (oatchi == null || oatchi.isRushing()) {
            return;
        }

        int left = oatchi.getRushCooldown();
        boolean cooling = left > 0;
        float remaining = cooling
                ? Math.min(1.0F, Math.max(0.0F, (left - partialTick) / OatchiEntity.RUSH_COOLDOWN_TICKS))
                : 0.0F;

        int x = (screenWidth - BAR_WIDTH) / 2;
        int y = screenHeight / 2 + OFFSET_Y;

        Component text = cooling
                ? PikminText.msg("hud_oatchi_rush_cooldown", (left + 19) / 20)
                : PikminText.msg("hud_oatchi_rush_ok");
        g.drawCenteredString(mc.font, text, screenWidth / 2, y - 11, cooling ? COLOR_COOLING_TEXT : COLOR_READY);

        // バー(クールタイムが進むほど、右へのびる。使えるようになると、明るい色でいっぱい)
        g.fill(x - 1, y - 1, x + BAR_WIDTH + 1, y + BAR_HEIGHT + 1, 0xA0000000);
        int filled = Math.round(BAR_WIDTH * (1.0F - remaining));
        g.fill(x, y, x + filled, y + BAR_HEIGHT, cooling ? COLOR_COOLING_BAR : COLOR_READY);
    }

    // 表示するオッチン: 乗っている自分のオッチン。乗っていなければ、トツゲキ笛を持ってオッチンを選んでいるときの、近くの自分のオッチン
    private OatchiEntity findOatchi(Player player) {
        if (player.getVehicle() instanceof OatchiEntity ridden && ridden.isOwnedBySynced(player)) {
            return ridden;
        }
        boolean holdingHorn = player.getMainHandItem().getItem() instanceof PikminChargeItem
                || player.getOffhandItem().getItem() instanceof PikminChargeItem;
        if (!holdingHorn || !ClientThrowHud.isSelectedOatchi()) {
            return null;
        }
        List<OatchiEntity> list = player.level().getEntitiesOfClass(OatchiEntity.class,
                player.getBoundingBox().inflate(SEARCH_RANGE),
                o -> o.isAlive() && o.isOwnedBySynced(player));
        OatchiEntity nearest = null;
        double best = Double.MAX_VALUE;
        for (OatchiEntity o : list) {
            double d = o.distanceToSqr(player);
            if (d < best) {
                best = d;
                nearest = o;
            }
        }
        return nearest;
    }
}
