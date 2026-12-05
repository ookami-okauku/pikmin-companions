package com.pikmin.companions;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 土・石・丸石・深層岩(の丸石)を掘ると、ときどき、シザイが落ちる。置いたブロックでは、出ない。
// 整地のピクミンが掘ったときも、手で掘ったときと同じ確率で出る(ユーザーの指定 A。正しい道具で掘ったことにする。rollForLeveling)
@Mod.EventBusSubscriber(modid = Beagles.MOD)
public class RawMaterialDrops {

    // 整地で「持ち主が壊してよいか」を確かめる BreakEvent を送っている間は true(そのときはシザイを出さない・置いた記録も消さない)
    private static boolean checkingOnly = false;

    // ---- 出る確率 ----
    private static final double DIRT_CHANCE = 1.0D / 64.0D;          // 土
    private static final double STONE_CHANCE = 2.0D / 64.0D;         // 石・丸石
    private static final double DEEPSLATE_CHANCE = 3.0D / 64.0D;     // 深層岩・深層岩の丸石
    private static final double TEST_MULTIPLIER = 1.0D;              // 確認用: 大きくすると、出やすくなる(通常は 1.0)

    // プレイヤー(など)がブロックを置いた: その場所は、記録する
    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level && baseChance(event.getPlacedBlock()) > 0.0D) {
            PlacedBlockData.get(level).add(event.getPos());
        }
    }

    // 水と溶岩で、丸石・石ができた(丸石製造機): その場所も、記録する
    @SubscribeEvent
    public static void onFluidPlace(BlockEvent.FluidPlaceBlockEvent event) {
        if (event.getLevel() instanceof ServerLevel level && baseChance(event.getNewState()) > 0.0D) {
            PlacedBlockData.get(level).add(event.getPos());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || checkingOnly) {
            return;
        }

        // 置いたブロックだった: 記録を消して、シザイは出さない
        boolean wasPlaced = PlacedBlockData.get(level).remove(event.getPos());

        Player player = event.getPlayer();
        if (wasPlaced || player == null || player.isCreative() || player instanceof FakePlayer) {
            return;
        }

        BlockState state = event.getState();
        double chance = baseChance(state) * TEST_MULTIPLIER;
        if (chance <= 0.0D) {
            return;
        }
        // 石・深層岩などは、つるはしなど、正しい道具で掘ったときだけ
        if (!player.hasCorrectToolForDrops(state)) {
            return;
        }
        if (level.random.nextDouble() >= chance) {
            return;
        }

        // ブロックの位置に、アイテムとして落とす
        Block.popResource(level, event.getPos(), new ItemStack(Beagles.RAW_MATERIAL.get()));
    }

    // 整地: 壊してよいかを確かめる BreakEvent を送る(シザイのくじはここでは引かない)。取り消されたら true
    public static boolean postLevelingCheck(BlockEvent.BreakEvent event) {
        checkingOnly = true;
        try {
            return net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(event);
        } finally {
            checkingOnly = false;
        }
    }

    // 整地のピクミンが壊したブロック: 手で掘ったときと同じ確率でシザイ(正しい道具で掘ったことにする)。
    // 置いたブロック・持ち主がクリエイティブなら出ない。当たれば1個、はずれ・出ないブロックなら空
    public static ItemStack rollForLeveling(ServerLevel level, net.minecraft.core.BlockPos pos, BlockState state,
                                            @javax.annotation.Nullable Player owner) {
        boolean wasPlaced = PlacedBlockData.get(level).remove(pos);
        double chance = baseChance(state) * TEST_MULTIPLIER;
        if (wasPlaced || chance <= 0.0D || (owner != null && owner.isCreative()) || level.random.nextDouble() >= chance) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(Beagles.RAW_MATERIAL.get());
    }

    private static double baseChance(BlockState state) {
        if (state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK)
                || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.PODZOL)) {
            return DIRT_CHANCE;
        }
        if (state.is(Blocks.STONE) || state.is(Blocks.COBBLESTONE)) {
            return STONE_CHANCE;
        }
        if (state.is(Blocks.DEEPSLATE) || state.is(Blocks.COBBLED_DEEPSLATE)) {
            return DEEPSLATE_CHANCE;
        }
        return 0.0D;
    }
}