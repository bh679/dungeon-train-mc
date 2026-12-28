package games.brennan.dungeontrain.track;

import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.editor.CarriageVariantBlocks;
import games.brennan.dungeontrain.editor.MirrorDefaults;
import games.brennan.dungeontrain.editor.RotationApplier;
import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.editor.VariantPick;
import games.brennan.dungeontrain.editor.VariantState;
import com.mojang.serialization.Lifecycle;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every bundled staircase can be climbed from the ground to the deck by something the size of a
 * player, whatever its block variants roll — walked over the blocks' real collision shapes.
 */
final class StairsClimbableTest {

    private static final Path DIR =
        RepoPaths.resources().resolve("data/dungeontrain/pillars/adjunct_stairs");
    private static final int X = 3, Y = 8, Z = 3;

    /** Steps of the walk, in sixteenths of a block (a player is 0.6 wide, 1.8 tall, steps up 0.6). */
    private static final int MOVE = 2;
    private static final double STEP = 0.6, JUMP = 1.25;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // ---- the templates -----------------------------------------------------------------------

    private static StructureTemplate template(String name) throws IOException {
        return template(DIR, name);
    }

    private static StructureTemplate template(Path dir, String name) throws IOException {
        StructureTemplate t = new StructureTemplate();
        try (InputStream in = Files.newInputStream(dir.resolve(name + ".nbt"))) {
            t.load(BuiltInRegistries.BLOCK.asLookup(), NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap()));
        }
        return t;
    }

    /** One copy's cells, before variants. */
    private static Map<BlockPos, BlockState> cells(String name) throws IOException {
        return cells(DIR, name);
    }

    private static Map<BlockPos, BlockState> cells(Path dir, String name) throws IOException {
        Map<BlockPos, BlockState> out = new HashMap<>();
        StructureTemplate t = template(dir, name);
        for (Block b : BuiltInRegistries.BLOCK) {
            for (var info : t.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), b)) {
                out.put(info.pos(), info.state());
            }
        }
        return out;
    }

    private static VariantDoc sidecar(String name) throws IOException {
        Path p = DIR.resolve(name + ".variants.json");
        if (!Files.exists(p)) return null;
        try (Reader r = Files.newBufferedReader(p)) {
            return VariantDoc.parse(r, MirrorDefaults.NONE, VariantPick.PLAIN, name, "test");
        }
    }

    private static BlockState placed(VariantDoc doc, BlockPos cell, VariantState pick, long seed, int x) {
        return RotationApplier.apply(pick.state(), pick, cell, seed, x, doc.lockIdAt(cell), doc.rotationLockIdAt(cell));
    }

    /** {@code rows} rows of the staircase as the world stacks it: copies from the top, the last one cut. */
    private static Map<BlockPos, BlockState> stack(Map<BlockPos, BlockState> copy, int rows) {
        Map<BlockPos, BlockState> out = new HashMap<>();
        for (int y = 0; y < rows; y++) {
            int local = Math.floorMod(Y - 1 - (rows - 1 - y), Y);
            for (int x = 0; x < X; x++) {
                for (int z = 0; z < Z; z++) {
                    BlockState s = copy.get(new BlockPos(x, local, z));
                    if (s != null) out.put(new BlockPos(x, y, z), s);
                }
            }
        }
        return out;
    }

    // ---- the walk ----------------------------------------------------------------------------

    private record Column(Map<BlockPos, BlockState> blocks, List<AABB> boxes) {
        static Column of(Map<BlockPos, BlockState> blocks, int rows) {
            List<AABB> boxes = new ArrayList<>();
            blocks.forEach((p, s) -> s.getCollisionShape(EmptyBlockGetter.INSTANCE, p).toAabbs()
                .forEach(b -> boxes.add(b.move(p))));
            // The ground, and the pillar and track bed on the line's side (local +Z).
            boxes.add(new AABB(-2, -1, -2, X + 2, 0, Z + 2));
            boxes.add(new AABB(-2, 0, Z, X + 2, Math.max(0, rows - 2), Z + 2));
            return new Column(blocks, boxes);
        }

        boolean free(double x, double y, double z) {
            AABB me = new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3).deflate(1e-6);
            for (AABB b : boxes) if (me.intersects(b)) return false;
            return true;
        }

        /** Highest top under the player's feet at or below {@code y}. */
        double floor(double x, double y, double z) {
            double best = -1;
            for (AABB b : boxes) {
                if (b.maxY <= y + 1e-6 && b.maxY > best && b.minX < x + 0.3 - 1e-6 && b.maxX > x - 0.3 + 1e-6
                    && b.minZ < z + 0.3 - 1e-6 && b.maxZ > z - 0.3 + 1e-6) best = b.maxY;
            }
            return best;
        }

        boolean onLadder(double x, double y, double z) {
            BlockState s = blocks.get(BlockPos.containing(x, y, z));
            return s != null && s.getBlock() instanceof LadderBlock;
        }
    }

    /** Highest point reachable from the ground beside the staircase, stepping or jumping up {@code rise}. */
    private static double highest(Map<BlockPos, BlockState> blocks, int rows, double rise) {
        Column c = Column.of(blocks, rows);
        ArrayDeque<long[]> todo = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        for (int x = -16; x <= (X + 1) * 16; x += MOVE) {
            for (int z = -16; z <= Z * 16; z += MOVE) {
                if (c.free(x / 16d, 0, z / 16d)) todo.add(new long[] {x, 0, z});
            }
        }
        double best = 0;
        while (!todo.isEmpty() && best < rows) {
            long[] at = todo.pollLast();
            if (!seen.add(((at[0] + 64) << 40) | ((at[1] + 64) << 16) | (at[2] + 64))) continue;
            double x = at[0] / 16d, y = at[1] / 16d, z = at[2] / 16d;
            best = Math.max(best, y);
            if (c.onLadder(x, y, z) && c.free(x, y + MOVE / 16d, z)) todo.add(new long[] {at[0], at[1] + MOVE, at[2]});
            for (int[] d : new int[][] {{MOVE, 0}, {-MOVE, 0}, {0, MOVE}, {0, -MOVE}}) {
                double nx = (at[0] + d[0]) / 16d, nz = (at[2] + d[1]) / 16d;
                if (nx < -1 || nx > X + 1 || nz < -1 || nz > Z) continue;
                for (double up = 0; up <= rise + 1e-6; up += 1 / 16d) {
                    if (!c.free(x, y + up, z)) break;
                    if (!c.free(nx, y + up, nz)) continue;
                    double land = c.onLadder(nx, y, nz) ? y : c.floor(nx, y + up, nz);
                    if (c.free(nx, land, nz)) {
                        todo.add(new long[] {at[0] + d[0], Math.round(land * 16), at[2] + d[1]});
                    }
                    break;
                }
            }
        }
        return best;
    }

    // ---- the tests ---------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"default", "ladder", "ladderonly", "tuff", "woodstairs"})
    @DisplayName("Climbs to the deck, or the bed for a bare ladder, at every height and variant roll")
    void climbsToTheDeck(String name) throws IOException {
        Map<BlockPos, BlockState> base = cells(name);
        VariantDoc doc = sidecar(name);
        Set<Map<BlockPos, BlockState>> looks = new HashSet<>();
        if (doc == null) looks.add(base);
        else {
            // What worldgen would roll at many spots, plus every candidate of every cell at least once.
            for (int i = 0; i < 200; i++) {
                Map<BlockPos, BlockState> copy = new HashMap<>(base);
                for (CarriageVariantBlocks.Entry e : doc.entries()) {
                    BlockPos cell = e.localPos();
                    List<VariantState> all = doc.statesAt(cell);
                    VariantState pick = i < 100 ? doc.resolve(cell, 77L, i * 100) : all.get(i % all.size());
                    copy.put(cell, placed(doc, cell, pick, 77L, i * 100));
                }
                looks.add(copy);
            }
        }
        List<String> stuck = new ArrayList<>();
        for (Map<BlockPos, BlockState> look : looks) {
            // A chest on a corner sits a pixel low, so the step off it takes a jump. Nothing else may.
            boolean chest = look.values().stream().anyMatch(s -> s.getBlock() instanceof ChestBlock);
            for (int rows = 3; rows <= 2 * Y + 3; rows++) {
                Map<BlockPos, BlockState> blocks = stack(look, rows);
                int top = rows;
                if (name.equals("ladderonly")) {
                    // Nothing stands behind a rung over the bed, so this one ends level with the bed.
                    top = rows - 2;
                    int bedTop = top;
                    blocks.keySet().removeIf(p -> p.getY() >= bedTop);
                }
                double got = highest(blocks, rows, chest ? JUMP : STEP);
                if (got < top) stuck.add(rows + " rows" + (chest ? " (chest)" : "") + ": stops at " + got);
            }
        }
        assertEquals(List.of(), stuck, name + " cannot be climbed");
    }

    @Test
    @DisplayName("The default staircase's variant corner is always a whole block")
    void variantCornerIsWhole() throws IOException {
        VariantDoc doc = sidecar("default");
        BlockPos corner = new BlockPos(0, 4, 2);
        for (int x = 0; x < 20_000; x += 100) {
            BlockState s = placed(doc, corner, doc.resolve(corner, 5L, x), 5L, x);
            if (s.getBlock() instanceof ChestBlock) continue;
            assertTrue(s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, corner), "at x=" + x + ": " + s);
        }
        // Saving it from the editor must not turn it back into half a slab.
        VariantDoc saved = VariantDoc.parse(new java.io.StringReader(doc.toJsonText()), MirrorDefaults.NONE,
            VariantPick.PLAIN, "default", "test");
        assertEquals(doc.statesAt(corner), saved.statesAt(corner));
    }

    /** An empty worldgen chunk, for its post-processing list. */
    private static ProtoChunk chunk(BlockPos at) {
        MappedRegistry<Biome> biomes = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        biomes.register(Biomes.PLAINS, new Biome.BiomeBuilder().hasPrecipitation(false).temperature(0).downfall(0)
            .specialEffects(new BiomeSpecialEffects.Builder().fogColor(0).waterColor(0).waterFogColor(0).skyColor(0).build())
            .mobSpawnSettings(MobSpawnSettings.EMPTY).generationSettings(BiomeGenerationSettings.EMPTY).build(),
            RegistrationInfo.BUILT_IN);
        return new ProtoChunk(new ChunkPos(at), UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 384),
            biomes.freeze(), null);
    }

    private static WorldGenLevel world(Map<BlockPos, BlockState> blocks, List<Integer> flags) {
        return world(blocks, flags, chunk(new BlockPos(431, 72, 7)));
    }

    /** A block map and one chunk behind the {@link WorldGenLevel} calls {@link StairsColumn} makes. */
    private static WorldGenLevel world(Map<BlockPos, BlockState> blocks, List<Integer> flags, ProtoChunk chunk) {
        return (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
            new Class<?>[] {WorldGenLevel.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getBlockState" -> blocks.getOrDefault(((BlockPos) args[0]).immutable(), Blocks.AIR.defaultBlockState());
                case "setBlock" -> {
                    blocks.put(((BlockPos) args[0]).immutable(), (BlockState) args[1]);
                    flags.add((Integer) args[2]);
                    yield true;
                }
                case "getChunk" -> chunk;
                default -> throw new UnsupportedOperationException(method.getName());
            });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Dropped rungs go back, facing away from the line, and only inside the clip box")
    void rungsGoBack(boolean flipped) throws IOException {
        int originZ = 7, topY = 78, bedY = 76;
        BlockPos origin = new BlockPos(431, topY - Y + 1, flipped ? originZ : originZ + Z - 1);
        StructurePlaceSettings settings = new StructurePlaceSettings()
            .setBoundingBox(new BoundingBox(431, 72, originZ, 433, topY, originZ + Z - 1));
        if (!flipped) settings.setMirror(Mirror.LEFT_RIGHT);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        List<Integer> flags = new ArrayList<>();
        StairsColumn.restoreRungs(world(blocks, flags), template("ladderonly"), origin, settings, bedY);

        assertEquals(5, blocks.size(), "rows 72..76: none over the bed");
        int z = flipped ? originZ + Z - 1 : originZ;   // the cell beside the line
        var away = flipped ? net.minecraft.core.Direction.NORTH : net.minecraft.core.Direction.SOUTH;
        for (int y = 72; y <= bedY; y++) {
            BlockState s = blocks.get(new BlockPos(432, y, z));
            assertEquals(Blocks.LADDER, s.getBlock());
            assertEquals(away, s.getValue(LadderBlock.FACING));
        }
        assertTrue(flags.stream().allMatch(f -> (f & Block.UPDATE_KNOWN_SHAPE) != 0), "no neighbour check");
        flags.clear();
        StairsColumn.restoreRungs(world(blocks, flags), template("ladderonly"), origin, settings, bedY);
        assertEquals(List.of(), flags, "rungs still standing are left alone");
    }

    @Test
    @DisplayName("A rung in a cell worldgen filed for a later check is taken off the list, so it cannot drop")
    void rungsAreNotCheckedLater() throws IOException {
        BlockPos origin = new BlockPos(431, 71, 7);
        BlockPos rung = new BlockPos(432, 74, 9), beside = new BlockPos(433, 74, 9);
        ProtoChunk chunk = chunk(rung);
        for (BlockPos p : List.of(rung, beside, rung)) {
            chunk.addPackedPostProcess(ProtoChunk.packOffsetCoordinates(p), chunk.getSectionIndex(p.getY()));
        }
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        // Standing already or not, it must come off the list.
        blocks.put(rung, Blocks.LADDER.defaultBlockState());
        StairsColumn.restoreRungs(world(blocks, new ArrayList<>(), chunk), template("ladderonly"), origin,
            new StructurePlaceSettings(), 78);
        assertEquals(List.of(ProtoChunk.packOffsetCoordinates(beside)),
            List.copyOf(chunk.getPostProcessing()[chunk.getSectionIndex(74)]));
    }

    @Test
    @DisplayName("A cave behind a ladder is filled with the rock next to it, and nothing else is touched")
    void openCellsBehindRungsAreFilled() {
        BlockState rung = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, net.minecraft.core.Direction.NORTH);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int y = 88; y <= 99; y++) {
            blocks.put(new BlockPos(1, y, 2), rung);
            blocks.put(new BlockPos(1, y, 3), Blocks.NETHERRACK.defaultBlockState());
        }
        blocks.remove(new BlockPos(1, 88, 3));                                     // in the tunnel: stays open
        blocks.remove(new BlockPos(1, 94, 3));
        blocks.put(new BlockPos(1, 95, 3), Blocks.LAVA.defaultBlockState());
        blocks.put(new BlockPos(1, 97, 3), Blocks.CHEST.defaultBlockState());
        blocks.put(new BlockPos(1, 99, 3), Blocks.AIR.defaultBlockState());        // the entrance's: stays open
        Map<BlockPos, BlockState> want = new HashMap<>(blocks);
        want.put(new BlockPos(1, 94, 3), Blocks.NETHERRACK.defaultBlockState());
        want.put(new BlockPos(1, 95, 3), Blocks.NETHERRACK.defaultBlockState());

        BoundingBox shaft = new BoundingBox(0, 90, 0, 2, 98, 2);
        Map<BlockPos, BlockState> outside = new HashMap<>(blocks);
        StairsColumn.backRungs(world(outside, new ArrayList<>()), shaft, new BoundingBox(0, 0, 0, 2, 200, 2));
        assertEquals(blocks, outside, "nothing outside the region is written");

        StairsColumn.backRungs(world(blocks, new ArrayList<>()), shaft, null);
        assertEquals(want, blocks);
    }

    @Test
    @DisplayName("Growth is cleared from the column and its headroom, and nowhere else")
    void foliageIsCleared() {
        // Tags are not loaded in unit tests, so the vine stands in for leaves and logs.
        BlockState vine = Blocks.VINE.defaultBlockState();
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        BlockPos.betweenClosed(0, 60, 0, 4, 82, 4).forEach(p -> blocks.put(p.immutable(), vine));
        BlockPos dirt = new BlockPos(2, 65, 2);
        blocks.put(dirt, Blocks.DIRT.defaultBlockState());
        StairsColumn.clearFoliage(world(blocks, new ArrayList<>()), 1, 1, 64, 78, X, Z);
        blocks.forEach((p, s) -> {
            boolean inside = p.getX() >= 1 && p.getX() <= 3 && p.getZ() >= 1 && p.getZ() <= 3
                && p.getY() >= 64 && p.getY() <= 80;
            if (p.equals(dirt)) assertTrue(s.is(Blocks.DIRT));
            else assertEquals(!inside, s.is(Blocks.VINE), "at " + p);
        });
        assertFalse(blocks.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "ladder", "ladderonly", "tuff", "woodstairs"})
    @DisplayName("Stairs that go down through solid ground are dug out, so they can be climbed")
    void groundInTheColumnIsDugOut(String name) throws IOException {
        Map<BlockPos, BlockState> stairs = cells(name);
        VariantDoc doc = sidecar(name);
        if (doc != null) {
            for (CarriageVariantBlocks.Entry e : doc.entries()) {
                stairs.put(e.localPos(), placed(doc, e.localPos(), doc.statesAt(e.localPos()).get(0), 77L, 0));
            }
        }
        int rows = 2 * Y + 2;
        int deck = name.equals("ladderonly") ? rows - 2 : rows;
        Map<BlockPos, BlockState> stamped = stack(stairs, rows);
        if (name.equals("ladderonly")) stamped.keySet().removeIf(p -> p.getY() >= rows - 2);

        // A ledge of rock over the open ground the stairs start from.
        Map<BlockPos, BlockState> world = new HashMap<>();
        BlockPos.betweenClosed(-2, 4, -2, X + 1, rows - 3, Z - 1)
            .forEach(p -> world.put(p.immutable(), Blocks.NETHERRACK.defaultBlockState()));
        BlockPos ground = new BlockPos(0, 0, 0), lava = new BlockPos(1, 2, 0), beside = new BlockPos(X, 6, 0);
        world.put(ground, Blocks.NETHERRACK.defaultBlockState());
        world.put(lava, Blocks.LAVA.defaultBlockState());

        Map<BlockPos, BlockState> undug = new HashMap<>(world);
        undug.putAll(stamped);
        // A ladder's own cells make a shaft a player fits, rock or not; steps need the space between them.
        if (!name.startsWith("ladder")) {
            assertTrue(highest(undug, rows, JUMP) < deck, name + " should be blocked by the rock");
        }

        StairsColumn.clearGround(world(world, new ArrayList<>()), 0, 0, 0, rows - 1, X, Z);
        assertTrue(world.get(ground).is(Blocks.NETHERRACK), "the ground it stands on stays");
        assertTrue(world.get(lava).is(Blocks.LAVA), "lava stays");
        assertTrue(world.get(beside).is(Blocks.NETHERRACK), "rock beside the column stays");
        world.remove(ground);
        world.putAll(stamped);
        assertTrue(highest(world, rows, STEP) >= deck, name + " cannot be climbed once dug out");
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "ladder", "ladderonly", "tuff", "woodstairs"})
    @DisplayName("A tunnel mouth stamped over the stairs buries them, and the repair opens them to the deck again")
    void tunnelMouthOverStairs(String name) throws IOException {
        Map<BlockPos, BlockState> stairs = cells(name);
        VariantDoc doc = sidecar(name);
        if (doc != null) {
            for (CarriageVariantBlocks.Entry e : doc.entries()) {
                stairs.put(e.localPos(), placed(doc, e.localPos(), doc.statesAt(e.localPos()).get(0), 77L, 0));
            }
        }
        Path portals = RepoPaths.resources().resolve("data/dungeontrain/tunnels/portal");
        int rows = 2 * Y + 2, bedY = rows - 3;
        int deck = rows;
        if (name.equals("ladderonly")) deck = bedY + 1;   // a bare ladder ends level with the bed
        for (String portal : List.of("default", "fancytunnel", "darkportal")) {
            Map<BlockPos, BlockState> mouth = cells(portals, portal);
            // The mouth's open end short of the stairs, across them, and past them.
            for (int shift : new int[] {0, 1, 4, 7}) {
                Map<BlockPos, BlockState> blocks = stack(stairs, rows);
                if (name.equals("ladderonly")) blocks.keySet().removeIf(p -> p.getY() > bedY);
                Map<BlockPos, BlockState> before = Map.copyOf(blocks);
                mouth.forEach((p, state) -> {
                    // Local z 0 of a tunnel piece is the column three out from the line: the stairs' own far row.
                    if (p.getZ() < Z) blocks.put(p.offset(-shift, bedY, 0), state);
                });
                String where = name + " under " + portal + " at " + shift;
                assertTrue(highest(blocks, rows, JUMP) < deck, where + " should be buried");

                StairsRepair.openColumn(world(blocks, new ArrayList<>()),
                    new BoundingBox(0, 0, 0, X - 1, rows - 1 + StairsColumn.HEADROOM, Z - 1), bedY);
                before.forEach((p, state) -> {
                    if (p.getY() < bedY) assertEquals(state, blocks.get(p), where + ": below the bed is left alone");
                });
                blocks.putAll(before);
                assertTrue(highest(blocks, rows, STEP) >= deck, where + " cannot be climbed after the repair");
            }
        }
    }
}
