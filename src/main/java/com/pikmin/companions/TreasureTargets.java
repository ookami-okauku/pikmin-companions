package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.RegistryObject;

// お宝センサーで探せるもの(探知対象)の一覧。カテゴリ(鉱石・ピクミン)ごとに並ぶ。
// ふつうの鉱石と深層の鉱石は、1つの対象にまとめる(ブロックをいくつも入れられる)。
// 足すときは、static の中に ore(...) / pikmin(...) を1行足す(名前は 1つめのブロックの名前、または言語ファイル)
public final class TreasureTargets {

    public enum Category {
        ORE("ore"),         // 鉱石
        PIKMIN("pikmin");   // ピクミン(野生のオニヨン・ガーリップ)

        public final String key;   // 言語ファイルの gui.pikmin_companions_mod.sensor.category.<key>

        Category(String key) {
            this.key = key;
        }
    }

    // 探知対象1つ: 保存の名前・カテゴリ・アイコン・探すブロック・名前の鍵(null なら 1つめのブロックの名前)
    public static final class Target {
        public final String id;
        public final Category category;
        private final Supplier<ItemStack> icon;
        private final Supplier<Collection<Block>> blockSupplier;
        @Nullable
        private final String nameKey;
        @Nullable
        private Set<Block> blocks;   // はじめて使うときに作る(MOD のブロックは、登録が終わってから)

        private Target(String id, Category category, Supplier<ItemStack> icon,
                       Supplier<Collection<Block>> blocks, @Nullable String nameKey) {
            this.id = id;
            this.category = category;
            this.icon = icon;
            this.blockSupplier = blocks;
            this.nameKey = nameKey;
        }

        public Set<Block> blocks() {
            if (this.blocks == null) {
                this.blocks = Collections.unmodifiableSet(new HashSet<>(this.blockSupplier.get()));
            }
            return this.blocks;
        }

        // このブロックが、この対象か(レッドストーン鉱石の光る・光らないなど、状態のちがいは同じあつかい)
        public boolean matches(BlockState state) {
            return this.blocks().contains(state.getBlock());
        }

        public ItemStack icon() {
            return this.icon.get();
        }

        public Component name() {
            if (this.nameKey != null) {
                return Component.translatable(this.nameKey);
            }
            return this.blocks().isEmpty() ? Component.literal(this.id)
                    : this.blockSupplier.get().iterator().next().getName();
        }
    }

    private static final Map<String, Target> TARGETS = new LinkedHashMap<>();

    static {
        // ---- 鉱石 ----
        ore("coal", () -> new ItemStack(Items.COAL_ORE), Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE);
        ore("iron", () -> new ItemStack(Items.IRON_ORE), Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE);
        ore("copper", () -> new ItemStack(Items.COPPER_ORE), Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE);
        ore("gold", () -> new ItemStack(Items.GOLD_ORE), Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE);
        ore("redstone", () -> new ItemStack(Items.REDSTONE_ORE), Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE);
        ore("lapis", () -> new ItemStack(Items.LAPIS_ORE), Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE);
        ore("diamond", () -> new ItemStack(Items.DIAMOND_ORE), Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE);
        ore("emerald", () -> new ItemStack(Items.EMERALD_ORE), Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE);
        ore("nether_quartz", () -> new ItemStack(Items.NETHER_QUARTZ_ORE), Blocks.NETHER_QUARTZ_ORE);
        ore("nether_gold", () -> new ItemStack(Items.NETHER_GOLD_ORE), Blocks.NETHER_GOLD_ORE);
        ore("ancient_debris", () -> new ItemStack(Items.ANCIENT_DEBRIS), Blocks.ANCIENT_DEBRIS);

        // ---- ピクミン ----
        // 野生のオニヨン(全部の色)。プレイヤーが置いたオニヨンは別のブロック(PikminOnions.ONION)なので入らない
        add(new Target("wild_onion", Category.PIKMIN,
                () -> OnionBlockItem.withColors(PikminOnions.ONION_ITEM.get(), PikminColor.RED),
                () -> {
                    List<Block> list = new ArrayList<>();
                    for (RegistryObject<Block> block : WildOnions.WILD.values()) {
                        list.add(block.get());
                    }
                    return list;
                }, "gui.pikmin_companions_mod.sensor.target.wild_onion"));
        // ガーリップ(世界に生えているもの。ダーリップは入れない)
        add(new Target("flarlic", Category.PIKMIN,
                () -> new ItemStack(PikminOnions.FLARLIC.get()),
                () -> List.of(FlarlicBlocks.FLARLIC.get()),
                "gui.pikmin_companions_mod.sensor.target.flarlic"));
    }

    private static void ore(String id, Supplier<ItemStack> icon, Block... blocks) {
        add(new Target(id, Category.ORE, icon, () -> List.of(blocks), null));
    }

    private static void add(Target target) {
        TARGETS.put(target.id, target);
    }

    // 保存の名前から探す(ない・まちがっているときは null)
    @Nullable
    public static Target get(@Nullable String id) {
        return id == null ? null : TARGETS.get(id);
    }

    public static List<Target> inCategory(Category category) {
        List<Target> list = new ArrayList<>();
        for (Target t : TARGETS.values()) {
            if (t.category == category) {
                list.add(t);
            }
        }
        return list;
    }

    private TreasureTargets() {
    }
}
