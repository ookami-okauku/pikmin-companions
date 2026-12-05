package com.pikmin.companions;

import java.util.HashMap;
import java.util.Map;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// プレイヤーが置いたブロックを覚えておく(世界ごと。SavedData "pikmin_placed_blocks")。
// ダマグモキャノンの弾が当たり続けると、プレイヤーが置いたブロックだけ壊れる(ユーザーの指定。自然のブロックは壊れない)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class PlacedBlocks extends SavedData {

    private static final String FILE_NAME = "pikmin_placed_blocks";

    // ---- ★弾で壊れるまで(ユーザーの指定: かたさで変える) ----
    // 壊れるまでの弾の数 = ブロックのかたさ × これ(土0.5→2発、石1.5→6発、丸石・木材2→8発、鉄ブロック5→20発、黒曜石50→200発)
    private static final float HITS_PER_HARDNESS = 4.0F;
    // この時間(tick)弾が当たらないと、ヒビは数え直し(200 = 10秒)
    private static final int RESET_TICKS = 200;
    // 壊れたときのアイテムは、ツルハシで壊したのと同じに落とす(ユーザーの指定。ネザライトのツルハシ = 黒曜石なども落ちる)
    private static final ItemStack DROP_TOOL = new ItemStack(Items.NETHERITE_PICKAXE);

    private final LongSet placed = new LongOpenHashSet();
    // 弾が当たった数(保存しない): 場所 → [当たった数, 最後に当たった時刻]
    private final Map<Long, long[]> damage = new HashMap<>();

    public static PlacedBlocks get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(PlacedBlocks::load, PlacedBlocks::new, FILE_NAME);
    }

    private static PlacedBlocks load(CompoundTag tag) {
        PlacedBlocks data = new PlacedBlocks();
        for (long pos : tag.getLongArray("Placed")) {
            data.placed.add(pos);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putLongArray("Placed", this.placed.toLongArray());
        return tag;
    }

    public boolean isPlaced(BlockPos pos) {
        return this.placed.contains(pos.asLong());
    }

    private void mark(BlockPos pos, boolean value) {
        boolean changed = value ? this.placed.add(pos.asLong()) : this.placed.remove(pos.asLong());
        if (changed) {
            this.setDirty();
        }
        if (!value) {
            this.damage.remove(pos.asLong());
        }
    }

    // ---- 置いた・壊した ----

    // 覚えるのは、プレイヤーが手に持っているブロックのアイテムで置いたブロックだけ。
    // Forge は、どのアイテムを使ったときも変わったブロックを全部「置いた」と知らせるので、骨粉で苗木を育てると
    // 木の幹と葉が全部「置いた」になっていた(整地で木がまとめてくずれなかった)
    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof Player player) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        PlacedBlocks data = get(level);
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            // ドア・ベッドなど、2マス以上のブロック
            for (BlockSnapshot snapshot : multi.getReplacedBlockSnapshots()) {
                if (isHeldBlock(player, level.getBlockState(snapshot.getPos()))) {
                    data.mark(snapshot.getPos(), true);
                }
            }
        } else if (isHeldBlock(player, event.getPlacedBlock())) {
            data.mark(event.getPos(), true);
        }
    }

    // そのブロックが、プレイヤーが手に持っているブロックのアイテム(メインかオフハンド)のブロックか
    private static boolean isHeldBlock(Player player, BlockState state) {
        for (ItemStack held : new ItemStack[]{player.getMainHandItem(), player.getOffhandItem()}) {
            if (held.getItem() instanceof net.minecraft.world.item.BlockItem blockItem && state.is(blockItem.getBlock())) {
                return true;
            }
        }
        return false;
    }

    // 苗木が木に育つとき: 苗木の場所(植えたので「置いた」になっている)を忘れる。
    // 忘れないと、育った木の根元の幹が「置いたブロック」になって、整地のピクミンが切らなかった
    @SubscribeEvent
    public static void onSaplingGrow(net.minecraftforge.event.level.SaplingGrowTreeEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            get(level).mark(event.getPos(), false);
        }
    }

    // 整地のピクミンが壊した場所を忘れる(LevelingDigGoal)
    public void forget(BlockPos pos) {
        this.mark(pos, false);
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            get(level).mark(event.getPos(), false);
        }
    }

    // ---- ダマグモキャノンの弾が当たった(ManAtLegsBulletEntity) ----

    public static void hitByBullet(ServerLevel level, BlockPos pos, @Nullable Entity shooter) {
        PlacedBlocks data = get(level);
        if (!data.isPlaced(pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty()) {
            data.mark(pos, false);   // もうない(ほかの方法で消えた)
            return;
        }
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0.0F) {
            return;   // 岩盤など、壊せないブロック
        }
        int needed = Math.max(1, (int) Math.ceil(hardness * HITS_PER_HARDNESS));
        long now = level.getGameTime();
        long[] d = data.damage.computeIfAbsent(pos.asLong(), k -> new long[] {0, now});
        if (now - d[1] > RESET_TICKS) {
            d[0] = 0;
        }
        d[0]++;
        d[1] = now;
        int breakerId = breakerId(pos);
        if (d[0] < needed) {
            // ヒビの見た目(マイクラの、掘っているときのヒビ 0〜9)
            level.destroyBlockProgress(breakerId, pos, (int) (d[0] * 10 / needed));
            return;
        }
        // 壊れる: ツルハシで壊したのと同じアイテムを落とす
        level.destroyBlockProgress(breakerId, pos, -1);
        BlockEntity blockEntity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        Block.dropResources(state, level, pos, blockEntity, shooter, DROP_TOOL);
        level.destroyBlock(pos, false, shooter);
        data.mark(pos, false);
    }

    // ヒビの見た目の番号(場所ごとに別。プレイヤーの番号とかさならないように、負の数)
    private static int breakerId(BlockPos pos) {
        return -1 - (Long.hashCode(pos.asLong()) & 0x3FFFFFFF);
    }
}
