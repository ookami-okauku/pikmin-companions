package com.pikmin.companions.client;

import com.pikmin.companions.BluePikminEntity;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.PikminEntities;
import com.pikmin.companions.RedPikminEntity;
import com.pikmin.companions.YellowPikminEntity;
import com.pikmin.companions.WhitePikminEntity;
import com.pikmin.companions.PurplePikminEntity;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import com.pikmin.companions.PikminOnions;

import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import com.pikmin.companions.RockPikminEntity;

import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;

import com.pikmin.companions.IcePikminEntity;
import com.pikmin.companions.WingPikminEntity;
import com.pikmin.companions.PelletPosies;

@Mod.EventBusSubscriber(
        modid = PikminCompanionsMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.MOD,
        value = Dist.CLIENT
)
public class PikminClient {

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(
                PikminEntities.RED_PIKMIN.get(),
                context -> new PikminRenderer<RedPikminEntity>(context, "red")
        );
        event.registerEntityRenderer(
                PikminEntities.BLUE_PIKMIN.get(),
                context -> new PikminRenderer<BluePikminEntity>(context, "blue", "blue", "blue")
        );
        event.registerEntityRenderer(
                PikminEntities.YELLOW_PIKMIN.get(),
                context -> new PikminRenderer<YellowPikminEntity>(context, "yellow")
        );
        // ★追加: 岩ピクミン(形もアニメーションも専用)
        event.registerEntityRenderer(
                PikminEntities.ROCK_PIKMIN.get(),
                context -> new PikminRenderer<RockPikminEntity>(context, "rock", "rock", "rock")
        );
        // ★追加: 氷ピクミン(形は専用、アニメーションは赤のものを使う)
        event.registerEntityRenderer(
                PikminEntities.ICE_PIKMIN.get(),
                context -> new PikminRenderer<IcePikminEntity>(context, "ice", "ice", "red")
        );
        event.registerEntityRenderer(
                PikminEntities.WHITE_PIKMIN.get(),
                context -> new PikminRenderer<WhitePikminEntity>(context, "white", "white", "red")
        );
        event.registerEntityRenderer(
                PikminEntities.PURPLE_PIKMIN.get(),
                context -> new PikminRenderer<PurplePikminEntity>(context, "purple", "purple", "red")
        );
        // ★追加: 羽ピクミン(形・アニメーション・テクスチャが、すべて専用)
        event.registerEntityRenderer(
                PikminEntities.WING_PIKMIN.get(),
                context -> new PikminRenderer<WingPikminEntity>(context, "wing", "wing", "wing")
        );
        // ★追加: ヒカリピクミン(暗い場所でも、明るく見える)
        event.registerEntityRenderer(
                PikminEntities.GLOW_PIKMIN.get(),
                GlowPikminRenderer::new
        );
        // ★追加: オッチン
        event.registerEntityRenderer(
                PikminEntities.OATCHI.get(),
                OatchiRenderer::new
        );
        event.registerEntityRenderer(
                PikminEntities.PIKMIN_SOUL.get(),
                PikminSoulRenderer::new
        );
        // ★追加: オニヨン
        event.registerBlockEntityRenderer(
                PikminOnions.ONION_BLOCK_ENTITY.get(),
                context -> new OnionRenderer()
        );
        // ★追加: ペレット草
        event.registerBlockEntityRenderer(
                PelletPosies.PELLET_POSY_BE.get(),
                context -> new PelletPosyRenderer()
        );
    }

    @SubscribeEvent
    public static void registerItemColors(RegisterColorHandlersEvent.Item event) {
        event.register(new OnionItemColor(), PikminOnions.ONION_ITEM.get());
        // ★追加: ペレット(全色を、同じ灰色の絵から色付けする)
        for (var entry : PikminOnions.PELLETS.entrySet()) {
            if (entry.getKey() == com.pikmin.companions.PikminColor.GLOW) {
                event.register(new PelletItemColor(), entry.getValue().get());   // ヒカリペレットは、これまでどおり
            } else {
                event.register(new PelletNumberItemColor(), entry.getValue().get());   // 丸だけに色、数字は白のまま
            }
        }
        // 5ペレット・10ペレット(丸いペレットだけに色を付け、数字は白のまま)
        for (var entry : PikminOnions.PELLETS_FIVE.entrySet()) {
            event.register(new PelletNumberItemColor(), entry.getValue().get());
        }
        for (var entry : PikminOnions.PELLETS_TEN.entrySet()) {
            event.register(new PelletNumberItemColor(), entry.getValue().get());
        }
    }

    @SubscribeEvent
    public static void registerOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAbove(VanillaGuiOverlay.HOTBAR.id(), "throw_hud", new ThrowHudOverlay());
        // ★追加: フラッシュバーストのクールタイム
        event.registerAbove(VanillaGuiOverlay.HOTBAR.id(), "flash_cooldown", new FlashCooldownOverlay());
        // ★追加: オッチンのためた突進のクールタイム
        event.registerAbove(VanillaGuiOverlay.HOTBAR.id(), "oatchi_rush_cooldown", new OatchiRushCooldownOverlay());
        // お宝センサーの HUD(画面の右上)
        event.registerAbove(VanillaGuiOverlay.HOTBAR.id(), "treasure_gauge", new TreasureGaugeHud());
        // 朝の「きのうの成果」(画面の上のまん中)
        event.registerAbove(VanillaGuiOverlay.HOTBAR.id(), "yesterday_report", new YesterdayReportHud());
    }
}