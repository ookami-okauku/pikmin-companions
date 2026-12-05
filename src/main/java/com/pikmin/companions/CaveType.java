package com.pikmin.companions;

import java.util.EnumMap;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

// 洞窟の種類の一覧。
// ブロック・鉱石・出る生き物は、洞窟ごとの JSON(data/pikmin_companions_mod/ の dimension・worldgen)で決める。
// ここでは、名前・難易度・どの世界か・どのバイオームの入口から行くか、を決める。
// まだ JSON がない(世界が作られていない)洞窟は、行き先に選ばれない
public enum CaveType {
    // id, 世界の名前(JSON のファイル名), 難易度, 人工の洞窟か(部屋と廊下。バイオームに関係なく、ときどき選ばれる)
    SOIL("soil_cave", "cave", Difficulty.EASY),            // 土(世界の名前は、前からの "cave" のまま)
    STONE("stone_cave", "cave_stone", Difficulty.NORMAL),  // 石(世界の名前は、前からの "cave_stone" のまま)
    TILE("tile_cave", "tile_cave", Difficulty.NORMAL, true),
    LAVA("lava_cave", "lava_cave", Difficulty.HARD),
    WATER("water_cave", "water_cave", Difficulty.NORMAL),
    ICE("ice_cave", "ice_cave", Difficulty.HARD),
    INDUSTRIAL("industrial_cave", "industrial_cave", Difficulty.HARD, true),
    MUD("mud_cave", "mud_cave", Difficulty.NORMAL),
    TOY("toy_cave", "toy_cave", Difficulty.HARD, true),
    CONCRETE("concrete_cave", "concrete_cave", Difficulty.HARD, true);

    // 洞窟の難易度
    // ★( )の中は、何階まであるか(CaveArea.MAX_LAYERS 以下)
    public enum Difficulty {
        EASY(2), NORMAL(3), HARD(4), VERY_HARD(5);

        private final int layers;

        Difficulty(int layers) {
            this.layers = layers;
        }

        // いちばん深い階(この階には、下への穴がない)
        public int getLayers() {
            return this.layers;
        }

        public Component displayName() {
            return Component.translatable("cave_difficulty.pikmin_companions_mod." + this.name().toLowerCase());
        }
    }

    private final String id;
    private final ResourceKey<Level> dimension;
    private final Difficulty difficulty;
    private final boolean artificial;

    CaveType(String id, String dimensionName, Difficulty difficulty) {
        this(id, dimensionName, difficulty, false);
    }

    CaveType(String id, String dimensionName, Difficulty difficulty, boolean artificial) {
        this.id = id;
        this.dimension = ResourceKey.create(Registries.DIMENSION,
                new ResourceLocation(PikminCompanionsMod.MODID, dimensionName));
        this.difficulty = difficulty;
        this.artificial = artificial;
    }

    public boolean isArtificial() {
        return this.artificial;
    }

    public String getId() {
        return this.id;
    }

    public ResourceKey<Level> getDimension() {
        return this.dimension;
    }

    public Difficulty getDifficulty() {
        return this.difficulty;
    }

    // 「土の洞窟」のような名前(言語ファイルの cave.pikmin_companions_mod.<id>)
    public Component displayName() {
        return Component.translatable("cave.pikmin_companions_mod." + this.id);
    }

    // その世界が、どの洞窟か(洞窟でなければ null)
    @Nullable
    public static CaveType fromDimension(ResourceKey<Level> dimension) {
        for (CaveType type : values()) {
            if (type.dimension == dimension) {
                return type;
            }
        }
        return null;
    }

    // ---- 地上のバイオームから、行き先の洞窟の出やすさを決める ----

    // 入口のバイオームの種類と、そこから行く洞窟の出やすさ(重み)。どのバイオームからでも、全部の洞窟に行ける。
    // ★数字を変えると、出やすさが変わる(どの行も合計100 = だいたい「100回に何回」)
    public enum BiomeGroup {
        //               土  石  水  氷  溶岩 泥 タイル 工業 おもちゃ コンクリート
        GRASSLAND(       40, 12,  6,  4,  4, 10,  6,  6,  6,  6),   // 草原・森など(ほかのどれでもない)
        MOUNTAIN(        12, 40,  4, 10,  8,  2,  6,  6,  6,  6),   // 山・丘・岩の海岸・鍾乳洞
        WATERSIDE(        6,  6, 40,  8,  2, 14, 12,  4,  4,  4),   // 海・砂浜・川
        SNOWY(            4, 12, 10, 40,  2,  4,  8,  6,  6,  8),   // 雪がふる寒い場所
        DRY(              6, 12,  2,  2, 40,  4,  4, 14,  6, 10),   // 砂漠・荒野
        SWAMP(           12,  4, 14,  2,  4, 40,  6,  6,  6,  6);   // 沼・マングローブの沼

        private final Map<CaveType, Integer> weights = new EnumMap<>(CaveType.class);

        BiomeGroup(int soil, int stone, int water, int ice, int lava, int mud,
                   int tile, int industrial, int toy, int concrete) {
            this.weights.put(SOIL, soil);
            this.weights.put(STONE, stone);
            this.weights.put(WATER, water);
            this.weights.put(ICE, ice);
            this.weights.put(LAVA, lava);
            this.weights.put(MUD, mud);
            this.weights.put(TILE, tile);
            this.weights.put(INDUSTRIAL, industrial);
            this.weights.put(TOY, toy);
            this.weights.put(CONCRETE, concrete);
        }

        // その洞窟の出やすさ(重み)
        public int weight(CaveType type) {
            return this.weights.getOrDefault(type, 0);
        }

        // 入口の場所のバイオームが、どの種類か
        public static BiomeGroup of(ServerLevel level, BlockPos pos) {
            Holder<Biome> biome = level.getBiome(pos);
            if (biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP)) {
                return SWAMP;
            }
            if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_BEACH) || biome.is(BiomeTags.IS_RIVER)) {
                return WATERSIDE;
            }
            if (biome.value().coldEnoughToSnow(pos)) {
                return SNOWY;
            }
            if (biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BADLANDS)) {
                return DRY;
            }
            if (biome.is(BiomeTags.IS_MOUNTAIN) || biome.is(BiomeTags.IS_HILL)
                    || biome.is(Biomes.STONY_SHORE) || biome.is(Biomes.DRIPSTONE_CAVES)) {
                return MOUNTAIN;
            }
            return GRASSLAND;
        }
    }
}
