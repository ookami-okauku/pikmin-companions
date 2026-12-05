package com.pikmin.companions;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// ヘッドランプの光(サーバー)。装備しているプレイヤーの頭の位置(だめなら足の位置)の空気・水に、見えない光源ブロック(明るさ LIGHT_LEVEL)を置き、
// 動いたら前の光を消して新しい所に置く。外した・ログアウト・世界を移った・倒された・サーバーを止めるときは、光を消す。
// 置くのは空気か水の所だけ(ほかのブロックは消さない)。消すときも、自分が置いた光源ブロックのままのときだけ
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class HeadlampLight {

    // ★明るさ(0〜15。15 = たいまつより明るい、いちばん明るい)
    private static final int LIGHT_LEVEL = 15;

    private record Placed(ResourceKey<Level> dimension, BlockPos pos) {
    }

    private static final Map<UUID, Placed> PLACED = new HashMap<>();

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        Placed old = PLACED.get(player.getUUID());
        if (!HeadlampItem.isWearing(player) || player.isSpectator() || !player.isAlive()) {
            if (old != null) {
                remove(player.getUUID());
            }
            return;
        }
        BlockPos eye = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        if (old != null && old.dimension() == level.dimension() && old.pos().equals(eye)) {
            return;   // 動いていない
        }
        BlockPos target = canPlace(level, eye) ? eye : (canPlace(level, player.blockPosition()) ? player.blockPosition() : null);
        if (old != null && old.dimension() == level.dimension() && old.pos().equals(target)) {
            return;
        }
        if (old != null) {
            remove(player.getUUID());
        }
        if (target != null) {
            boolean water = level.getFluidState(target).is(Fluids.WATER);
            BlockState light = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LIGHT_LEVEL)
                    .setValue(BlockStateProperties.WATERLOGGED, water);
            level.setBlock(target, light, 3);
            PLACED.put(player.getUUID(), new Placed(level.dimension(), target));
        }
    }

    // 光を置ける所: 空気か、水の源(流れている水には置かない)
    private static boolean canPlace(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return true;
        }
        return state.is(Blocks.WATER) && level.getFluidState(pos).isSource();
    }

    // 置いた光を消す(自分が置いた光源ブロックのままのときだけ。水の中なら水に戻す)
    private static void remove(UUID id) {
        Placed placed = PLACED.remove(id);
        if (placed == null) {
            return;
        }
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        ServerLevel level = server.getLevel(placed.dimension());
        if (level == null || !level.isLoaded(placed.pos())) {
            return;
        }
        BlockState state = level.getBlockState(placed.pos());
        if (state.is(Blocks.LIGHT)) {
            boolean water = state.getValue(BlockStateProperties.WATERLOGGED);
            level.setBlock(placed.pos(), water ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (UUID id : PLACED.keySet().toArray(new UUID[0])) {
            remove(id);
        }
    }
}
