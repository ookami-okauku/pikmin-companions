package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

// 野生のオニヨンを、色ごとに初めて見つけたとき(10ブロック以内で、前方に見えるとき)に、音を鳴らす
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class OnionDiscoveryEvents {

    private static final double RANGE = 10.0D;          // 見つける距離(ブロック)
    private static final double MIN_LOOK_DOT = 0.3D;    // 正面からの角度(0.3 = 約70度以内。小さいほど、広い)
    private static final int CHECK_INTERVAL = 10;       // 何tickごとに探すか(10 = 0.5秒)

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side.isClient()) {
            return;
        }
        if (!(event.player instanceof ServerPlayer player) || player.isSpectator()
                || player.tickCount % CHECK_INTERVAL != 0) {
            return;
        }

        ServerLevel level = player.serverLevel();
        OnionDiscovery discovery = OnionDiscovery.get(level);

        String found = findNewOnion(level, player, discovery);
        if (found == null) {
            return;
        }

        discovery.markDiscovered(player.getUUID(), found);
        // 見つけたプレイヤーだけに、聞こえる
        player.playNotifySound(PikminSounds.ONION_DISCOVERY.get(), SoundSource.NEUTRAL, 1.0F, 1.0F);
    }

    // まだ見つけていない色の野生のオニヨンが、前方に見えていれば、そのブロックIDを返す(なければnull)
    private static String findNewOnion(ServerLevel level, ServerPlayer player, OnionDiscovery discovery) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);
        int chunkX = player.blockPosition().getX() >> 4;
        int chunkZ = player.blockPosition().getZ() >> 4;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX + dx, chunkZ + dz);
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    // 野生のオニヨンと、ガーリップが、見つける対象
                    if (!(be instanceof WildOnionBlockEntity) && !(be instanceof FlarlicBlockEntity)) {
                        continue;
                    }
                    // このブロック(ディメンションと位置)を、見つけ済みなら飛ばす
                    String key = level.dimension().location() + "@" + be.getBlockPos().asLong();
                    if (discovery.hasDiscovered(player.getUUID(), key)) {
                        continue;
                    }
                    Vec3 target = Vec3.atCenterOf(be.getBlockPos());
                    if (eye.distanceToSqr(target) > RANGE * RANGE) {
                        continue;
                    }
                    Vec3 direction = target.subtract(eye).normalize();
                    if (look.dot(direction) < MIN_LOOK_DOT) {
                        continue;
                    }
                    BlockHitResult hit = level.clip(new ClipContext(eye, target,
                            ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
                    if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(be.getBlockPos())) {
                        return key;
                    }
                }
            }
        }
        return null;
    }
}