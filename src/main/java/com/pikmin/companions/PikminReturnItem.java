package com.pikmin.companions;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;

// 帰還の鐘: 使うと、自分のピクミンすべてが、オニヨンの中に戻る
public class PikminReturnItem extends Item {

    public PikminReturnItem(Item.Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            int total = returnAll(serverPlayer);

            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    PikminSounds.HOMESICK_SIGNAL.get(), SoundSource.PLAYERS, 1.0F, 1.0F);

            if (total > 0) {
                player.displayClientMessage(PikminText.msg("return_done", total), true);
            } else {
                player.displayClientMessage(PikminText.msg("return_none"), true);
            }
        }

        // 連打できないように1秒(20tick)のクールダウン
        player.getCooldowns().addCooldown(this, 80);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    // 自分のピクミン(連れ歩き中+解散中)をすべて集めて、オニヨンの中の数に加えて、消す。戻した数を返す
    private int returnAll(ServerPlayer player) {
        // 読み込まれている全ワールドから、自分のピクミン(飛んでいる最中のものは除く)を、色ごとに集める
        Map<PikminColor, List<PikminEntity>> byColor = new EnumMap<>(PikminColor.class);
        for (ServerLevel level : player.server.getAllLevels()) {
            for (PikminEntity pikmin : level.getEntities(
                    EntityTypeTest.forClass(PikminEntity.class),
                    p -> p.isAlive()
                            && player.getUUID().equals(p.getOwnerUUID()))) {
                byColor.computeIfAbsent(pikmin.getPikminColor(), c -> new ArrayList<>()).add(pikmin);
            }
        }

        OnionStorage storage = OnionStorage.get(player.serverLevel());
        int total = 0;

        for (Map.Entry<PikminColor, List<PikminEntity>> entry : byColor.entrySet()) {
            List<PikminEntity> list = entry.getValue();

            // 実際にオニヨンの中に入った数だけ、ピクミンを消す(上限を超える分は、残る)
            int added = storage.addPikmin(player.getUUID(), entry.getKey(), list.size());
            for (int i = 0; i < added; i++) {
                PikminEntity pikmin = list.get(i);
                // 花・つぼみは、育ち具合を覚えてから、戻す
                storage.remember(player.getUUID(), entry.getKey(), pikmin);   // 名前・ベテランも覚える
                if (pikmin.level() instanceof ServerLevel level) {
                    level.sendParticles(ParticleTypes.POOF,
                            pikmin.getX(), pikmin.getY() + 0.3D, pikmin.getZ(),
                            3, 0.1D, 0.1D, 0.1D, 0.02D);
                }
                pikmin.discard();
            }
            total += added;
        }
        return total;
    }
}