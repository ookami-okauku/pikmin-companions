package com.pikmin.companions;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

// 人工の洞窟の、見た目(床・壁・天井のブロックと、飾り)。洞窟の種類ごとに1つ
public enum ArtificialTheme {

    // コンクリートの洞窟: 床=石レンガ・灰色のコンクリート、壁=石レンガ・ひび割れた石レンガ・コンクリート、
    // 天井=石レンガ・滑らかな石、飾り=ランタン・柱・鉄格子
    CONCRETE {
        @Override
        public BlockState floor(int x, int y, int z, ArtificialLayout.Box box) {
            boolean edge = x == box.x1() || x == box.x2() || z == box.z1() || z == box.z2();
            return box.room() && !edge ? Blocks.GRAY_CONCRETE.defaultBlockState() : Blocks.STONE_BRICKS.defaultBlockState();
        }

        @Override
        public BlockState wall(int x, int y, int z, ArtificialLayout.Box box) {
            if (y == box.y1()) {
                return Blocks.GRAY_CONCRETE.defaultBlockState();   // 壁のいちばん下の段
            }
            return chance(x, y, z, CRACKED_CHANCE)
                    ? Blocks.CRACKED_STONE_BRICKS.defaultBlockState() : Blocks.STONE_BRICKS.defaultBlockState();
        }

        @Override
        public BlockState ceiling(int x, int y, int z, ArtificialLayout.Box box) {
            boolean beam = Math.floorMod(x, BEAM_SPACING) == 0 || Math.floorMod(z, BEAM_SPACING) == 0;
            return beam ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.SMOOTH_STONE.defaultBlockState();
        }

        @Override
        public void decorateRoom(WorldGenLevel level, ArtificialLayout.Box room, int minX, int minZ) {
            // 大部屋(ボス部屋): ランタンを並べて、太い柱を4本
            if (room.boss()) {
                BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
                for (int x = room.x1(); x <= room.x2(); x++) {
                    for (int z = room.z1(); z <= room.z2(); z++) {
                        if (Math.floorMod(x - room.centerX(), BOSS_LANTERN_SPACING) == 0
                                && Math.floorMod(z - room.centerZ(), BOSS_LANTERN_SPACING) == 0) {
                            set(level, minX, minZ, x, room.y2(), z, lantern);
                        }
                    }
                }
                int[] xs = {room.x1() + BOSS_PILLAR_INSET, room.x2() - BOSS_PILLAR_INSET - BOSS_PILLAR_SIZE + 1};
                int[] zs = {room.z1() + BOSS_PILLAR_INSET, room.z2() - BOSS_PILLAR_INSET - BOSS_PILLAR_SIZE + 1};
                for (int px : xs) {
                    for (int pz : zs) {
                        pillar(level, minX, minZ, px, pz, BOSS_PILLAR_SIZE, room, Blocks.STONE_BRICKS.defaultBlockState());
                    }
                }
                return;
            }
            // 天井の真ん中に、つり下げのランタン
            set(level, minX, minZ, room.centerX(), room.y2(), room.centerZ(),
                    Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
            // 広い部屋は、四すみの近くに柱
            if (room.x2() - room.x1() >= PILLAR_ROOM_SIZE && room.z2() - room.z1() >= PILLAR_ROOM_SIZE) {
                int[] xs = {room.x1() + PILLAR_INSET, room.x2() - PILLAR_INSET};
                int[] zs = {room.z1() + PILLAR_INSET, room.z2() - PILLAR_INSET};
                for (int px : xs) {
                    for (int pz : zs) {
                        for (int y = room.y1(); y <= room.y2(); y++) {
                            set(level, minX, minZ, px, y, pz, Blocks.STONE_BRICKS.defaultBlockState());
                        }
                    }
                }
            }
            // 行き止まりのような小さい部屋は、ときどき、鉄格子の仕切り(牢屋のような部屋)
            if (room.x2() - room.x1() <= BARS_ROOM_SIZE && chance(room.centerX(), 0, room.centerZ(), BARS_ROOM_CHANCE)) {
                int bz = room.z1() + 1;
                for (int x = room.x1(); x <= room.x2(); x++) {
                    for (int y = room.y1(); y <= room.y2(); y++) {
                        if (Math.abs(x - room.centerX()) > 0) {   // 真ん中は通れるように空ける
                            set(level, minX, minZ, x, y, bz, Blocks.IRON_BARS.defaultBlockState());
                        }
                    }
                }
            }
        }
    },

    // タイルの洞窟(浴室・水道施設のような場所): 床=白いコンクリートと青のテラコッタの市松模様・滑らかな石(ふちと廊下)、
    // 壁=プリズマリン(下の段)・水色のテラコッタ・白のテラコッタ、天井=白いコンクリート(部屋)・滑らかな石(廊下)+シーランタン、
    // 飾り=お風呂のようなプール・凍った床の部屋・ガラスの仕切り(小さい部屋)・銅の管(避雷針、広い部屋)・水没した回り道
    TILE {
        @Override
        public BlockState floor(int x, int y, int z, ArtificialLayout.Box box) {
            boolean edge = x == box.x1() || x == box.x2() || z == box.z1() || z == box.z2();
            if (!box.room() || edge) {
                return Blocks.SMOOTH_STONE.defaultBlockState();
            }
            if (isIceRoom(box)) {
                return Blocks.PACKED_ICE.defaultBlockState();   // 凍った床(すべる。溶けない氷)
            }
            return ((x + z) & 1) == 0 ? Blocks.WHITE_CONCRETE.defaultBlockState() : Blocks.BLUE_TERRACOTTA.defaultBlockState();
        }

        @Override
        public BlockState wall(int x, int y, int z, ArtificialLayout.Box box) {
            if (y == box.y1()) {
                return Blocks.PRISMARINE.defaultBlockState();               // いちばん下の段
            }
            if (y == box.y1() + 1) {
                return Blocks.LIGHT_BLUE_TERRACOTTA.defaultBlockState();    // 腰の高さ
            }
            return Blocks.WHITE_TERRACOTTA.defaultBlockState();
        }

        @Override
        public BlockState ceiling(int x, int y, int z, ArtificialLayout.Box box) {
            // 中の真上に、TILE_LIGHT_SPACING ごとにシーランタン(箱の真ん中から数える)
            boolean inside = x >= box.x1() && x <= box.x2() && z >= box.z1() && z <= box.z2();
            if (inside && Math.floorMod(x - box.centerX(), TILE_LIGHT_SPACING) == 0
                    && Math.floorMod(z - box.centerZ(), TILE_LIGHT_SPACING) == 0) {
                return Blocks.SEA_LANTERN.defaultBlockState();
            }
            return box.room() ? Blocks.WHITE_CONCRETE.defaultBlockState() : Blocks.SMOOTH_STONE.defaultBlockState();
        }

        @Override
        public void decorateRoom(WorldGenLevel level, ArtificialLayout.Box room, int minX, int minZ) {
            int width = room.x2() - room.x1();
            int depth = room.z2() - room.z1();
            // お風呂のようなプール(着く部屋と、凍った床の部屋には作らない)
            if (!room.boss() && !isCenterRoom(room) && !isIceRoom(room) && width >= POOL_ROOM_SIZE && depth >= POOL_ROOM_SIZE
                    && chance(room.centerX(), 2, room.centerZ(), POOL_CHANCE)) {
                makePool(level, minX, minZ, room.x1() + POOL_INSET, room.z1() + POOL_INSET,
                        room.x2() - POOL_INSET, room.z2() - POOL_INSET, room.y1() - 1, true);
            }
            // 広い部屋の四すみに、銅の管(避雷針を縦に並べる)
            if (width >= PILLAR_ROOM_SIZE && depth >= PILLAR_ROOM_SIZE) {
                int[] xs = {room.x1(), room.x2()};
                int[] zs = {room.z1(), room.z2()};
                for (int px : xs) {
                    for (int pz : zs) {
                        for (int y = room.y1(); y <= room.y2(); y++) {
                            set(level, minX, minZ, px, y, pz, Blocks.LIGHTNING_ROD.defaultBlockState());
                        }
                    }
                }
            }
            // 小さい部屋は、ときどき、ガラスの仕切り(シャワー室のような部屋。真ん中は通れる)
            if (width <= BARS_ROOM_SIZE && chance(room.centerX(), 3, room.centerZ(), GLASS_ROOM_CHANCE)) {
                int gz = room.z1() + 1;
                for (int x = room.x1(); x <= room.x2(); x++) {
                    if (x == room.centerX()) {
                        continue;
                    }
                    BlockState pane = Blocks.GLASS_PANE.defaultBlockState()
                            .setValue(CrossCollisionBlock.EAST, x + 1 != room.centerX())
                            .setValue(CrossCollisionBlock.WEST, x - 1 != room.centerX());
                    for (int y = room.y1(); y <= room.y2(); y++) {
                        set(level, minX, minZ, x, y, gz, pane);
                    }
                }
            }
        }

        @Override
        public void decorateCorridor(WorldGenLevel level, ArtificialLayout.Box corridor, List<ArtificialLayout.Box> boxes,
                                     int minX, int minZ) {
            // 回り道の廊下だけ、ときどき水没させる(迷路の道は水没しないので、泳がなくても全部の部屋に行ける)
            if (!corridor.extra() || !chance(corridor.centerX(), 4, corridor.centerZ(), FLOODED_CHANCE)) {
                return;
            }
            int floorY = corridor.y1() - 1;
            for (int x = corridor.x1() - 1; x <= corridor.x2() + 1; x++) {
                for (int z = corridor.z1() - 1; z <= corridor.z2() + 1; z++) {
                    if (inAnyRoomShell(boxes, x, z)) {
                        continue;   // 部屋の中と、部屋の壁のところは、そのまま(水が部屋に流れ出ないように)
                    }
                    boolean inside = x >= corridor.x1() && x <= corridor.x2() && z >= corridor.z1() && z <= corridor.z2();
                    for (int d = 0; d < POOL_DEPTH; d++) {
                        int y = floorY - d;
                        if (inside) {
                            set(level, minX, minZ, x, y, z, Blocks.WATER.defaultBlockState());
                        } else if (d > 0) {
                            set(level, minX, minZ, x, y, z, Blocks.PRISMARINE_BRICKS.defaultBlockState());   // 水路の横
                        }
                    }
                    set(level, minX, minZ, x, floorY - POOL_DEPTH, z, Blocks.PRISMARINE_BRICKS.defaultBlockState()); // 水路の底
                }
            }
        }
    },

    // 工業の洞窟(古い工場): 床=深層岩タイル・灰色のコンクリート(ふちと廊下)、壁=滑らかな石+灰色のコンクリートの柱模様、
    // 天井=灰色のコンクリート+石レンガの梁+レッドストーンランプ、飾り=銅の配管・機械・鎖・スイッチ(レバー)で開く鉄の扉。
    // 鉄ブロックは使わない。銅は、ブロックに戻せない「切り込み入りの銅」を使う(資源が増えすぎないように)
    INDUSTRIAL {
        @Override
        public BlockState floor(int x, int y, int z, ArtificialLayout.Box box) {
            boolean edge = x == box.x1() || x == box.x2() || z == box.z1() || z == box.z2();
            return box.room() && !edge ? Blocks.DEEPSLATE_TILES.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState();
        }

        @Override
        public BlockState wall(int x, int y, int z, ArtificialLayout.Box box) {
            if (y == box.y1() || Math.floorMod(x + z, IND_PANEL_SPACING) == 0) {
                return Blocks.GRAY_CONCRETE.defaultBlockState();   // いちばん下の段と、縦の柱模様
            }
            return Blocks.SMOOTH_STONE.defaultBlockState();
        }

        @Override
        public BlockState ceiling(int x, int y, int z, ArtificialLayout.Box box) {
            // 中の真上に、IND_LAMP_SPACING ごとに、ついているレッドストーンランプ(箱の真ん中から数える)
            boolean inside = x >= box.x1() && x <= box.x2() && z >= box.z1() && z <= box.z2();
            if (inside && Math.floorMod(x - box.centerX(), IND_LAMP_SPACING) == 0
                    && Math.floorMod(z - box.centerZ(), IND_LAMP_SPACING) == 0) {
                return Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, true);
            }
            boolean beam = Math.floorMod(x, IND_BEAM_SPACING) == 0 || Math.floorMod(z, IND_BEAM_SPACING) == 0;
            return beam ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState();
        }

        @Override
        public void decorateRoom(WorldGenLevel level, ArtificialLayout.Box room, int minX, int minZ) {
            int width = room.x2() - room.x1();
            int depth = room.z2() - room.z1();
            if (room.boss()) {
                // 大部屋: 4つの壁の上のほうに配管、太い柱を4本、天井から鎖
                for (int x = room.x1(); x <= room.x2(); x++) {
                    set(level, minX, minZ, x, room.y2(), room.z1(), pipe(x, room.y2(), room.z1()));
                    set(level, minX, minZ, x, room.y2(), room.z2(), pipe(x, room.y2(), room.z2()));
                }
                for (int z = room.z1(); z <= room.z2(); z++) {
                    set(level, minX, minZ, room.x1(), room.y2(), z, pipe(room.x1(), room.y2(), z));
                    set(level, minX, minZ, room.x2(), room.y2(), z, pipe(room.x2(), room.y2(), z));
                }
                int[] xs = {room.x1() + BOSS_PILLAR_INSET, room.x2() - BOSS_PILLAR_INSET - BOSS_PILLAR_SIZE + 1};
                int[] zs = {room.z1() + BOSS_PILLAR_INSET, room.z2() - BOSS_PILLAR_INSET - BOSS_PILLAR_SIZE + 1};
                for (int px : xs) {
                    for (int pz : zs) {
                        pillar(level, minX, minZ, px, pz, BOSS_PILLAR_SIZE, room, Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                    }
                }
                for (int x = room.x1() + 1; x < room.x2(); x++) {
                    for (int z = room.z1() + 1; z < room.z2(); z++) {
                        if (Math.floorMod(x - room.centerX() + BOSS_CHAIN_SPACING / 2, BOSS_CHAIN_SPACING) == 0
                                && Math.floorMod(z - room.centerZ() + BOSS_CHAIN_SPACING / 2, BOSS_CHAIN_SPACING) == 0) {
                            chain(level, minX, minZ, x, room.y2(), z, CHAIN_LENGTH);
                        }
                    }
                }
                return;
            }
            // 天井の近くを通る配管(北の壁ぞい)
            for (int x = room.x1(); x <= room.x2(); x++) {
                set(level, minX, minZ, x, room.y2(), room.z1(), pipe(x, room.y2(), room.z1()));
            }
            if (width >= PILLAR_ROOM_SIZE && depth >= PILLAR_ROOM_SIZE) {
                // 広い部屋: 四すみに縦の配管
                int[] xs = {room.x1(), room.x2()};
                int[] zs = {room.z1(), room.z2()};
                for (int px : xs) {
                    for (int pz : zs) {
                        for (int y = room.y1(); y <= room.y2(); y++) {
                            set(level, minX, minZ, px, y, pz, pipe(px, y, pz));
                        }
                    }
                }
                // 機械(着く部屋には置かない): 真ん中から少しずらした場所に、2×2の箱と、天井からの鎖
                if (!isCenterRoom(room)) {
                    int mx = room.centerX() + MACHINE_OFFSET;
                    int mz = room.centerZ() + MACHINE_OFFSET;
                    for (int dx = 0; dx < 2; dx++) {
                        for (int dz = 0; dz < 2; dz++) {
                            set(level, minX, minZ, mx + dx, room.y1(), mz + dz, Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                            set(level, minX, minZ, mx + dx, room.y1() + 1, mz + dz, pipe(mx + dx, room.y1() + 1, mz + dz));
                        }
                    }
                    chain(level, minX, minZ, mx, room.y2(), mz, room.y2() - room.y1() - 1);
                }
            } else if (width <= BARS_ROOM_SIZE) {
                // 小さい部屋: 天井から鎖が2本
                chain(level, minX, minZ, room.x1() + 1, room.y2(), room.z2() - 1, CHAIN_LENGTH);
                chain(level, minX, minZ, room.x2() - 1, room.y2(), room.z2() - 1, CHAIN_LENGTH);
            }
        }

        @Override
        public void decorateCorridor(WorldGenLevel level, ArtificialLayout.Box corridor, List<ArtificialLayout.Box> boxes,
                                     int minX, int minZ) {
            // 回り道の廊下だけ、ときどき、レバーで開く鉄の扉(迷路の道には扉がないので、扉を開けなくても全部の部屋に行ける)
            if (!corridor.extra() || !chance(corridor.centerX(), 5, corridor.centerZ(), SWITCH_DOOR_CHANCE)) {
                return;
            }
            boolean xAxis = corridor.x2() - corridor.x1() >= corridor.z2() - corridor.z1();
            int m = xAxis ? corridor.centerX() : corridor.centerZ();          // 扉のある位置(廊下の向き)
            int c = xAxis ? corridor.centerZ() : corridor.centerX();          // 廊下の幅の真ん中
            int from = xAxis ? corridor.z1() : corridor.x1();
            int to = xAxis ? corridor.z2() : corridor.x2();
            Direction forward = xAxis ? Direction.EAST : Direction.SOUTH;
            BlockState bars = Blocks.IRON_BARS.defaultBlockState()
                    .setValue(xAxis ? CrossCollisionBlock.NORTH : CrossCollisionBlock.EAST, true)
                    .setValue(xAxis ? CrossCollisionBlock.SOUTH : CrossCollisionBlock.WEST, true);
            BlockState door = Blocks.IRON_DOOR.defaultBlockState().setValue(DoorBlock.FACING, forward);
            for (int w = from; w <= to; w++) {
                for (int y = corridor.y1(); y <= corridor.y2(); y++) {
                    BlockState state;
                    if (w == c && y == corridor.y1()) {
                        state = door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER);
                    } else if (w == c && y == corridor.y1() + 1) {
                        state = door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
                    } else if (w == c) {
                        state = Blocks.SMOOTH_STONE.defaultBlockState();   // 扉の上(レバーがつく)
                    } else {
                        state = bars;                                       // 扉の横は、鉄格子
                    }
                    setAt(level, minX, minZ, xAxis, m, y, w, state);
                }
            }
            // 扉のすぐ上のブロックの両側に、レバー(どちらから来ても開けられる)。
            // 扉のすぐ上(y1 + 2)でないと、レバーを倒しても扉に電気が届かない(前は天井の高さ y2 にしていて、
            // 廊下の高さを 3 → 4 にしたとき、扉の2つ上になって開かなくなった)
            int ly = corridor.y1() + 2;
            BlockState lever = Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.WALL);
            setAt(level, minX, minZ, xAxis, m + 1, ly, c, lever.setValue(LeverBlock.FACING, forward));
            setAt(level, minX, minZ, xAxis, m - 1, ly, c, lever.setValue(LeverBlock.FACING, forward.getOpposite()));
        }
    },

