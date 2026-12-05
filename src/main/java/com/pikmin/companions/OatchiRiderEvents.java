package com.pikmin.companions;

import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// オッチンに乗っている人は、窒息・押し合いのダメージを受けない。
// 乗った人は背が高くなる(オッチンの背中 + 人の背)ので、天井の低い通路・階段を速く降りると、頭が天井に入って窒息していた。
// 動くのはオッチン(壁を通りぬけない)なので、乗った人が壁をすりぬけることはない
// 押し合い(圧死)のダメージも受けない: 乗って突進して敵に当たると、お尻のピクミンを背中の1点から前へ投げ出すので、
// その瞬間に大勢のピクミンが乗った人と重なって、押し合いのダメージ(6)を受けていた(調べる記録で分かった)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class OatchiRiderEvents {

    @SubscribeEvent
    public static void onAttack(LivingAttackEvent event) {
        if (event.getEntity() instanceof Player player
                && player.getVehicle() instanceof OatchiEntity
                && (event.getSource().is(DamageTypes.IN_WALL) || event.getSource().is(DamageTypes.CRAMMING))) {
            event.setCanceled(true);
        }
    }
}
