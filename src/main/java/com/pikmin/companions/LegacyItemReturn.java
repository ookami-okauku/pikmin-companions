package com.pikmin.companions;

import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.registries.MissingMappingsEvent;

// なくした入れ物の後かたづけ(ユーザーの指定で、アクセサリの枠とピクミンバックパックをなくした)。
// 前のセーブで、プレイヤーのデータ(getPersistentData)に入っていた中身は、ログインしたときに持ち物へ返す
// (入らなければ足元に落とす)。返したら、そのデータは消す
public class LegacyItemReturn {

    // 前の入れ物の、プレイヤーのデータでの名前と、マスの数
    private static final String[] OLD_KEYS = { "PikminAccessories", "PikminBackpack" };
    private static final int OLD_MAX_SLOTS = 27;

    // なくしたアイテムの登録名(前のセーブに残っていても、警告を出さずに消す)
    private static final String REMOVED_BACKPACK = "pikmin_backpack";
    // ピクミンハウス(ユーザーの指定でなくした。ブロック・アイテム・ブロックエンティティ)
    private static final String REMOVED_HOUSE = "pikmin_house";
    // 名前を変えたアイテム(前のセーブに残っていたら、新しい名前のアイテムに置きかえる)
    private static final String OLD_TREASURE_SENSOR = "treasure_sensor";   // → treasure_gauge
    private static final String OLD_COOKED_FEMALE_MEAT = "cooked_sheargrub_female_meat";   // → cooked_sheargrub_meat
    private static final String OLD_PAPER_WALL = "paper_wall";                 // → sand_wall(生き物)
    private static final String OLD_PAPER_WALL_EGG = "paper_wall_spawn_egg";   // → sand_wall_spawn_egg

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener(LegacyItemReturn::onLogin);
        MinecraftForge.EVENT_BUS.addListener(LegacyItemReturn::onMissingMappings);
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        for (String key : OLD_KEYS) {
            if (!player.getPersistentData().contains(key)) {
                continue;
            }
            NonNullList<ItemStack> items = NonNullList.withSize(OLD_MAX_SLOTS, ItemStack.EMPTY);
            ContainerHelper.loadAllItems(player.getPersistentData().getCompound(key), items);
            for (ItemStack stack : items) {
                if (stack.isEmpty()) {
                    continue;   // なくしたアイテム(バックパック)は、読みこむと空になる
                }
                ItemStack give = stack.copy();
                if (!player.getInventory().add(give) && !give.isEmpty()) {
                    player.drop(give, false);
                }
            }
            player.getPersistentData().remove(key);
        }
    }

    // 前のセーブにあった、なくしたアイテム(ピクミンバックパック)は、そのまま消す
    private static void onMissingMappings(MissingMappingsEvent event) {
        for (MissingMappingsEvent.Mapping<Item> mapping : event.getMappings(Registries.ITEM, PikminCompanionsMod.MODID)) {
            if (REMOVED_BACKPACK.equals(mapping.getKey().getPath()) || REMOVED_HOUSE.equals(mapping.getKey().getPath())) {
                mapping.ignore();
            } else if (OLD_TREASURE_SENSOR.equals(mapping.getKey().getPath())) {
                mapping.remap(EmpressBulblaxes.TREASURE_SENSOR.get());
            } else if (OLD_COOKED_FEMALE_MEAT.equals(mapping.getKey().getPath())) {
                mapping.remap(Sheargrubs.COOKED_SHEARGRUB_MEAT.get());   // 焼いたウジンコ♀の肉 → 焼いたウジンコの肉
            } else if (OLD_PAPER_WALL_EGG.equals(mapping.getKey().getPath())) {
                mapping.remap(BreakableWalls.SPAWN_EGGS.get(BreakableWallEntity.Kind.SAND).get());
            }
        }
        for (MissingMappingsEvent.Mapping<net.minecraft.world.level.block.Block> mapping
                : event.getMappings(Registries.BLOCK, PikminCompanionsMod.MODID)) {
            if (REMOVED_HOUSE.equals(mapping.getKey().getPath())) {
                mapping.ignore();
            }
        }
        for (MissingMappingsEvent.Mapping<net.minecraft.world.level.block.entity.BlockEntityType<?>> mapping
                : event.getMappings(Registries.BLOCK_ENTITY_TYPE, PikminCompanionsMod.MODID)) {
            if (REMOVED_HOUSE.equals(mapping.getKey().getPath())) {
                mapping.ignore();
            }
        }
        // 紙の壁は、砂の壁になった(ユーザーの指定)。前のセーブの紙の壁は、砂の壁に置きかえる
        for (MissingMappingsEvent.Mapping<net.minecraft.world.entity.EntityType<?>> mapping
                : event.getMappings(Registries.ENTITY_TYPE, PikminCompanionsMod.MODID)) {
            if (OLD_PAPER_WALL.equals(mapping.getKey().getPath())) {
                mapping.remap(BreakableWalls.WALLS.get(BreakableWallEntity.Kind.SAND).get());
            }
        }
    }
}
