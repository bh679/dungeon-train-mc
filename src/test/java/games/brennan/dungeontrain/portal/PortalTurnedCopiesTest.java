package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.portal.PortalTurnedCopies.Refusal;
import games.brennan.dungeontrain.portal.tribute.TributeRooms;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.SharedConstants;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which rooms a pair may stand as a turned copy, and that a copied pair is never rolled. */
class PortalTurnedCopiesTest {

    private static final CarriageDims DIMS = CarriageDims.DEFAULT;
    private static final String ROOM = "library";

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Vec3i size(int extraWidth) {
        return new Vec3i(13, PortalRoomLayout.minHeight(DIMS) + 2, PortalRoomLayout.minWidth(DIMS) + extraWidth);
    }

    private static CompoundTag snapshot(Vec3i size) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("v", 2);
        tag.putInt("l", size.getX());
        tag.putInt("h", size.getY());
        tag.putInt("w", size.getZ());
        ListTag cells = new ListTag();
        CompoundTag cell = new CompoundTag();
        cell.put("p", new IntArrayTag(new int[]{0, 0, 0}));
        cell.put("s", NbtUtils.writeBlockState(Blocks.OAK_STAIRS.defaultBlockState()));
        cells.add(cell);
        tag.put("cells", cells);
        return tag;
    }

    private static PortalRoomSettings walls(PortalRoomMode mode) {
        return PortalRoomSettings.DEFAULT.withMode(mode);
    }

    private static Refusal check(String room, PortalRoomSettings settings, CompoundTag snapshot, Vec3i here) {
        return PortalTurnedCopies.check(room, settings, snapshot, DIMS, here);
    }

    @Test
    @DisplayName("A bounded room this world also has, at the same size, is taken")
    void boundedRoomsTaken() {
        Vec3i size = size(4);
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            boolean bounded = !mode.tiles() && !mode.laysGroundPlain() && !mode.laysPlankBridge();
            Refusal refusal = check(ROOM, walls(mode), snapshot(size), size);
            if (bounded) assertNull(refusal, () -> mode + " was refused");
            else assertEquals(Refusal.UNBOUNDED_ROOM, refusal, () -> mode + " is not one box");
        }
        assertNull(check(ROOM, walls(PortalRoomMode.BEDROCK), snapshot(size), size));
        assertNull(check(ROOM, walls(PortalRoomMode.VOID), snapshot(size), size));
        assertNull(check(ROOM, walls(PortalRoomMode.CHUNK_DIMENSION), snapshot(size), size));
        assertEquals(Refusal.UNBOUNDED_ROOM, check(ROOM, walls(PortalRoomMode.ENDLESS_REPETITION), snapshot(size), size));
        assertEquals(Refusal.UNBOUNDED_ROOM, check(ROOM, walls(PortalRoomMode.ENDLESS_OPEN), snapshot(size), size));
    }

    @Test
    @DisplayName("A room this world does not have, or has at another size, is refused")
    void unknownRoom() {
        Vec3i size = size(4);
        assertEquals(Refusal.UNKNOWN_ROOM, check(ROOM, PortalRoomSettings.DEFAULT, snapshot(size), null));
        assertEquals(Refusal.UNKNOWN_ROOM, check(ROOM, PortalRoomSettings.DEFAULT, snapshot(size), size(6)));
    }

    @Test
    @DisplayName("A tribute room, an empty snapshot and an oversized box are refused")
    void otherRefusals() {
        Vec3i size = size(4);
        assertEquals(Refusal.TRIBUTE_ROOM, check(TributeRooms.TEMPLATE, PortalRoomSettings.DEFAULT, snapshot(size), size));
        assertEquals(Refusal.BAD_SNAPSHOT, check(ROOM, PortalRoomSettings.DEFAULT, new CompoundTag(), size));
        assertEquals(Refusal.BAD_SNAPSHOT, check(ROOM, PortalRoomSettings.DEFAULT, null, size));
        Vec3i huge = new Vec3i(PortalRoomLayout.MAX_LENGTH + 8, size.getY(), size.getZ());
        assertEquals(Refusal.SIZE_NOT_LEGAL, check(ROOM, PortalRoomSettings.DEFAULT, snapshot(huge), huge));
    }

    @Test
    @DisplayName("A room whose turned door cannot meet the hallway is refused")
    void doorLine() {
        // One spare cell more on one side than the other: the far door of this even-width room has
        // no mirror image.
        Vec3i size = size(5);
        int max = PortalRoomLayout.maxDoorOffset(DIMS, size.getZ());
        PortalRoomSettings far = PortalRoomSettings.DEFAULT.withExitDoorOffset(new PortalRoomDoorOffset(max));
        assertEquals(Refusal.DOOR_LINE, check(ROOM, far, snapshot(size), size));
        PortalRoomSettings near = PortalRoomSettings.DEFAULT.withExitDoorOffset(new PortalRoomDoorOffset(-max));
        assertNull(check(ROOM, near, snapshot(size), size));
    }

    @Test
    @DisplayName("A copy carries the turned room, the swapped doors and where it came from")
    void copyOf() {
        Vec3i size = size(4);
        PortalRoomSettings host = PortalRoomSettings.DEFAULT
            .withDoorOffset(new PortalRoomDoorOffset(1)).withExitDoorOffset(new PortalRoomDoorOffset(-2));
        CompoundTag captured = snapshot(size);
        PortalTurnedCopy copy = PortalTurnedCopy.of(ROOM, host, captured, "abc", DIMS,
            BuiltInRegistries.BLOCK.asLookup());
        assertNotNull(copy);
        assertEquals(size, copy.size());
        assertEquals(2, copy.settings().doorOffset().value());
        assertEquals(-1, copy.settings().exitDoorOffset().value());
        assertEquals(PortalRoomTurn.turn(captured, BuiltInRegistries.BLOCK.asLookup()), copy.snapshot());
        assertEquals("abc", copy.blob().owner());
        assertEquals(copy.snapshot(), copy.blob().snapshot());
    }

    // ---- as if the pair never rolled ----

    private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/|//[^\\n]*", Pattern.DOTALL);

    private static String code(String file) throws IOException {
        String text = Files.readString(RepoPaths.root().resolve("src/main/java/games/brennan/dungeontrain").resolve(file));
        return COMMENT.matcher(text).replaceAll("").replaceAll("\\s+", " ");
    }

    @Test
    @DisplayName("A copied chunk room keeps the frame and doorways its box came with")
    void copiedBoxIsNotFramedOver() throws IOException {
        String chunk = code("portal/PortalChunkDimension.java");
        assertTrue(chunk.contains("if (PortalTurnedCopies.standsCopy(level, pairKey, structure)) {"));
        assertTrue(chunk.contains("return skinned ? ChunkFramePlacer.Layers.SHELL_ONLY : null;"));
        assertTrue(chunk.contains("boolean unframed = frameLayers(level, structure, pairKey) == null;"));
    }

    /**
     * The roll and everything it writes hang off two flags in {@code ensureStructure}. These pin them:
     * a change that lets a copied pair reach the roll, or one of its records, fails here.
     */
    @Test
    @DisplayName("A copied pair is planned from its copy, and nothing its own roll writes is reached")
    void noTraceOfTheRoll() throws IOException {
        String events = code("event/PortalCarriageEvents.java");
        // A copy is asked for only by a pair that has never stood a room, and stops the roll.
        assertTrue(events.contains("boolean roomless = existing == null && evicted == null;"));
        assertTrue(events.contains("boolean rolling = roomless && copied == null;"));
        // The party, the own-books library and the roll itself are for a rolling pair only.
        assertTrue(events.contains("boolean ownShelfBoost = rolling && ownShelfBoostFor("));
        assertTrue(events.contains(": copied != null ? copied : "));
        // The visit-ruled pick, the rider reservations and the own-books mark, likewise.
        assertTrue(Pattern.compile("if \\(rolling\\) \\{[^}]*PortalRoomVisits\\.onStamped\\(").matcher(events).find());
        assertTrue(events.contains("if (ownShelfBoost) DungeonTrainWorldData.get(level).markOwnShelfPair(pairKey);"));
        // A drifted copy and a tribute room are taken only by a pair with no blob of its own.
        assertTrue(events.contains("if (existing == null && !planned.stampsFromBlob())"));
        // Walking in counts no visit.
        assertTrue(Pattern.compile("if \\(![\\w.]*PortalTurnedCopies\\.isCopy\\(level, pairKey\\)\\) \\{? ?[\\w.]*PortalRoomVisits\\.onEntered\\(")
            .matcher(events).find());
        // And the copied pair is not registered as a fresh drifting room.
        String shared = code("event/SharedRoomEvents.java");
        assertTrue(shared.contains("PortalTurnedCopies.isCopy(level, pairKey)) return; if (!SharedCarriageGate.canDiscover())"));
    }
}
