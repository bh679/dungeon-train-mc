package games.brennan.dungeontrain.client.oldtextures;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OldTextureTableTest {

    @Test
    void everyBundledTableLoads() throws IOException {
        for (OldTextureEra era : OldTextureEra.values()) {
            OldTextureTable table = OldTextureTable.load(era);
            assertFalse(table.names().isEmpty(), era.name());
            assertTrue(table.names().contains("stone"), era.name());
            assertTrue(table.names().containsAll(table.untinted()), era.name() + " untinted names a missing texture");
        }
    }

    @Test
    void theSheetErasReadOneSheetAndReleaseReadsFiles() throws IOException {
        assertEquals("terrain.png", OldTextureTable.load(OldTextureEra.BETA).sheet());
        assertEquals(1, OldTextureTable.load(OldTextureEra.BETA).tiles().get("stone"));
        OldTextureTable release = OldTextureTable.load(OldTextureEra.RELEASE_112);
        assertFalse(release.isSheet());
        assertEquals("grass_top", release.files().get("grass_block_top"));
    }

    /** Alpha, Infdev and Classic painted grass and leaves green themselves; Beta tinted them by biome. */
    @Test
    void onlyTheBuildsWithTheirOwnGreenDropTheTint() throws IOException {
        for (OldTextureEra era : new OldTextureEra[] {OldTextureEra.ALPHA, OldTextureEra.INFDEV, OldTextureEra.CLASSIC}) {
            OldTextureTable table = OldTextureTable.load(era);
            assertTrue(table.untinted().contains("grass_block_top"), era.name());
            assertTrue(table.hidden().contains("grass_block_side_overlay"), era.name());
        }
        assertTrue(OldTextureTable.load(OldTextureEra.BETA).untinted().isEmpty());
        assertTrue(OldTextureTable.load(OldTextureEra.BETA).hidden().isEmpty());
    }

    @Test
    void aTileOffTheSheetIsRefused() {
        assertThrows(IOException.class, () -> parse("{\"source\":\"sheet\",\"file\":\"terrain.png\",\"tiles\":{\"stone\":256}}"));
        assertThrows(IOException.class, () -> parse("{\"source\":\"sheet\",\"file\":\"terrain.png\",\"tiles\":{\"stone\":-1}}"));
    }

    /** Names become file names on the player's disk, so nothing with a path in it gets through. */
    @Test
    void aNameThatIsNotAPlainWordIsRefused() {
        assertThrows(IOException.class, () -> parse("{\"source\":\"sheet\",\"file\":\"terrain.png\",\"tiles\":{\"../stone\":1}}"));
        assertThrows(IOException.class, () -> parse("{\"source\":\"files\",\"prefix\":\"a/\",\"files\":{\"stone\":\"../../x\"}}"));
        assertThrows(IOException.class, () -> parse("not json"));
    }

    @Test
    void changingATableChangesItsVersion() throws IOException {
        OldTextureTable a = parse("{\"source\":\"sheet\",\"file\":\"terrain.png\",\"tiles\":{\"stone\":1}}");
        OldTextureTable b = parse("{\"source\":\"sheet\",\"file\":\"terrain.png\",\"tiles\":{\"stone\":2}}");
        assertNotEquals(a.version(), b.version());
    }

    private static OldTextureTable parse(String json) throws IOException {
        return OldTextureTable.parse(json.getBytes(StandardCharsets.UTF_8));
    }
}
