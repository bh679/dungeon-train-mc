package games.brennan.dungeontrain.mail;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.block.mail.MailboxFinish;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The mailbox's three copper finishes: every block state has a model and every model its textures. */
final class MailboxFinishTest {

    private static final Path ASSETS = RepoPaths.resources().resolve("assets/dungeontrain");
    private static final String[] FACINGS = {"north", "east", "south", "west"};

    @Test
    @DisplayName("every facing x finish x lit x triggered state names a model that exists")
    void everyStateHasAModel() throws IOException {
        JsonObject variants = JsonParser.parseString(Files.readString(ASSETS.resolve("blockstates/mailbox.json")))
            .getAsJsonObject().getAsJsonObject("variants");
        int expected = 0;
        for (String facing : FACINGS) {
            for (MailboxFinish finish : MailboxFinish.values()) {
                for (boolean lit : new boolean[] {true, false}) {
                    for (boolean triggered : new boolean[] {false, true}) {
                        expected++;
                        String key = "facing=" + facing + ",finish=" + finish.getSerializedName()
                            + ",lit=" + lit + ",triggered=" + triggered;
                        JsonElement entry = variants.get(key);
                        assertNotNull(entry, "no block state " + key);
                        String model = entry.getAsJsonObject().get("model").getAsString();
                        assertTrue(model.contains(finish.getSerializedName()), key + " shows " + model);
                        assertModelAndTextures(model);
                    }
                }
            }
        }
        assertEquals(expected, variants.size(), "stray block states in mailbox.json");
    }

    @Test
    @DisplayName("a new mailbox can roll each of the three finishes")
    void randomRollsAllThree() {
        RandomSource random = RandomSource.create(42L);
        Set<MailboxFinish> seen = EnumSet.noneOf(MailboxFinish.class);
        for (int i = 0; i < 200; i++) seen.add(MailboxFinish.random(random));
        assertEquals(EnumSet.allOf(MailboxFinish.class), seen);
    }

    private static void assertModelAndTextures(String model) throws IOException {
        Path file = ASSETS.resolve("models/" + model.substring("dungeontrain:".length()) + ".json");
        assertTrue(Files.isRegularFile(file), "missing model " + file);
        JsonObject textures = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("textures");
        for (Map.Entry<String, JsonElement> t : textures.entrySet()) {
            String id = t.getValue().getAsString();
            Path png = ASSETS.resolve("textures/" + id.substring("dungeontrain:".length()) + ".png");
            assertTrue(Files.isRegularFile(png), model + " " + t.getKey() + " has no texture " + png);
        }
    }
}
