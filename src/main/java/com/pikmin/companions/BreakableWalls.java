package com.pikmin.companions;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// 洞窟のギミック「壊す壁」の登録(砂・石・水晶の壁、BreakableWallEntity)。テスト用にスポーンエッグもある
public class BreakableWalls {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, PikminCompanionsMod.MODID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);

    public static final Map<BreakableWallEntity.Kind, RegistryObject<EntityType<BreakableWallEntity>>> WALLS =
            new EnumMap<>(BreakableWallEntity.Kind.class);
    public static final Map<BreakableWallEntity.Kind, RegistryObject<Item>> SPAWN_EGGS =
            new EnumMap<>(BreakableWallEntity.Kind.class);

    // ★スポーンエッグの色(地の色・点の色)
    private static final int[][] EGG_COLORS = {
            {0xE0D098, 0xB89860},   // 砂
            {0x8A8A8A, 0x5A5A5A},   // 石
            {0xB48AE0, 0x6A3FA8},   // 水晶
            {0xF0D020, 0x303030}};  // 電気

    static {
        for (BreakableWallEntity.Kind kind : BreakableWallEntity.Kind.values()) {
            // 登録の大きさは 厚さ1 × 高さ3。横長の形は BreakableWallEntity.makeBoundingBox で、向きに合わせて作る
            RegistryObject<EntityType<BreakableWallEntity>> type = ENTITY_TYPES.register(kind.id,
                    () -> EntityType.Builder.<BreakableWallEntity>of(
                                    (t, level) -> new BreakableWallEntity(t, level, kind), MobCategory.MISC)
                            .sized(BreakableWallEntity.WALL_THICKNESS, BreakableWallEntity.WALL_HEIGHT)
                            .fireImmune()
                            .clientTrackingRange(8)
                            .build(PikminCompanionsMod.MODID + ":" + kind.id));
            WALLS.put(kind, type);
            int[] c = EGG_COLORS[kind.ordinal()];
            SPAWN_EGGS.put(kind, ITEMS.register(kind.id + "_spawn_egg",
                    () -> new ForgeSpawnEggItem(type, c[0], c[1], new Item.Properties())));
        }
    }

    // ---- 洞窟に置く(世界を作るとき。ArtificialCaveFeature・CaveArenaFeature から呼ぶ) ----

    // ★洞窟の種類ごとの、壁の種類の出やすさ(砂・石・水晶・電気。0 = 出ない)。
    // どの洞窟にどの壁が出るかは、ユーザーの指定の表のとおり(出る壁は同じ割合)。
    // 必ず通る道では、水晶・電気をのぞく(pickKind の allowCrystal)
    private static int[] weights(CaveType type) {
        if (type == null) {
            return new int[]{1, 0, 0, 0};
        }
        switch (type) {
            case SOIL:       return new int[]{1, 0, 0, 0};   // 土: 砂
            case STONE:      return new int[]{1, 1, 0, 0};   // 石: 砂・石
            case MUD:        return new int[]{1, 1, 0, 0};   // 泥: 砂・石
            case WATER:      return new int[]{1, 0, 1, 0};   // 水: 砂・水晶
            case ICE:        return new int[]{1, 0, 1, 0};   // 氷: 砂・水晶
            case LAVA:       return new int[]{1, 1, 1, 0};   // 溶岩: 砂・水晶・石
            case INDUSTRIAL: return new int[]{1, 1, 1, 1};   // 工業: 砂・石・水晶・電気
            case CONCRETE:   return new int[]{1, 1, 1, 1};   // コンクリート: 砂・石・水晶・電気
            case TILE:       return new int[]{1, 1, 1, 1};   // タイル: 砂・石・水晶・電気
            case TOY:        return new int[]{1, 1, 1, 1};   // おもちゃ: 砂・石・水晶・電気
            default:         return new int[]{1, 0, 0, 0};
        }
    }

    // 壁の種類を選ぶ(seed で決まる)。allowCrystal が false(必ず通る道)なら水晶・電気は出さない(岩ピクミンがいないと進めなくなるため)
    static BreakableWallEntity.Kind pickKind(CaveType type, long seed, boolean allowCrystal) {
        int[] w = weights(type);
        if (!allowCrystal) {
            w = new int[]{w[0], w[1], 0, 0};   // 水晶・電気は、得意な色がいないと進めなくなる
        }
        int total = 0;
        for (int v : w) {
            total += v;
        }
        int r = (int) Math.floorMod(seed ^ (seed >>> 17), (long) Math.max(1, total));
        BreakableWallEntity.Kind[] kinds = BreakableWallEntity.Kind.values();
        for (int i = 0; i < kinds.length; i++) {
            r -= w[i];
            if (r < 0) {
                return kinds[i];
            }
        }
        return BreakableWallEntity.Kind.STONE;
    }

    // 世界を作るときに、壁を1枚置く(x, z = 真ん中のブロック、y = 足もと。facing = 表の向き)。
    // そのチャンクの中のときだけ置く(ほかのチャンクを作るときに、二重に置かないように)
    static void placeWall(net.minecraft.world.level.WorldGenLevel level, int minX, int minZ,
                          BreakableWallEntity.Kind kind, int x, int y, int z, net.minecraft.core.Direction facing) {
        if (x < minX || x > minX + 15 || z < minZ || z > minZ + 15) {
            return;
        }
        BreakableWallEntity wall = WALLS.get(kind).get().create(level.getLevel());
        if (wall == null) {
            return;
        }
        wall.moveTo(x + 0.5D, y, z + 0.5D, facing.toYRot(), 0.0F);
        wall.setFacing(facing);
        level.addFreshEntity(wall);
    }

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener(BreakableWalls::onAttributes);
        bus.addListener(BreakableWalls::onCreativeTab);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        for (BreakableWallEntity.Kind kind : BreakableWallEntity.Kind.values()) {
            event.put(WALLS.get(kind).get(), BreakableWallEntity.createAttributes(kind).build());
        }
    }

    private static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            for (RegistryObject<Item> egg : SPAWN_EGGS.values()) {
                event.accept(egg);
            }
        }
    }
}
