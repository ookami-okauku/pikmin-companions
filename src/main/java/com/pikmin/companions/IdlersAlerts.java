package com.pikmin.companions;

import java.util.List;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import net.minecraft.world.level.entity.EntityTypeTest;

/** ヒマジン笛: 解散状態のオッチン・ピクミンを、連れ歩き状態にする */
public class IdlersAlerts {
    public static final String MOD_ID = "pikmin_companions_mod";

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MOD_ID);

    public static final RegistryObject<Item> IDLERS_ALERT = ITEMS.register("idlers_alert",
            () -> new IdlersAlertItem(new Item.Properties().stacksTo(1)));

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }

    public static class IdlersAlertItem extends Item {

        public IdlersAlertItem(Item.Properties properties) {
            super(properties);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);

            if (!level.isClientSide) {
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        PikminSounds.IDLERS_ALERT.get(), SoundSource.PLAYERS, 1.0F, 1.0F);

                int pikminCount = 0;
                int oatchiCount = 0;

                ServerLevel serverLevel = (ServerLevel) level;

                List<? extends PikminEntity> pikmins = serverLevel.getEntities(
                        EntityTypeTest.forClass(PikminEntity.class),
                        p -> p.isAlive()
                                && player.getUUID().equals(p.getOwnerUUID())
                                && p.isDismissed()
                                && !p.isHomeBound());   // 係・住人は呼ばない(ユーザーの指定)
                int dancing = 0;
                for (PikminEntity pikmin : pikmins) {
                    if (pikmin.isDancing()) {
                        dancing++;   // 興奮状態のピクミンは、呼んでも戻らない(ユーザーの指定)
                        continue;
                    }
                    pikmin.cureByWhistle();   // 毒・ウィザー・火を治して、パニックをやめる(ピクミンホイッスルと同じ)
                    pikmin.callByWhistle();
                    puff(level, pikmin);
                    pikminCount++;
                }

                List<? extends OatchiEntity> oatchis = serverLevel.getEntities(
                        EntityTypeTest.forClass(OatchiEntity.class),
                        o -> o.isAlive()
                                && o.isOwnedBy(player)
                                && o.isDismissed());
                for (OatchiEntity oatchi : oatchis) {
                    oatchi.setFollowing(true);
                    puff(level, oatchi);
                    oatchiCount++;
                }

                if (pikminCount + oatchiCount > 0) {
                    player.displayClientMessage(oatchiCount > 0
                            ? PikminText.msg("idlers_called_both", pikminCount, oatchiCount)
                            : PikminText.msg("idlers_called", pikminCount), true);
                } else if (dancing == 0) {   // 興奮状態のピクミンしかいないときは、メッセージを出さない
                    player.displayClientMessage(PikminText.msg("idlers_none"), true);
                }
            }

            player.getCooldowns().addCooldown(this, 86);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        private static void puff(Level level, net.minecraft.world.entity.Entity target) {
            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                        target.getX(), target.getY() + target.getBbHeight() + 0.2D, target.getZ(),
                        5, 0.3D, 0.2D, 0.3D, 0.0D);
            }
        }
    }
}