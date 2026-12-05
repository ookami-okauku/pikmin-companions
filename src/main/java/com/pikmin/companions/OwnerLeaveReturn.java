package com.pikmin.companions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 持ち主がワールドから出たら(マルチプレイでゲストが抜けたなど)、その人のピクミン(住人・係・芽もふくむ)は
// いっしょに消えて、入り直したら元の場所・状態のまま現れる(OwnerAwayStash。ユーザーの指定。前はオニヨンに戻していた)。
// ビーグル号で出したオッチンはビーグル号に戻る(ユーザーの指定)。
// (オッチン: 読みこまれていなかったものは、BeagleReturn.tickOatchi が同じ時間待ってから戻す)
// ・出た瞬間: 読みこまれているピクミン・芽を全部しまう(onPlayerLoggedOut)
// ・そのとき読みこまれていなかった場所のピクミン・芽: あとで読みこまれて、持ち主がいないまま
//   OFFLINE_RETURN_TICKS たったらしまう(PikminEntity / PikminSproutEntity の tickOwnerOffline)
// ・returnToOnion は、いまはこのしくみでは使っていない(残してある)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class OwnerLeaveReturn {

    // ★持ち主がいないまま、この時間(tick)たったら戻る(200tick = 10秒)。
    //   ワールドを開いた直後、ホストが入る前にピクミンを戻してしまわないように、少し待つ
    public static final int OFFLINE_RETURN_TICKS = 200;
    // ★持ち主がいるか確かめる間かく(20tick = 1秒)
    public static final int CHECK_INTERVAL = 20;

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity().level().isClientSide || event.getEntity().getServer() == null) {
            return;
        }
        UUID owner = event.getEntity().getUUID();
        MinecraftServer server = event.getEntity().getServer();
        // ワールドを閉じるとき(ひとり用・ホストが抜ける)は、そのまま保存する(戻さない)
        if (!server.isRunning()) {
            return;
        }
        List<PikminEntity> list = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            list.addAll(level.getEntities(EntityTypeTest.forClass(PikminEntity.class),
                    p -> p.isAlive() && owner.equals(p.getOwnerUUID())));   // 住人・係もふくめ全部(ユーザーの指定)
        }
        for (PikminEntity pikmin : list) {
            OwnerAwayStash.stash(pikmin, owner);   // いっしょに消えて、入り直したら元の場所に戻る(ユーザーの指定。前はオニヨンに戻していた)
        }
        List<PikminSproutEntity> sprouts = new ArrayList<>();   // 埋まっている芽も同じ
        for (ServerLevel level : server.getAllLevels()) {
            sprouts.addAll(level.getEntities(EntityTypeTest.forClass(PikminSproutEntity.class),
                    s -> s.isAlive() && owner.equals(s.getOwnerId())));
        }
        for (PikminSproutEntity sprout : sprouts) {
            OwnerAwayStash.stash(sprout, owner);
        }
        // ビーグル号で出したオッチンも、ビーグル号に戻す(ユーザーの指定: ゲストが抜けると取り残されていた)。
        // 抜けた人が乗っていたオッチンは、マイクラがプレイヤーといっしょに保存して消し、次に入ったときに戻すので、そのまま
        List<OatchiEntity> oatchis = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            oatchis.addAll(level.getEntities(EntityTypeTest.forClass(OatchiEntity.class),
                    o -> o.isAlive() && owner.equals(o.getBeagleOwnerId())
                            && o.getPersistentData().getBoolean(BeagleOatchi.FROM_BEAGLE)));
        }
        for (OatchiEntity oatchi : oatchis) {
            if (!oatchi.hasPassenger(e -> e instanceof net.minecraft.world.entity.player.Player)) {
                BeagleOatchi.store(oatchi, null, false);
            }
        }
    }

    // 持ち主がサーバーにいるか(どのワールドでもよい)
    public static boolean isOwnerOnline(PikminEntity pikmin) {
        UUID owner = pikmin.getOwnerUUID();
        MinecraftServer server = pikmin.getServer();
        return owner == null || server == null || server.getPlayerList().getPlayer(owner) != null;
    }

    // 1匹をオニヨンに戻す(帰還の鐘と同じ: 数を足して、花・つぼみを覚えて、消える)。
    // 運んでいたアイテムは、その場に落とす。オニヨンがいっぱい(上限)なら、戻らずに残る
    public static void returnToOnion(PikminEntity pikmin) {
        UUID owner = pikmin.getOwnerUUID();
        if (owner == null || !(pikmin.level() instanceof ServerLevel level)) {
            return;
        }
        OnionStorage storage = OnionStorage.get(level);
        PikminColor color = pikmin.getPikminColor();
        if (storage.addPikmin(owner, color, 1) <= 0) {
            return;
        }
        storage.remember(owner, color, pikmin);   // 名前・ベテランも覚える
        pikmin.getItemCarrier().dropAll();
        level.sendParticles(ParticleTypes.POOF, pikmin.getX(), pikmin.getY() + 0.3D, pikmin.getZ(),
                3, 0.1D, 0.1D, 0.1D, 0.02D);
        pikmin.discard();
    }
}
