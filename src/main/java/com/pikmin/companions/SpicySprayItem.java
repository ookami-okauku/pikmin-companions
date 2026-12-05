package com.pikmin.companions;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.joml.Vector3f;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.world.level.entity.EntityTypeTest;

// ゲキカラスプレー: 連れ歩き中のピクミンに使うと、近くのピクミンとオッチンが、
// 花になって、10秒間、攻撃力と素早さが上がる(赤いもくもくが体を覆う)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class SpicySprayItem extends Item {

    // ---- 数字を変えると、強さが変わる ----
    private static final int DURATION_TICKS = 200;       // 効く時間(200tick = 10秒)
    private static final double ATTACK_BONUS = 0.5D;     // 攻撃力 +50%
    private static final double SPEED_BONUS = 0.4D;      // 素早さ +40%

    // 倍率を付け外しするための目印
    private static final UUID ATTACK_ID = UUID.fromString("7c1d2e3f-4a5b-4c6d-8e9f-0a1b2c3d4e01");
    private static final UUID SPEED_ID = UUID.fromString("7c1d2e3f-4a5b-4c6d-8e9f-0a1b2c3d4e02");
    private static final UUID FLYING_ID = UUID.fromString("7c1d2e3f-4a5b-4c6d-8e9f-0a1b2c3d4e03");

    // 効いている最中の記録(だれが・いつまで)
    private static final Map<UUID, Long> ACTIVE = new HashMap<>();

    public SpicySprayItem(Item.Properties properties) {
        super(properties);
    }

    // 使う。clicked は、右クリックしたピクミン
    public static void apply(ServerPlayer player, PikminEntity clicked, ItemStack stack) {
        if (!clicked.isFollowing()) {
            player.displayClientMessage(PikminText.msg("nectar_need_following"), true);
            return;
        }
        if (!(clicked.level() instanceof ServerLevel level)) {
            return;
        }

        // 自分の、連れ歩き中のピクミンとオッチンは、全員が対象(距離・数の制限なし)
        List<? extends PikminEntity> pikmins = level.getEntities(
                EntityTypeTest.forClass(PikminEntity.class),
                p -> p.isAlive()
                        && p.isFollowing()
                        && !p.isThrown()
                        && player.getUUID().equals(p.getOwnerUUID())
                        && !(p instanceof GlowPikminEntity glow && glow.isFlashMerged()));
        List<? extends OatchiEntity> oatchis = level.getEntities(
                EntityTypeTest.forClass(OatchiEntity.class),
                o -> o.isAlive() && o.isOwnedBy(player) && o.isFollowing());

        if (pikmins.isEmpty() && oatchis.isEmpty()) {
            player.displayClientMessage(PikminText.msg("spray_none_nearby"), true);
            return;   // スプレーは、減らない
        }

        int pikminCount = pikmins.size();
        long until = level.getGameTime() + DURATION_TICKS;

        for (PikminEntity pikmin : pikmins) {
            if (pikmin.supportsGrowth()) {
                pikmin.setGrowthStage(PikminEntity.STAGE_FLOWER);   // 花にする
            }
            buff(pikmin, true, until);
        }
        for (OatchiEntity oatchi : oatchis) {
            buff(oatchi, false, until);
        }

        level.playSound(null, clicked.getX(), clicked.getY(), clicked.getZ(),
                PikminSounds.SPICY_SPRAY_USE.get(), SoundSource.NEUTRAL, 1.0F, 0.8F);
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        player.swing(InteractionHand.MAIN_HAND, true);
        player.displayClientMessage(PikminText.msg("spray_done", pikminCount, oatchis.size()), true);
    }

    // 攻撃力と素早さを上げて、終わる時刻を記録する(もう効いているなら、時間をやり直す)
    private static void buff(LivingEntity entity, boolean flying, long until) {
        setModifier(entity, Attributes.ATTACK_DAMAGE, ATTACK_ID, ATTACK_BONUS);
        setModifier(entity, Attributes.MOVEMENT_SPEED, SPEED_ID, SPEED_BONUS);
        if (flying) {
            setModifier(entity, Attributes.FLYING_SPEED, FLYING_ID, SPEED_BONUS);
        }
        ACTIVE.put(entity.getUUID(), until);
    }

    private static void setModifier(LivingEntity entity, Attribute attribute, UUID id, double bonus) {
        AttributeInstance instance = entity.getAttribute(attribute);
        if (instance == null) {
            return;   // その項目を持たない子(飛ばない色の、飛ぶ速さ)
        }
        instance.removeModifier(id);
        instance.addTransientModifier(new AttributeModifier(id, "Spicy spray",
                bonus, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    private static void clearModifiers(LivingEntity entity) {
        for (Attribute attribute : new Attribute[] {
                Attributes.ATTACK_DAMAGE, Attributes.MOVEMENT_SPEED, Attributes.FLYING_SPEED}) {
            AttributeInstance instance = entity.getAttribute(attribute);
            if (instance != null) {
                instance.removeModifier(ATTACK_ID);
                instance.removeModifier(SPEED_ID);
                instance.removeModifier(FLYING_ID);
            }
        }
    }

    // 毎tick: 赤いもくもくを出して、時間が来たら元に戻す
    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        if (ACTIVE.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        Iterator<Map.Entry<UUID, Long>> it = ACTIVE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> entry = it.next();
            Entity entity = level.getEntity(entry.getKey());
            boolean expired = now >= entry.getValue();

            if (entity instanceof LivingEntity living && living.isAlive()) {
                if (expired) {
                    clearModifiers(living);
                    it.remove();
                } else if (now % 2 == 0) {
                    // 赤いもくもく(体のまわりに、赤い煙の粒)
                    level.sendParticles(new DustParticleOptions(new Vector3f(1.0F, 0.1F, 0.05F), 1.6F),
                            living.getX(), living.getY() + living.getBbHeight() * 0.5D, living.getZ(),
                            4, living.getBbWidth() * 0.5D, living.getBbHeight() * 0.4D,
                            living.getBbWidth() * 0.5D, 0.0D);
                    if (now % 6 == 0) {
                        level.sendParticles(ParticleTypes.LARGE_SMOKE,
                                living.getX(), living.getY() + living.getBbHeight() * 0.6D, living.getZ(),
                                1, living.getBbWidth() * 0.3D, living.getBbHeight() * 0.3D,
                                living.getBbWidth() * 0.3D, 0.01D);
                    }
                }
            } else if (expired || (entity != null && !entity.isAlive())) {
                it.remove();   // 死んだ・時間切れ(見つからない子は、時間切れまで待つ)
            }
        }
    }
}