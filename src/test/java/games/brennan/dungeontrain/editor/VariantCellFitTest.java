package games.brennan.dungeontrain.editor;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.builder.BuilderPhotoPaths;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Which of a build's variant cells survive its blocks being swapped for an older version. A cell that
 * stays where it does not belong stamps the newest version's block into the old room.
 */
final class VariantCellFitTest {

    private static final BlockPos CELL = new BlockPos(1, 2, 3);
    private static final String STONE_OR_BRICK = "\"minecraft:stone\",\"minecraft:bricks\"";
    private static final BuilderPhotoPaths.Kind CONTENTS = BuilderPhotoPaths.Kind.CONTENTS;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static String doc(String cells) {
        return "{\"schemaVersion\":" + games.brennan.dungeontrain.track.variant.TrackVariantBlocks.CURRENT_SCHEMA_VERSION
            + ",\"variants\":{" + cells + "}}";
    }

    private static Set<String> kept(String json, Map<BlockPos, BlockState> blocks) {
        JsonObject root = JsonParser.parseString(VariantCellFit.fit(json, blocks).text()).getAsJsonObject();
        return root.getAsJsonObject("variants").keySet();
    }

    @Test
    @DisplayName("a cell stays when the old block is any of its options, not only the first")
    void keepsAnyOption() {
        String json = doc("\"1,2,3\":[" + STONE_OR_BRICK + "]");
        for (var block : new net.minecraft.world.level.block.Block[] {Blocks.STONE, Blocks.BRICKS}) {
            VariantCellFit.Fitted fitted = VariantCellFit.fit(json, Map.of(CELL, block.defaultBlockState()));
            assertEquals(json, fitted.text(), "an untouched document is kept to the letter");
            assertEquals(0, fitted.dropped());
        }
    }

    @Test
    @DisplayName("a cell goes when the old block there is something else, and its neighbours stay")
    void dropsMismatch() {
        String json = doc("\"1,2,3\":[" + STONE_OR_BRICK + "],\"1,2,4\":[" + STONE_OR_BRICK + "]");
        Map<BlockPos, BlockState> blocks = Map.of(CELL, Blocks.GLASS.defaultBlockState(),
            CELL.south(), Blocks.STONE.defaultBlockState());
        assertEquals(1, VariantCellFit.fit(json, blocks).dropped());
        assertEquals(Set.of("1,2,4"), kept(json, blocks));
    }

    @Test
    @DisplayName("a cell on a space the old build left empty, or did not reach, goes")
    void dropsAirAndOutOfBounds() {
        String json = doc("\"1,2,3\":[" + STONE_OR_BRICK + "],\"90,2,3\":[" + STONE_OR_BRICK + "]");
        assertEquals(Set.of(), kept(json, Map.of()));
        assertEquals(2, VariantCellFit.fit(json, Map.of()).dropped());
    }

    @Test
    @DisplayName("a build with no variants gets an empty document")
    void blankIsEmpty() {
        assertEquals(VariantCellFit.EMPTY_DOCUMENT, VariantCellFit.fit("", Map.of()).text());
        assertEquals(VariantCellFit.EMPTY_DOCUMENT, VariantCellFit.fit(null, Map.of()).text());
    }

    @Test
    @DisplayName("a reload takes variants and chest contents from the document and nothing else")
    void authoredCarriesTwoRoles() throws IOException {
        String variants = doc("\"1,2,3\":[" + STONE_OR_BRICK + "]");
        JsonObject files = new JsonObject();
        files.addProperty(TemplateSidecars.ROLE_VARIANTS, variants);
        files.addProperty(TemplateSidecars.ROLE_CONTAINERS, "K");
        JsonObject root = new JsonObject();
        root.add("files", files);
        root.add("weights", JsonParser.parseString("{\"weight\":99,\"minLevel\":7}"));

        TemplateSidecars.Authored newest = TemplateSidecars.authoredFor(CONTENTS, "", "room", root.toString(), null);
        assertEquals(new TemplateSidecars.Authored(variants, "K", 0), newest);

        TemplateSidecars.Authored old = TemplateSidecars.authoredFor(CONTENTS, "", "room", root.toString(),
            Map.of(CELL, Blocks.GLASS.defaultBlockState()));
        assertEquals(1, old.droppedVariants());
        assertEquals("K", old.containers());
    }

    @Test
    @DisplayName("a build that lost its variants on the relay loses them here too")
    void missingRoleEmpties() throws IOException {
        TemplateSidecars.Authored authored = TemplateSidecars.authoredFor(CONTENTS, "", "room",
            "{\"files\":{\"containers\":\"K\"}}", null);
        assertEquals(Optional.of(VariantCellFit.EMPTY_DOCUMENT), Optional.ofNullable(authored.variants()));
    }

    @Test
    @DisplayName("a document that will not read is refused before anything is written")
    void unreadableRefused() {
        assertThrows(IOException.class,
            () -> TemplateSidecars.authoredFor(CONTENTS, "", "room", "{not json", null));
        assertThrows(IOException.class, () -> TemplateSidecars.authoredFor(CONTENTS, "", "room",
            "{\"files\":{\"variants\":\"{not json\"}}", Map.of()));
    }

    @Test
    @DisplayName("a blank document leaves the chests here alone")
    void blankDocumentLeavesContainers() throws IOException {
        assertNull(TemplateSidecars.authoredFor(CONTENTS, "", "no_such_room", "", null).containers());
    }
}
