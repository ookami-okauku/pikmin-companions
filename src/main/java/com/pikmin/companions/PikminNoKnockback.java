package com.pikmin.companions;

import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// ピクミンの攻撃では、相手がノックバックしない(ユーザーの指定)。
// 殴る・くっついて殴る・投げて当てる・突進・岩の頭突き など、ピクミンが与えたダメージのノックバックをすべて取り消す。
// マイクラはダメージを与えるとき、先に「最後に攻撃してきた相手」を覚えてから押し返すので、
// 押し返す瞬間に、このtickにピクミンから攻撃されたかで見分ける
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class PikminNoKnockback {

    @SubscribeEvent
    public static void onKnockBack(LivingKnockBackEvent event) {
        LivingEntity target = event.getEntity();
        if (target.getLastHurtByMob() instanceof PikminEntity
                && target.getLastHurtByMobTimestamp() == target.tickCount) {
            event.setCanceled(true);
        }
    }
}
