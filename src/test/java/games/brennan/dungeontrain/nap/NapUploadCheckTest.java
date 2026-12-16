package games.brennan.dungeontrain.nap;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.data.InstallKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link NapUploadCheck}: what the game says about a waiting nap copy as it sends it. */
final class NapUploadCheckTest {

    private static final String SLOT = "survival-hard";

    @TempDir Path root;
    @TempDir Path keyDir;
    private final UUID player = UUID.randomUUID();
    private JsonObject waiting;

    /** A waiting upload as every build since the first has stored it. */
    @BeforeEach
    void setUp() throws Exception {
        InstallKey.useDirectoryForTests(keyDir);
        CompoundTag tag = new CompoundTag();
        tag.putInt("XpLevel", 12);
        NapSnapshot nap = new NapSnapshot(UUID.randomUUID(), 99L, "0.2355.0", "World 1", tag, 1, 1, "", 1, 1, false, "hard");
        byte[][] file = new byte[1][];
        new NapStore(root).save(player, SLOT, nap, b -> file[0] = b);
        waiting = new JsonObject();
        waiting.addProperty("v", 1);
        waiting.addProperty("uuid", player.toString().replace("-", ""));
        waiting.addProperty("slot", SLOT);
        waiting.addProperty("napId", nap.napId().toString());
        waiting.addProperty("savedAt", 99L);
        waiting.addProperty("cheated", false);
        waiting.addProperty("blob", Base64.getEncoder().encodeToString(file[0]));
    }

    @AfterEach
    void tearDown() {
        InstallKey.resetForTests();
    }

    private String check() {
        JsonObject out = JsonParser.parseString(NapUploadCheck.mark(waiting.toString())).getAsJsonObject();
        JsonObject rest = out.deepCopy();
        rest.remove("fileCheck");
        JsonObject before = waiting.deepCopy();
        before.remove("fileCheck");
        assertEquals(before, rest, "nothing else changes: it is always sent");
        return out.get("fileCheck").getAsString();
    }

    private void editFile(Consumer<CompoundTag> edit) throws Exception {
        CompoundTag file = NbtIo.readCompressed(new ByteArrayInputStream(
            Base64.getDecoder().decode(waiting.get("blob").getAsString())), NbtAccounter.unlimitedHeap());
        edit.accept(file);
        putFile(file);
    }

    private void putFile(CompoundTag file) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(file, out);
        waiting.addProperty("blob", Base64.getEncoder().encodeToString(out.toByteArray()));
    }

    @Test
    @DisplayName("an untouched copy is ok, whichever build stored it")
    void untouched() {
        assertEquals("ok", check());
    }

    @Test
    @DisplayName("an edited nap is changed")
    void editedNap() throws Exception {
        editFile(f -> {
            byte[] body = f.getByteArray(NapSeal.TAG_BODY);
            body[body.length - 2] ^= 1;
            f.putByteArray(NapSeal.TAG_BODY, body);
        });
        assertEquals("changed", check());
    }

    @Test
    @DisplayName("a detail that disagrees with the nap inside is changed")
    void editedDetails() {
        JsonObject good = waiting;
        for (Consumer<JsonObject> edit : java.util.List.<Consumer<JsonObject>>of(
                o -> o.addProperty("savedAt", 100L), o -> o.addProperty("cheated", true),
                o -> o.addProperty("slot", "survival-easy"), o -> o.addProperty("napId", UUID.randomUUID().toString()),
                o -> o.addProperty("uuid", UUID.randomUUID().toString().replace("-", "")),
                o -> o.remove("savedAt"), o -> o.addProperty("savedAt", "x"))) {
            waiting = good.deepCopy();
            edit.accept(waiting);
            assertEquals("changed", check(), waiting.toString().substring(0, 150));
        }
    }

    @Test
    @DisplayName("a copy with its seal stripped off is unsealed, and an answer written into the file is not believed")
    void strippedSeal() throws Exception {
        CompoundTag file = NbtIo.readCompressed(new ByteArrayInputStream(
            Base64.getDecoder().decode(waiting.get("blob").getAsString())), NbtAccounter.unlimitedHeap());
        putFile(NapSeal.bodyIgnoringSeal(file));
        waiting.addProperty("fileCheck", "ok");
        assertEquals("unsealed", check());
    }

    @Test
    @DisplayName("a file that won't open is changed; a body that isn't an object is left alone")
    void unreadable() {
        waiting.addProperty("blob", "AAAA");
        assertEquals("changed", check());
        waiting.addProperty("blob", "not base64!");
        assertEquals("changed", check());
        assertEquals("[1]", NapUploadCheck.mark("[1]"));
        assertEquals("nope{", NapUploadCheck.mark("nope{"));
    }
}
