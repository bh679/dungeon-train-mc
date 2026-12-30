package games.brennan.dungeontrain.portal;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which rooms are fit to be shared by two worlds, and that every bundled live room is. */
class PortalLiveRoomCheckTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final String ROOMS = "/data/dungeontrain/portals/room/";
    private static final Vec3i SIZE = new Vec3i(9, 5, 7);
    private static final PortalRoomSettings LIVE = PortalRoomSettings.DEFAULT
        .withDrift(PortalRoomDrift.OFF).withLive(PortalRoomLive.ON);
    private static final BlockState STONE = Blocks.STONE_BRICKS.defaultBlockState();

    // ---- the bundled rooms ----

    @Test
    @DisplayName("The bundled meeting room is live, fit to be, and never rolls")
    void meetingRoomIsFit() throws Exception {
        JsonObject entry = weights().getAsJsonObject("meeting");
        assertNotNull(entry, "meeting is missing from the room weights");
        assertEquals(0, entry.get("weight").getAsInt(), "meeting must not roll until the later pieces land");
        PortalRoomSettings settings = PortalRoomSettings.parse(entry.get("mode").getAsString());
        assertTrue(settings.isLive());
        assertEquals(entry.get("mode").getAsString(), settings.toTag());
        assertEquals(List.of(), bundledProblems("meeting", settings));
        assertEquals(new Vec3i(15, 7, 13), PortalLiveRoomCheck.sizeOf(template("meeting")));
    }

    @Test
    @DisplayName("Every bundled room marked Live is fit to be one")
    void everyBundledLiveRoomIsFit() throws Exception {
        int live = 0;
        for (Map.Entry<String, JsonElement> entry : weights().entrySet()) {
            if (!entry.getValue().isJsonObject() || !entry.getValue().getAsJsonObject().has("mode")) continue;
            PortalRoomSettings settings =
                PortalRoomSettings.parse(entry.getValue().getAsJsonObject().get("mode").getAsString());
            if (!settings.isLive()) continue;
            live++;
            assertEquals(List.of(), bundledProblems(entry.getKey(), settings), entry.getKey());
        }
        assertTrue(live >= 1, "no bundled live room was found, so this test checked nothing");
    }

    /** The check, fed from the jar's own files the way {@link PortalLiveRooms} feeds it from the stores. */
    private List<String> bundledProblems(String name, PortalRoomSettings settings) throws Exception {
        boolean hasVariantCells = getClass().getResource(ROOMS + name + ".variants.json") != null;
        return PortalLiveRoomCheck.problems(settings, template(name), hasVariantCells, null);
    }

    private CompoundTag template(String name) throws Exception {
        try (InputStream in = getClass().getResourceAsStream(ROOMS + name + ".nbt")) {
            assertNotNull(in, name + ".nbt");
            return NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
        }
    }

    private JsonObject weights() throws Exception {
        try (InputStream in = getClass().getResourceAsStream(ROOMS + "weights.json")) {
            assertNotNull(in);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    // ---- made-up rooms ----

    @Test
    @DisplayName("A plain symmetric shell with centred doors is fit")
    void plainRoomIsFit() {
        assertEquals(List.of(), PortalLiveRoomCheck.problems(LIVE, room(shell(SIZE), SIZE), false, SIZE));
    }

    @Test
    @DisplayName("Blocks that face a way are fit when their partner faces the other way")
    void facingPartnersAreFit() {
        Map<BlockPos, BlockState> cells = shell(SIZE);
        BlockState seat = Blocks.SPRUCE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH);
        cells.put(new BlockPos(3, 1, 1), seat);
        cells.put(new BlockPos(5, 1, 5), seat.setValue(StairBlock.FACING, Direction.SOUTH));
        assertEquals(List.of(), PortalLiveRoomCheck.problems(LIVE, room(cells, SIZE), false, SIZE));

        cells.put(new BlockPos(5, 1, 5), seat);
        assertRefused("half turn", cells, SIZE, LIVE);
    }

    @Test
    @DisplayName("A block with no partner opposite is refused")
    void lopsidedIsRefused() {
        Map<BlockPos, BlockState> cells = shell(SIZE);
        cells.put(new BlockPos(2, 1, 2), Blocks.BOOKSHELF.defaultBlockState());
        assertRefused("half turn", cells, SIZE, LIVE);
    }

    @Test
    @DisplayName("Chests, water, waterlogged blocks, fire and TNT are each refused, even placed in pairs")
    void bannedBlocksAreRefused() {
        Map<BlockState, String> banned = Map.of(
            Blocks.BARREL.defaultBlockState(), "block entity",
            Blocks.SPAWNER.defaultBlockState(), "block entity",
            Blocks.WATER.defaultBlockState(), "fluid",
            Blocks.LAVA.defaultBlockState(), "fluid",
            Blocks.STONE_BRICK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true), "fluid",
            Blocks.FIRE.defaultBlockState(), "fire",
            Blocks.SOUL_FIRE.defaultBlockState(), "fire",
            Blocks.TNT.defaultBlockState(), "TNT");
        banned.forEach((state, word) -> {
            Map<BlockPos, BlockState> cells = shell(SIZE);
            cells.put(new BlockPos(2, 1, 2), state);
            cells.put(new BlockPos(6, 1, 4), state);
            assertRefused(word, cells, SIZE, LIVE);
        });
    }

    @Test
    @DisplayName("A block carrying saved data is refused whatever block it is")
    void blockDataIsRefused() {
        CompoundTag template = room(shell(SIZE), SIZE);
        template.getList("blocks", 10).getCompound(0).put("nbt", new CompoundTag());
        assertTrue(mentions(PortalLiveRoomCheck.problems(LIVE, template, false, SIZE), "block entity"));
    }

    @Test
    @DisplayName("Saved entities and variant cells are refused")
    void entitiesAndVariantCellsAreRefused() {
        CompoundTag template = room(shell(SIZE), SIZE);
        ListTag entities = new ListTag();
        entities.add(new CompoundTag());
        template.put("entities", entities);
        assertTrue(mentions(PortalLiveRoomCheck.problems(LIVE, template, false, SIZE), "saved entities"));
        assertTrue(mentions(PortalLiveRoomCheck.problems(LIVE, room(shell(SIZE), SIZE), true, SIZE), "variant cells"));
    }

    @Test
    @DisplayName("An even width is refused: its centred door is one block off after the turn")
    void evenWidthIsRefused() {
        Vec3i even = new Vec3i(9, 5, 8);
        assertRefused("must be odd", shell(even), even, LIVE);
    }

    @Test
    @DisplayName("Doors that do not turn onto each other are refused, and ones that do are fit")
    void doorsMustMeet() {
        Vec3i wide = new Vec3i(9, 5, 11);
        PortalRoomSettings sameSide = LIVE.withDoorOffset(new PortalRoomDoorOffset(2))
            .withExitDoorOffset(new PortalRoomDoorOffset(2));
        assertTrue(mentions(PortalLiveRoomCheck.doorProblems(sameSide, wide), "entry door"));
        PortalRoomSettings opposite = sameSide.withExitDoorOffset(new PortalRoomDoorOffset(-2));
        assertEquals(List.of(), PortalLiveRoomCheck.doorProblems(opposite, wide));
        PortalRoomSettings stepped = LIVE.withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(1));
        assertTrue(mentions(PortalLiveRoomCheck.doorProblems(stepped, wide), "entry door"));
    }

    @Test
    @DisplayName("Settings that roll or unseal the room are refused")
    void settingsAreRefused() {
        assertEquals(List.of(), PortalLiveRoomCheck.settingsProblems(LIVE));
        assertTrue(mentions(PortalLiveRoomCheck.settingsProblems(LIVE.withMode(PortalRoomMode.VOID)), "not Bedrock"));
        assertTrue(mentions(PortalLiveRoomCheck.settingsProblems(LIVE.withLockBlock(PortalRoomLock.AIR_BLOCK)), "not sealed"));
        assertTrue(mentions(PortalLiveRoomCheck.settingsProblems(LIVE.withDrift(PortalRoomDrift.ON)), "Drift"));
        assertTrue(mentions(PortalLiveRoomCheck.settingsProblems(
            LIVE.withBooks(new PortalRoomBooks(PortalRoomBooks.Kind.values()[1]))), "Books"));
        for (PortalRoomContents contents : PortalRoomContents.values()) {
            assertEquals(contents != PortalRoomContents.OFF,
                mentions(PortalLiveRoomCheck.settingsProblems(LIVE.withContents(contents)), "Contents"), contents.id());
        }
    }

    @Test
    @DisplayName("A world that stamps the room at another size is refused")
    void stretchedIsRefused() {
        assertTrue(mentions(
            PortalLiveRoomCheck.problems(LIVE, room(shell(SIZE), SIZE), false, new Vec3i(9, 5, 11)), "this world stamps it"));
    }

    @Test
    @DisplayName("A missing or unreadable template is refused, not thrown on")
    void missingTemplate() {
        assertTrue(mentions(PortalLiveRoomCheck.problems(LIVE, null, false, SIZE), "no template"));
        assertTrue(mentions(PortalLiveRoomCheck.problems(LIVE, new CompoundTag(), false, SIZE), "no size"));
        assertNull(PortalLiveRoomCheck.sizeOf(new CompoundTag()));
    }

    @Test
    @DisplayName("A badly lopsided room lists a few blocks and counts the rest")
    void problemsAreCapped() {
        Map<BlockPos, BlockState> cells = shell(SIZE);
        for (int x = 1; x < 4; x++) {
            for (int z = 1; z < 4; z++) cells.put(new BlockPos(x, 1, z), Blocks.BOOKSHELF.defaultBlockState());
        }
        List<String> problems = PortalLiveRoomCheck.problems(LIVE, room(cells, SIZE), false, SIZE);
        assertEquals(6, problems.size());
        assertTrue(problems.get(5).startsWith("and "), problems.get(5));
    }

    private static void assertRefused(String word, Map<BlockPos, BlockState> cells, Vec3i size,
                                      PortalRoomSettings settings) {
        List<String> problems = PortalLiveRoomCheck.problems(settings, room(cells, size), false, size);
        assertFalse(problems.isEmpty(), word);
        assertTrue(mentions(problems, word), word + " not in " + problems);
    }

    private static boolean mentions(List<String> problems, String word) {
        return problems.stream().anyMatch(p -> p.contains(word));
    }

    /** A closed stone box with a one-wide, two-tall doorway in the middle of each end wall. */
    private static Map<BlockPos, BlockState> shell(Vec3i size) {
        Map<BlockPos, BlockState> cells = new HashMap<>();
        for (int x = 0; x < size.getX(); x++) {
            for (int y = 0; y < size.getY(); y++) {
                for (int z = 0; z < size.getZ(); z++) {
                    boolean wall = x == 0 || x == size.getX() - 1 || y == 0 || y == size.getY() - 1
                        || z == 0 || z == size.getZ() - 1;
                    cells.put(new BlockPos(x, y, z), wall ? STONE : Blocks.AIR.defaultBlockState());
                }
            }
        }
        if (size.getZ() % 2 == 1) {
            for (int y = 1; y <= 2; y++) {
                cells.put(new BlockPos(0, y, size.getZ() / 2), Blocks.AIR.defaultBlockState());
                cells.put(new BlockPos(size.getX() - 1, y, size.getZ() / 2), Blocks.AIR.defaultBlockState());
            }
        }
        return cells;
    }

    /** The cells as a structure template's NBT. */
    private static CompoundTag room(Map<BlockPos, BlockState> cells, Vec3i size) {
        ListTag palette = new ListTag();
        Map<BlockState, Integer> index = new HashMap<>();
        ListTag blocks = new ListTag();
        cells.forEach((pos, state) -> {
            int at = index.computeIfAbsent(state, s -> {
                palette.add(NbtUtils.writeBlockState(s));
                return palette.size() - 1;
            });
            CompoundTag block = new CompoundTag();
            block.put("pos", ints(pos.getX(), pos.getY(), pos.getZ()));
            block.putInt("state", at);
            blocks.add(block);
        });
        CompoundTag template = new CompoundTag();
        template.put("size", ints(size.getX(), size.getY(), size.getZ()));
        template.put("palette", palette);
        template.put("blocks", blocks);
        template.put("entities", new ListTag());
        return template;
    }

    private static ListTag ints(int... values) {
        ListTag list = new ListTag();
        for (int value : values) list.add(IntTag.valueOf(value));
        return list;
    }
}
