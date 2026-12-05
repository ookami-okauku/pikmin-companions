package com.pikmin.companions;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// ピクミンハンド・ピクミンホイッスルのプレゼント(ユーザーの指定。ピクミンバックパックは、ユーザーの指定でなくした。クラス名と保存の名前はそのまま): そのワールドで、プレイヤーがはじめてオニヨン(野生のオニヨン・置いたオニヨン)を
// 壊したとき、この2つもいっしょに落とす。プレイヤーごとに1回(マルチプレイでは、ホストもゲストも、それぞれ1回)。
// もらったかどうかは、ワールドのデータ(SavedData)にプレイヤーの UUID で覚える(死んでも、もう一度はもらえない)。
// クリエイティブで壊したときは、ほかのドロップと同じように落とさない(もらったことにもならない)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class BackpackGift extends SavedData {

    private static final String DATA_NAME = "pikmin_companions_backpack_gift";

    private final Set<UUID> received = new HashSet<>();

    public static BackpackGift get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(BackpackGift::load, BackpackGift::new, DATA_NAME);
    }

    // オニヨンを壊したとき(ほかの処理で取り消されたときは、なにもしない)
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBreak(BlockEvent.BreakEvent event) {
        Player player = event.getPlayer();
        Block block = event.getState().getBlock();
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level) || player == null
                || player.isCreative() || player.isSpectator()
                || !(block instanceof OnionBlock || block instanceof WildOnionBlock)) {
            return;
        }
        BackpackGift data = get(level);
        if (!data.received.add(player.getUUID())) {
            return;   // もう、もらっている
        }
        data.setDirty();
        Block.popResource(level, event.getPos(), new ItemStack(PikminCompanionsMod.PIKMIN_HAND.get()));      // ピクミンハンド
        Block.popResource(level, event.getPos(), new ItemStack(PikminCompanionsMod.PIKMIN_WHISTLE.get()));   // ピクミンホイッスル
        player.displayClientMessage(PikminText.msg("backpack_gift"), true);
    }

    // ---- 保存 ----

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (UUID id : this.received) {
            list.add(NbtUtils.createUUID(id));
        }
        tag.put("Received", list);
        return tag;
    }

    private static BackpackGift load(CompoundTag tag) {
        BackpackGift data = new BackpackGift();
        ListTag list = tag.getList("Received", Tag.TAG_INT_ARRAY);
        for (Tag t : list) {
            data.received.add(NbtUtils.loadUUID(t));
        }
        return data;
    }
}
