package com.pikmin.companions.client;

import javax.annotation.Nullable;

import com.mojang.math.Axis;
import com.pikmin.companions.EmpressSounds;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.TreasureSensorItem;
import com.pikmin.companions.TreasureSensorSettings;
import com.pikmin.companions.TreasureSensorTracker;
import com.pikmin.companions.TreasureTargets;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// お宝センサーの HUD(画面の右上)と探知音(自分にだけ聞こえる)。
// サーバーから1秒ごとに届く「段階・向き・高さ」(TreasureSensorTracker.Gauge)を見て描く。
// 矢印の向きは、届いた向きと、いまの自分の向きを比べて毎フレーム出す。
// センサーが持ち物にない・探知を off にした・F1 のときは出さない(鳴らさない)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, value = Dist.CLIENT)
public class TreasureGaugeHud implements IGuiOverlay {

    // ★HUD の大きさと、画面のはしからのすきま
    private static final int WIDTH = 124;
    private static final int HEIGHT = 38;
    private static final int MARGIN = 4;
    // ★右上の状態異常のアイコンの下にずらす量(よい効果の列・悪い効果の列があるとき)
    private static final int EFFECT_ROW_GOOD = 27;
    private static final int EFFECT_ROW_BAD = 52;
    // ★ゲージの点(1つの大きさ・すきま)
    private static final int DOT_WIDTH = 9;
    private static final int DOT_HEIGHT = 7;
    private static final int DOT_GAP = 3;
    // ★色: 枠(金)・枠の内がわ・背景(暗い)・両はしの飾り(赤)
    private static final int FRAME_OUTER = 0xFFB07818;
    private static final int FRAME_INNER = 0xFFF4D068;
    private static final int BACKGROUND = 0xE0181410;
    private static final int END_CAP = 0xFFC83030;
    // ★ゲージの色(左から 青・水色・黄・黄緑・緑)と、消えている点・星の色
    private static final int[] DOT_COLORS = {0xFF3050F0, 0xFF40C8FF, 0xFFFFE040, 0xFFB0F040, 0xFF30D040};
    private static final int DOT_OFF = 0xFF34302A;
    private static final int STAR_ON = 0xFFFFE860;
    private static final int STAR_OFF = 0xFF4A4438;
    // ★文字・矢印の色
    private static final int TEXT_COLOR = 0xFFFFF4D0;
    private static final int TEXT_SEARCHING = 0xFFA0A0A0;
    private static final int ARROW_COLOR = 0xFFFFF0B0;
    private static final int HEIGHT_ARROW_COLOR = 0xFF80E0FF;
    private static final int HEIGHT_SAME_COLOR = 0xFF605848;
    // ★探知音の大きさと高さ(段階が上がるほど少し高くする)
    private static final float BEEP_VOLUME = 0.6F;
    private static final float BEEP_PITCH_BASE = 1.0F;
    private static final float BEEP_PITCH_STEP = 0.08F;

    // サーバーから届いた、いまの状態(null = 何もない)
    @Nullable
    private static TreasureSensorTracker.Gauge gauge;
    @Nullable
    private static Level gaugeLevel;   // 届いたときの世界(世界が変わったら捨てる)
    private static int beepTimer = 0;

    // 手紙が届いた
    public static void receive(TreasureSensorTracker.Gauge g) {
        Minecraft mc = Minecraft.getInstance();
        if (g.level() < 0) {
            gauge = null;
            gaugeLevel = null;
            return;
        }
        gauge = g;
        gaugeLevel = mc.level;
    }