    // おもちゃの洞窟(大きなおもちゃ箱の中): 床=色つきテラコッタのタイル(大部屋は羊毛)・木材(ふちと廊下)、
    // 壁=木材(下の段)+色つきコンクリートのしま(廊下は羊毛)、天井=羊毛+木材の梁+フロッグライト、
    // 飾り=積み木(高さがちがう)・額縁・おもちゃ箱(トラップドアのふた)・隠し部屋・回り道の廊下のハードル
    TOY {
        @Override
        public BlockState floor(int x, int y, int z, ArtificialLayout.Box box) {
            boolean edge = x == box.x1() || x == box.x2() || z == box.z1() || z == box.z2();
            if (!box.room() || edge) {
                return Blocks.OAK_PLANKS.defaultBlockState();
            }
            if (box.boss()) {
                return TOY_WOOL[tileColor(x, z, TOY_BOSS_TILE_SIZE, TOY_WOOL.length)];   // 大部屋は、大きな羊毛のマット
            }
            return TOY_TERRACOTTA[tileColor(x, z, TOY_TILE_SIZE, TOY_TERRACOTTA.length)];
        }

        @Override
        public BlockState wall(int x, int y, int z, ArtificialLayout.Box box) {
            if (y == box.y1()) {
                return Blocks.OAK_PLANKS.defaultBlockState();   // いちばん下の段(はば木)
            }
            if (!box.room()) {
                return TOY_WOOL[boxColor(box, TOY_WOOL.length)];   // 廊下は、1色の羊毛
            }
            return TOY_CONCRETE[Math.floorMod(y + boxColor(box, TOY_CONCRETE.length), TOY_CONCRETE.length)];   // 虹のしま
        }

        @Override
        public BlockState ceiling(int x, int y, int z, ArtificialLayout.Box box) {
            boolean inside = x >= box.x1() && x <= box.x2() && z >= box.z1() && z <= box.z2();
            if (inside && Math.floorMod(x - box.centerX(), TOY_LIGHT_SPACING) == 0
                    && Math.floorMod(z - box.centerZ(), TOY_LIGHT_SPACING) == 0) {
                return TOY_LIGHTS[Math.floorMod(x + z, TOY_LIGHTS.length)];
            }
            boolean beam = Math.floorMod(x, TOY_BEAM_SPACING) == 0 || Math.floorMod(z, TOY_BEAM_SPACING) == 0;
            if (beam || !box.room()) {
                return Blocks.OAK_PLANKS.defaultBlockState();
            }
            return TOY_WOOL[boxColor(box, TOY_WOOL.length)];
        }

        @Override
        public void decorateRoom(WorldGenLevel level, ArtificialLayout.Box room, int minX, int minZ) {
            int cx = room.centerX();
            int cz = room.centerZ();
            int hx = room.x2() - cx;
            int hz = room.z2() - cz;
            if (room.boss()) {
                // 大部屋: 高さのちがう、大きな積み木の塔を4つ(のぼれる高低差)
                int[] xs = {room.x1() + BOSS_PILLAR_INSET, room.x2() - BOSS_PILLAR_INSET - TOY_TOWER_SIZE + 1};
                int[] zs = {room.z1() + BOSS_PILLAR_INSET, room.z2() - BOSS_PILLAR_INSET - TOY_TOWER_SIZE + 1};
                int n = 0;
                for (int px : xs) {
                    for (int pz : zs) {
                        BlockState color = TOY_CONCRETE[Math.floorMod(n * 2 + boxColor(room, TOY_CONCRETE.length), TOY_CONCRETE.length)];
                        toyBlock(level, minX, minZ, px, room.y1(), pz, TOY_TOWER_SIZE, TOY_TOWER_HEIGHTS[n], color);
                        n++;
                    }
                }
                return;
            }
            // 額縁(北の壁に2つ。廊下の入口はさける)
            int[] fxs = {room.x1() + 1, room.x2() - 1};
            for (int fx : fxs) {
                if (Math.abs(fx - cx) > 1 && inChunk(minX, minZ, fx, room.z1())) {
                    ItemFrame frame = new ItemFrame(level.getLevel(), new BlockPos(fx, room.y1() + 1, room.z1()), Direction.SOUTH);
                    level.addFreshEntity(frame);
                }
            }
            boolean center = isCenterRoom(room);
            // 広い部屋: 四すみのほうに、高さのちがう積み木(着く部屋には置かない)
            if (!center && hx >= TOY_BLOCK_ROOM_HALF && hz >= TOY_BLOCK_ROOM_HALF) {
                int[] signs = {-1, 1};
                for (int sx : signs) {
                    for (int sz : signs) {
                        int bx = sx < 0 ? cx - TOY_BLOCK_OFFSET - 1 : cx + TOY_BLOCK_OFFSET;
                        int bz = sz < 0 ? cz - TOY_BLOCK_OFFSET - 1 : cz + TOY_BLOCK_OFFSET;
                        if (!chance(bx, 6, bz, TOY_BLOCK_CHANCE)) {
                            continue;
                        }
                        int h = 1 + (int) ((Mth.getSeed(bx, 7, bz) >>> 20) & 0xFFFF) % TOY_BLOCK_MAX_HEIGHT;
                        BlockState color = TOY_CONCRETE[Math.floorMod(bx * 3 + bz, TOY_CONCRETE.length)];
                        toyBlock(level, minX, minZ, bx, room.y1(), bz, 2, h, color);
                    }
                }
                // ときどき、壁の向こうに隠し部屋(入口は、はば木の中の羊毛。こわすと入れる)
                if (!center && chance(cx, 8, cz, HIDDEN_ROOM_CHANCE)) {
                    makeHiddenRoom(level, minX, minZ, room);
                }
            } else if (hx * 2 <= BARS_ROOM_SIZE) {
                // 小さい部屋: すみに、おもちゃ箱(木材の箱に、トラップドアのふた)
                BlockState lid = Blocks.SPRUCE_TRAPDOOR.defaultBlockState();
                for (int dx = 0; dx < 2; dx++) {
                    set(level, minX, minZ, room.x1() + dx, room.y1(), room.z2(), Blocks.SPRUCE_PLANKS.defaultBlockState());
                    set(level, minX, minZ, room.x1() + dx, room.y1() + 1, room.z2(), lid);
                }
            }
        }

        @Override
        public void decorateCorridor(WorldGenLevel level, ArtificialLayout.Box corridor, List<ArtificialLayout.Box> boxes,
                                     int minX, int minZ) {
            // 回り道の廊下だけ、ときどき、とびこえる羊毛のハードル(高さ1)が並ぶ
            if (!corridor.extra() || !chance(corridor.centerX(), 9, corridor.centerZ(), HURDLE_CHANCE)) {
                return;
            }
            boolean xAxis = corridor.x2() - corridor.x1() >= corridor.z2() - corridor.z1();
            int from = xAxis ? corridor.x1() : corridor.z1();
            int to = xAxis ? corridor.x2() : corridor.z2();
            int wFrom = xAxis ? corridor.z1() : corridor.x1();
            int wTo = xAxis ? corridor.z2() : corridor.x2();
            for (int a = from; a <= to; a++) {
                if (Math.floorMod(a, HURDLE_SPACING) != 0) {
                    continue;
                }
                for (int w = wFrom; w <= wTo; w++) {
                    int x = xAxis ? a : w;
                    int z = xAxis ? w : a;
                    if (!inAnyRoomShell(boxes, x, z)) {
                        set(level, minX, minZ, x, corridor.y1(), z, TOY_WOOL[Math.floorMod(a, TOY_WOOL.length)]);
                    }
                }
            }
        }
    };

