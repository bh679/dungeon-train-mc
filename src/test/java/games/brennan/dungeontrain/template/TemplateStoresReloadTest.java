package games.brennan.dungeontrain.template;

import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An import, a package switch or turning custom content on goes through {@link TemplateStores}.
 * A list it leaves out keeps showing the old templates until a restart, which is how saved whole
 * halves went missing. The reload needs a running game, so this reads the source instead.
 */
class TemplateStoresReloadTest {

    private static final String SOURCE = "src/main/java/games/brennan/dungeontrain/template/TemplateStores.java";

    @ParameterizedTest
    @ValueSource(strings = {"WholeCarriageRegistry", "WholeHalfRegistry", "CarriageGroupRegistry"})
    void everyWholeListIsReloaded(String registry) throws IOException {
        String source = Files.readString(RepoPaths.root().resolve(SOURCE));
        assertTrue(source.contains("." + registry + ".reload();"), registry + " is missing from the shared reload");
    }
}
