package com.pikmin.companions;

import javax.annotation.Nullable;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

// ロックオンレンズ。持ち物(オフハンドも)に入れておくと、ピクミンハンドで投げたピクミンが、
// レティクルの近くの敵に向かって飛ぶ(ロックオン)。紫ピクミンは、その敵の真上へ飛んでから急降下する
public class LockOnLensItem extends Item {

    // ★ロックオンできる距離(ブロック)と、レティクルの向きからのずれの角度(度。これより内がわの敵)
    private static final double LOCK_RANGE = 12.0D;
    private static final double LOCK_ANGLE_DEG = 12.0D;
    // ★ロックオンした敵を光らせる時間(tick。輪郭が見える)
    private static final int MARK_TICKS = 20;

    public LockOnLensItem(Item.Properties properties) {
        super(properties);
    }

    // 持ち物(手・オフハンドも)に、ロックオンレンズがあるか
    public static boolean hasLens(Player player) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.getItem() instanceof LockOnLensItem) {
                return true;
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.getItem() instanceof LockOnLensItem) {
                return true;
            }
        }
        // インベントリのアクセサリの枠に入れていても効く(AccessorySlots)
        return AccessorySlots.any(player, stack -> stack.getItem() instanceof LockOnLensItem);
    }

    // レティクルの向きにいちばん近い敵(LOCK_RANGE 以内・LOCK_ANGLE_DEG 以内・見えている敵)。いなければ null。
    // 見つかったら、その敵を少しの間光らせる
    @Nullable
    public static LivingEntity findTarget(Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        double minCos = Math.cos(Math.toRadians(LOCK_ANGLE_DEG));
        AABB box = player.getBoundingBox().inflate(LOCK_RANGE);

        LivingEntity best = null;
        double bestCos = minCos;
        // (中立mob は、使う人の「ピクミンの設定」しだい)
        for (LivingEntity m : player.level().getEntitiesOfClass(LivingEntity.class, box,
                e -> PikminSettings.isTargetFor(player, e, false))) {
            Vec3 to = m.position().add(0.0D, m.getBbHeight() * 0.5D, 0.0D).subtract(eye);
            double dist = to.length();
            if (dist < 0.5D || dist > LOCK_RANGE) {
                continue;
            }
            double cos = to.scale(1.0D / dist).dot(look);
            if (cos >= bestCos && player.hasLineOfSight(m)) {
                best = m;
                bestCos = cos;
            }
        }
        if (best != null) {
            best.addEffect(new MobEffectInstance(MobEffects.GLOWING, MARK_TICKS, 0, false, false));
        }
        return best;
    }
}