    // ★おもちゃの洞窟: 使う色(コンクリート・テラコッタ・羊毛)と、天井の明かり
    private static final BlockState[] TOY_CONCRETE = {
            Blocks.RED_CONCRETE.defaultBlockState(), Blocks.ORANGE_CONCRETE.defaultBlockState(),
            Blocks.YELLOW_CONCRETE.defaultBlockState(), Blocks.LIME_CONCRETE.defaultBlockState(),
            Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState(), Blocks.BLUE_CONCRETE.defaultBlockState(),
            Blocks.MAGENTA_CONCRETE.defaultBlockState(), Blocks.PINK_CONCRETE.defaultBlockState()};
    private static final BlockState[] TOY_TERRACOTTA = {
            Blocks.RED_TERRACOTTA.defaultBlockState(), Blocks.YELLOW_TERRACOTTA.defaultBlockState(),
            Blocks.LIME_TERRACOTTA.defaultBlockState(), Blocks.LIGHT_BLUE_TERRACOTTA.defaultBlockState(),
            Blocks.MAGENTA_TERRACOTTA.defaultBlockState(), Blocks.WHITE_TERRACOTTA.defaultBlockState()};
    private static final BlockState[] TOY_WOOL = {
            Blocks.RED_WOOL.defaultBlockState(), Blocks.ORANGE_WOOL.defaultBlockState(),
            Blocks.YELLOW_WOOL.defaultBlockState(), Blocks.LIME_WOOL.defaultBlockState(),
            Blocks.LIGHT_BLUE_WOOL.defaultBlockState(), Blocks.PURPLE_WOOL.defaultBlockState(),
            Blocks.PINK_WOOL.defaultBlockState(), Blocks.WHITE_WOOL.defaultBlockState()};
    private static final BlockState[] TOY_LIGHTS = {
            Blocks.OCHRE_FROGLIGHT.defaultBlockState(), Blocks.VERDANT_FROGLIGHT.defaultBlockState(),
            Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState()};
    // ★おもちゃの洞窟: 床のタイルの大きさ(部屋・大部屋)、天井の明かりと梁の間かく
    private static final int TOY_TILE_SIZE = 2;
    private static final int TOY_BOSS_TILE_SIZE = 4;
    private static final int TOY_LIGHT_SPACING = 5;
    private static final int TOY_BEAM_SPACING = 4;
    // ★おもちゃの洞窟: 積み木を置く部屋の大きさ(半分の幅がこれ以上)・真ん中からの距離・確率・いちばん高い高さ
    private static final int TOY_BLOCK_ROOM_HALF = 5;
    private static final int TOY_BLOCK_OFFSET = 3;
    private static final float TOY_BLOCK_CHANCE = 0.6F;
    private static final int TOY_BLOCK_MAX_HEIGHT = 3;
    // ★おもちゃの洞窟: 大部屋の積み木の塔の太さと、4つの高さ
    private static final int TOY_TOWER_SIZE = 3;
    private static final int[] TOY_TOWER_HEIGHTS = {2, 3, 4, 5};
    // ★おもちゃの洞窟: 隠し部屋の確率と、中の大きさ(幅・奥行き・高さ)
    private static final float HIDDEN_ROOM_CHANCE = 0.25F;
    private static final int HIDDEN_WIDTH = 2;
    private static final int HIDDEN_DEPTH = 3;
    private static final int HIDDEN_HEIGHT = 3;
    // ★おもちゃの洞窟: 回り道の廊下にハードルが並ぶ確率と、間かく
    private static final float HURDLE_CHANCE = 0.6F;
    // おもちゃの洞窟の、隠し部屋の宝箱の中身
    private static final ResourceLocation HIDDEN_ROOM_LOOT =
            new ResourceLocation(PikminCompanionsMod.MODID, "chests/toy_cave_hidden");
    private static final int HURDLE_SPACING = 4;

