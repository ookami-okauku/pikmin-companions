package com.pikmin.companions;

import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

// 女王のエキス(クイーンチャッピーが落とす)。飲むと、しばらく最大体力が増えて、体力が回復する。
// 食べ物ではないので、おなかがいっぱいでも飲める。効果はマイクラの「体力増強」を使う
public class EmpressEssenceItem extends Item {

    // ★飲むのにかかる時間(tick)。32 = 1.6秒(ポーションと同じ)
    public static final int DRINK_TICKS = 32;
    // ★体力増強のレベル(0 = I、1 = II)。II で最大体力 +8(ハート4個)
    public static final int BOOST_AMPLIFIER = 1;
    // ★体力増強の時間(tick)。6000 = 5分
    public static final int BOOST_TICKS = 6000;
    // ★飲んだときに回復する体力(8 = ハート4個)
    public static final float HEAL_AMOUNT = 8.0F;

    public EmpressEssenceItem(Properties properties) {
        super(properties);
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return DRINK_TICKS;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.DRINK;   // 飲むアニメと、飲む音(ゴクゴク)
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return ItemUtils.startUsingInstantly(level, player, hand);   // おなかに関係なく、飲み始める
    }

    // 飲み終わった(途中でやめたときは、ここは呼ばれない = 消費しない)
    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (level.isClientSide || !(entity instanceof Player player)) {
            return stack;
        }
        applyBoost(player);

        if (player instanceof ServerPlayer serverPlayer) {
            CriteriaTriggers.CONSUME_ITEM.trigger(serverPlayer, stack);
        }
        player.awardStat(Stats.ITEM_USED.get(this));
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);   // クリエイティブでは減らない
        }
        return stack;
    }

    // 最大体力を増やしてから、体力を回復する(サーバーだけ)
    private static void applyBoost(Player player) {
        float healthBefore = player.getHealth();
        MobEffectInstance current = player.getEffect(MobEffects.HEALTH_BOOST);

        boolean stronger = current != null && current.getAmplifier() > BOOST_AMPLIFIER;
        boolean sameAndLonger = current != null && current.getAmplifier() == BOOST_AMPLIFIER
                && (current.isInfiniteDuration() || current.getDuration() >= BOOST_TICKS);
        // より強い体力増強・同じ強さで残りが長いときは、そのまま(上書き・短くしない)
        if (!stronger && !sameAndLonger) {
            player.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, BOOST_TICKS, BOOST_AMPLIFIER));
        }

        // 効果をかけ直すと、マイクラが体力をいったん元の最大に切りつめることがあるので、飲む前の体力から回復する
        float healed = Math.min(healthBefore + HEAL_AMOUNT, player.getMaxHealth());
        if (healed > player.getHealth()) {
            player.setHealth(healed);
        }
    }
}