    // HUD を出すか(持ち物にセンサーがあって、探知が on で、届いた状態がある)
    @Nullable
    private static TreasureSensorTracker.Gauge current() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || gauge == null || mc.level != gaugeLevel) {
            return null;
        }
        boolean holding = TreasureSensorItem.hasAny(player);   // 持ち物のどこかにあればよい(ユーザーの指定。前は手に持つときだけ)
        if (!holding || !TreasureSensorSettings.isEnabledClient()) {
            return null;
        }
        return gauge;
    }

    // ---- 探知音(描くのとは別に、tick ごとに数える) ----

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != gaugeLevel) {
            gauge = null;   // 世界を移った・ワールドから出た
            gaugeLevel = null;
        }
        TreasureSensorTracker.Gauge g = current();
        int interval = g == null ? 0 : TreasureSensorTracker.BEEP_INTERVALS[Mth.clamp(g.level(), 0, TreasureSensorTracker.MAX_LEVEL)];
        if (interval <= 0 || mc.isPaused()) {
            beepTimer = 0;
            return;
        }
        if (beepTimer > interval) {
            beepTimer = interval;   // 近づいて間かくが短くなったら、すぐ合わせる
        }
        if (--beepTimer <= 0) {
            beepTimer = interval;
            float pitch = BEEP_PITCH_BASE + (g.level() - 1) * BEEP_PITCH_STEP;
            // 自分の画面だけで鳴らす(まわりの人には聞こえない)
            mc.getSoundManager().play(SimpleSoundInstance.forUI(EmpressSounds.TREASURE_GAUGE_BEEP.get(), pitch, BEEP_VOLUME));
        }
    }

    // ---- 描く ----

    @Override
    public void render(ForgeGui gui, GuiGraphics g, float partialTick, int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        TreasureSensorTracker.Gauge state = current();
        if (state == null || mc.options.hideGui || mc.player == null) {
            return;
        }
        Font font = mc.font;
        int x = screenWidth - WIDTH - MARGIN;
        int y = MARGIN + effectOffset(mc.player);

        // 枠(金)・背景・両はしの赤い飾り
        g.fill(x, y, x + WIDTH, y + HEIGHT, FRAME_OUTER);
        g.fill(x + 1, y + 1, x + WIDTH - 1, y + HEIGHT - 1, FRAME_INNER);
        g.fill(x + 2, y + 2, x + WIDTH - 2, y + HEIGHT - 2, BACKGROUND);
        g.fill(x + 2, y + 6, x + 4, y + HEIGHT - 6, END_CAP);
        g.fill(x + WIDTH - 4, y + 6, x + WIDTH - 2, y + HEIGHT - 6, END_CAP);

        // 探知対象の名前(探している途中は「探知中…」)
        TreasureTargets.Target target = TreasureTargets.get(state.targetId());
        Component name = target == null ? Component.literal(state.targetId()) : target.name();
        Component line = state.searching()
                ? Component.translatable("gui.pikmin_companions_mod.sensor.searching", name) : name;
        String text = font.plainSubstrByWidth(line.getString(), WIDTH - 14);
        g.drawString(font, text, x + 7, y + 6, state.searching() ? TEXT_SEARCHING : TEXT_COLOR, false);

        // ゲージ(左から順に点く)と、星
        int level = Mth.clamp(state.level(), 0, TreasureSensorTracker.MAX_LEVEL);
        int gx = x + 7;
        int gy = y + 21;
        for (int i = 0; i < DOT_COLORS.length; i++) {
            int dx = gx + i * (DOT_WIDTH + DOT_GAP);
            g.fill(dx, gy, dx + DOT_WIDTH, gy + DOT_HEIGHT, i < level ? DOT_COLORS[i] : DOT_OFF);
        }
        int starX = gx + DOT_COLORS.length * (DOT_WIDTH + DOT_GAP);
        g.drawString(font, "★", starX, gy - 1, level >= TreasureSensorTracker.MAX_LEVEL ? STAR_ON : STAR_OFF, false);

        // 矢印(対象があるときだけ): 横の向き(上 = 前)と、高さ(上・下)
        if (level > 0) {
            float rel = Mth.wrapDegrees(state.yaw() - mc.player.getViewYRot(partialTick));
            drawDirectionArrow(g, x + WIDTH - 30, gy + DOT_HEIGHT / 2, rel);
            drawHeightArrow(g, x + WIDTH - 13, gy + DOT_HEIGHT / 2, state.vertical());
        }
    }

    // 右上の状態異常のアイコンと重ならないように、下へずらす量
    private static int effectOffset(Player player) {
        boolean good = false;
        boolean bad = false;
        for (MobEffectInstance e : player.getActiveEffects()) {
            if (!e.showIcon()) {
                continue;
            }
            if (e.getEffect().isBeneficial()) {
                good = true;
            } else {
                bad = true;
            }
        }
        return bad ? EFFECT_ROW_BAD : good ? EFFECT_ROW_GOOD : 0;
    }

    // 横の向きの矢印(cx, cy を中心に、上向きの矢印を angle 度まわす。時計回り)
    private static void drawDirectionArrow(GuiGraphics g, int cx, int cy, float angle) {
        g.pose().pushPose();
        g.pose().translate(cx + 0.5F, cy + 0.5F, 0.0F);
        g.pose().mulPose(Axis.ZP.rotationDegrees(angle));
        for (int k = 0; k < 5; k++) {
            g.fill(-k, -7 + k, k + 1, -6 + k, ARROW_COLOR);   // 先の三角
        }
        g.fill(-1, -2, 2, 7, ARROW_COLOR);   // 軸
        g.pose().popPose();
    }

    // 高さの矢印(上 = 対象が上、下 = 下、同じくらい = 暗い横線)
    private static void drawHeightArrow(GuiGraphics g, int cx, int cy, int vertical) {
        if (vertical == 0) {
            g.fill(cx - 3, cy, cx + 4, cy + 1, HEIGHT_SAME_COLOR);
            return;
        }
        for (int k = 0; k < 5; k++) {
            int row = vertical > 0 ? cy - 4 + k : cy + 4 - k;
            g.fill(cx - k, row, cx + k + 1, row + 1, HEIGHT_ARROW_COLOR);
        }
        int shaftTop = vertical > 0 ? cy + 1 : cy - 6;
        g.fill(cx - 1, shaftTop, cx + 2, shaftTop + 6, HEIGHT_ARROW_COLOR);
    }
}