    // ★工業の洞窟: 壁の柱模様・天井の梁・ランプの間かく
    private static final int IND_PANEL_SPACING = 4;
    private static final int IND_BEAM_SPACING = 5;
    private static final int IND_LAMP_SPACING = 6;
    // ★工業の洞窟: 機械を置く場所(部屋の真ん中から、ずらす量)、鎖の長さ、大部屋の鎖の間かく
    private static final int MACHINE_OFFSET = 2;
    private static final int CHAIN_LENGTH = 2;
    private static final int BOSS_CHAIN_SPACING = 8;
    // ★工業の洞窟: 回り道の廊下に、レバーで開く扉がつく確率
    private static final float SWITCH_DOOR_CHANCE = 0.7F;

    // ★コンクリートの洞窟の大部屋(ボス部屋): ランタンの間かく、柱の太さと、壁からの距離
    private static final int BOSS_LANTERN_SPACING = 8;
    private static final int BOSS_PILLAR_SIZE = 2;
    private static final int BOSS_PILLAR_INSET = 8;

    // ★タイルの洞窟: 天井のシーランタンの間かく
    private static final int TILE_LIGHT_SPACING = 4;
    // ★タイルの洞窟: プールを作る部屋の大きさ(幅がこれ以上)・確率・壁からの距離、プールと水路の深さ
    private static final int POOL_ROOM_SIZE = 8;
    private static final float POOL_CHANCE = 0.35F;
    private static final int POOL_INSET = 2;
    private static final int POOL_DEPTH = 2;
    // ★タイルの洞窟: 凍った床の部屋の確率、ガラスの仕切りの部屋の確率、回り道の廊下が水没する確率
    private static final float ICE_ROOM_CHANCE = 0.15F;
    private static final float GLASS_ROOM_CHANCE = 0.3F;
    private static final float FLOODED_CHANCE = 0.7F;

    // ★ひび割れた石レンガの割合、天井の梁の間かく
    private static final float CRACKED_CHANCE = 0.2F;
    private static final int BEAM_SPACING = 4;
    // ★柱を立てる部屋の大きさ(幅がこれ以上)と、すみからの距離
    private static final int PILLAR_ROOM_SIZE = 10;
    private static final int PILLAR_INSET = 2;
    // ★鉄格子の仕切りを置く部屋の大きさ(幅がこれ以下)と、確率
    private static final int BARS_ROOM_SIZE = 8;
    private static final float BARS_ROOM_CHANCE = 0.3F;

    public abstract BlockState floor(int x, int y, int z, ArtificialLayout.Box box);

    public abstract BlockState wall(int x, int y, int z, ArtificialLayout.Box box);

    public abstract BlockState ceiling(int x, int y, int z, ArtificialLayout.Box box);

    // 部屋の飾り(このチャンクの中だけに置く)
    public abstract void decorateRoom(WorldGenLevel level, ArtificialLayout.Box room, int minX, int minZ);

    // この洞窟の宝箱の中身(data/pikmin_companions_mod/loot_tables/chests/<洞窟id>.json)
    public ResourceLocation lootTable() {
        return new ResourceLocation(PikminCompanionsMod.MODID, "chests/" + this.name().toLowerCase() + "_cave");
    }

    // 宝箱(チェスト)を置いて、中身の表をつける(このチャンクの中だけ。中身は、はじめて開けたときに決まる)
    public static void placeChest(WorldGenLevel level, int minX, int minZ, int x, int y, int z, Direction facing,
                                  ResourceLocation lootTable) {
        if (!inChunk(minX, minZ, x, z)) {
            return;
        }
        BlockPos pos = new BlockPos(x, y, z);
        level.setBlock(pos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing), Block.UPDATE_CLIENTS);
        RandomizableContainerBlockEntity.setLootTable(level, RandomSource.create(level.getSeed() ^ pos.asLong()), pos, lootTable);
    }

    // 廊下の飾り(このチャンクの中だけに置く)。ふつうは何もしない
    public void decorateCorridor(WorldGenLevel level, ArtificialLayout.Box corridor, List<ArtificialLayout.Box> boxes,
                                 int minX, int minZ) {
    }

    // 着く部屋(洞窟の真ん中の部屋)か
    protected static boolean isCenterRoom(ArtificialLayout.Box room) {
        return room.centerX() == CaveArea.center(room.centerX()) && room.centerZ() == CaveArea.center(room.centerZ());
    }

    // タイルの洞窟の、凍った床の部屋か(着く部屋はちがう)
    protected static boolean isIceRoom(ArtificialLayout.Box box) {
        return box.room() && !box.boss() && !isCenterRoom(box) && chance(box.centerX(), 1, box.centerZ(), ICE_ROOM_CHANCE);
    }

    // 箱ごとに決まる色の番号(0〜count-1)
    protected static int boxColor(ArtificialLayout.Box box, int count) {
        return (int) Math.floorMod(Mth.getSeed(box.centerX(), 0, box.centerZ()) >>> 16, (long) count);
    }

    // size×size のタイルごとに決まる色の番号(0〜count-1)
    protected static int tileColor(int x, int z, int size, int count) {
        return Math.floorMod(Math.floorDiv(x, size) * 7 + Math.floorDiv(z, size) * 3, count);
    }

    // このチャンクの中か
    protected static boolean inChunk(int minX, int minZ, int x, int z) {
        return x >= minX && x < minX + 16 && z >= minZ && z < minZ + 16;
    }

    // 積み木(x, z が北西のすみ、size×size、高さ height)
    protected static void toyBlock(WorldGenLevel level, int minX, int minZ, int x, int y, int z, int size, int height,
                                   BlockState state) {
        for (int dx = 0; dx < size; dx++) {
            for (int dz = 0; dz < size; dz++) {
                for (int dy = 0; dy < height; dy++) {
                    set(level, minX, minZ, x + dx, y + dy, z + dz, state);
                }
            }
        }
    }

    // おもちゃの洞窟の隠し部屋: 部屋の南の壁の、西のほうの裏に、小さな部屋。入口(高さ2)は、白い羊毛でふさぐ(こわすと入れる)。
    // 中は木材で、真ん中にランタン(宝箱は、あとで置く)。
    // 南の壁から出る廊下(部屋の真ん中 ±1)にかからないように、部屋の半分の幅が 5 以上のときだけ作る
    protected static void makeHiddenRoom(WorldGenLevel level, int minX, int minZ, ArtificialLayout.Box room) {
        int x1 = room.x1() + 1;
        int x2 = x1 + HIDDEN_WIDTH - 1;
        int z1 = room.z2() + 2;
        int z2 = z1 + HIDDEN_DEPTH - 1;
        int y1 = room.y1();
        int y2 = y1 + HIDDEN_HEIGHT - 1;
        for (int x = x1 - 1; x <= x2 + 1; x++) {
            for (int z = z1; z <= z2 + 1; z++) {
                for (int y = y1 - 1; y <= y2 + 1; y++) {
                    boolean inside = x >= x1 && x <= x2 && z <= z2 && y >= y1 && y <= y2;
                    set(level, minX, minZ, x, y, z, inside ? Blocks.AIR.defaultBlockState() : Blocks.SPRUCE_PLANKS.defaultBlockState());
                }
            }
        }
        // 入口: 部屋の壁(z2 + 1)のところを、羊毛にする
        for (int y = y1; y < y1 + 2; y++) {
            set(level, minX, minZ, x1, y, room.z2() + 1, Blocks.WHITE_WOOL.defaultBlockState());
        }
        set(level, minX, minZ, (x1 + x2) / 2, y1, (z1 + z2) / 2, Blocks.LANTERN.defaultBlockState());
        // いちばん奥のすみに、宝箱(ふつうの部屋より、いい中身)
        placeChest(level, minX, minZ, x2, y1, z2, Direction.NORTH, HIDDEN_ROOM_LOOT);
    }

    // 古びた銅の配管(切り込み入りの銅。場所によって、さびの具合が変わる)
    protected static BlockState pipe(int x, int y, int z) {
        return chance(x, y, z, 0.5F) ? Blocks.EXPOSED_CUT_COPPER.defaultBlockState() : Blocks.WEATHERED_CUT_COPPER.defaultBlockState();
    }

    // 天井(topY の高さ)から下へ、length 個の鎖
    protected static void chain(WorldGenLevel level, int minX, int minZ, int x, int topY, int z, int length) {
        for (int i = 0; i < length; i++) {
            set(level, minX, minZ, x, topY - i, z, Blocks.CHAIN.defaultBlockState());
        }
    }

    // 廊下の向きに合わせて置く(xAxis なら (along, y, across)、ちがえば (across, y, along))
    protected static void setAt(WorldGenLevel level, int minX, int minZ, boolean xAxis, int along, int y, int across,
                                BlockState state) {
        if (xAxis) {
            set(level, minX, minZ, along, y, across, state);
        } else {
            set(level, minX, minZ, across, y, along, state);
        }
    }

    // 床から天井までの、太さ size×size の柱(x, z が北西のすみ)
    protected static void pillar(WorldGenLevel level, int minX, int minZ, int x, int z, int size,
                                 ArtificialLayout.Box room, BlockState state) {
        for (int dx = 0; dx < size; dx++) {
            for (int dz = 0; dz < size; dz++) {
                for (int y = room.y1(); y <= room.y2(); y++) {
                    set(level, minX, minZ, x + dx, y, z + dz, state);
                }
            }
        }
    }

    // (x, z) が、どれかの部屋の壁・床・天井まで入れた範囲(横)に入っているか
    protected static boolean inAnyRoomShell(List<ArtificialLayout.Box> boxes, int x, int z) {
        for (ArtificialLayout.Box box : boxes) {
            if (box.room() && x >= box.x1() - 1 && x <= box.x2() + 1 && z >= box.z1() - 1 && z <= box.z2() + 1) {
                return true;
            }
        }
        return false;
    }

    // 床に埋めたプール(x1〜x2, z1〜z2 が水、深さ POOL_DEPTH)。まわりはプリズマリンレンガのふちと、白のテラコッタの壁。
    // lantern なら、底の真ん中にシーランタン
    protected static void makePool(WorldGenLevel level, int minX, int minZ, int x1, int z1, int x2, int z2,
                                   int floorY, boolean lantern) {
        int cx = (x1 + x2) / 2;
        int cz = (z1 + z2) / 2;
        for (int x = x1 - 1; x <= x2 + 1; x++) {
            for (int z = z1 - 1; z <= z2 + 1; z++) {
                boolean inside = x >= x1 && x <= x2 && z >= z1 && z <= z2;
                if (!inside) {
                    set(level, minX, minZ, x, floorY, z, Blocks.PRISMARINE_BRICKS.defaultBlockState());   // ふち
                }
                for (int d = 0; d < POOL_DEPTH; d++) {
                    set(level, minX, minZ, x, floorY - d, z, inside
                            ? Blocks.WATER.defaultBlockState()
                            : d == 0 ? Blocks.PRISMARINE_BRICKS.defaultBlockState() : Blocks.WHITE_TERRACOTTA.defaultBlockState());
                }
                BlockState bottom = lantern && x == cx && z == cz
                        ? Blocks.SEA_LANTERN.defaultBlockState() : Blocks.PRISMARINE_BRICKS.defaultBlockState();
                set(level, minX, minZ, x, floorY - POOL_DEPTH, z, bottom);
            }
        }
    }

    // 位置で決まる、ランダム(同じ場所は、いつも同じ結果)
    protected static boolean chance(int x, int y, int z, float chance) {
        long seed = Mth.getSeed(x, y, z);
        return ((seed >>> 16) & 1023) / 1024.0F < chance;
    }

    // このチャンクの中なら、ブロックを置く
    protected static void set(WorldGenLevel level, int minX, int minZ, int x, int y, int z, BlockState state) {
        if (x >= minX && x < minX + 16 && z >= minZ && z < minZ + 16) {
            level.setBlock(new BlockPos(x, y, z), state, Block.UPDATE_CLIENTS);
        }
    }
}
