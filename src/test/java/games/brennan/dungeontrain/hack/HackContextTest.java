package games.brennan.dungeontrain.hack;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.provenance.ItemProvenance;
import games.brennan.dungeontrain.util.WorldIds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HackContextTest {

    @Test
    @DisplayName("Context carries world, dimension, position, carriage and drift")
    void fullContext() {
        JsonObject c = HackContext.contextJson("New World", "00000000000000ab", true, "minecraft:overworld",
            12, -40, 9000, "A-12", 345, "0123456789abcdef0123456789abcdef");
        JsonObject w = c.getAsJsonObject("world");
        assertEquals("New World", w.get("name").getAsString());
        assertEquals("00000000000000ab", w.get("id").getAsString());
        assertTrue(w.get("server").getAsBoolean());
        assertEquals("minecraft:overworld", c.get("dim").getAsString());
        assertEquals(3, c.getAsJsonArray("pos").size());
        assertEquals(-40, c.getAsJsonArray("pos").get(1).getAsInt());
        assertEquals("A-12", c.get("carriage").getAsString());
        assertEquals(345, c.getAsJsonObject("drift").get("id").getAsInt());
        assertEquals("0123456789abcdef0123456789abcdef", c.getAsJsonObject("drift").get("creator").getAsString());
    }

    @Test
    @DisplayName("Carriage and drift are left out off the train; a long world name is clipped")
    void minimalContext() {
        JsonObject c = HackContext.contextJson("x".repeat(200), "ffffffffffffffff", false, "minecraft:the_nether",
            0, 64, 0, null, null, null);
        assertEquals(HackContext.MAX_WORLD_NAME, c.getAsJsonObject("world").get("name").getAsString().length());
        assertFalse(c.getAsJsonObject("world").get("server").getAsBoolean());
        assertFalse(c.has("carriage"));
        assertFalse(c.has("drift"));
        assertFalse(HackContext.contextJson("w", "0", false, "d", 0, 0, 0, " ", 7, "")
            .getAsJsonObject("drift").has("creator"), "a lease without an owner sends no creator");
    }

    @Test
    @DisplayName("Origin: how, who without dashes, name, epoch day, carriage, ain")
    void origin() {
        UUID who = UUID.fromString("12345678-9abc-def0-1234-56789abcdef0");
        JsonObject o = HackContext.originJson(new ItemProvenance.View(ItemProvenance.How.FOUND, Optional.of(who),
            "Zantek2", 20_434L, Optional.of("B-3"), 2, true));
        assertEquals("found", o.get("how").getAsString());
        assertEquals("123456789abcdef0123456789abcdef0", o.get("who").getAsString());
        assertEquals("Zantek2", o.get("name").getAsString());
        assertEquals(20_434L, o.get("day").getAsLong());
        assertEquals("B-3", o.get("carriage").getAsString());
        assertTrue(o.get("ain").getAsBoolean());

        JsonObject old = HackContext.originJson(new ItemProvenance.View(ItemProvenance.How.OLD, Optional.empty(),
            "Someone", 1L, Optional.empty(), 0, false));
        assertEquals("old", old.get("how").getAsString());
        assertFalse(old.has("who"));
        assertFalse(old.has("carriage"));
        assertFalse(old.get("ain").getAsBoolean());
    }

    @Test
    @DisplayName("World id keeps the inventory restore's hash")
    void worldIdUnchanged() {
        long seed = 123456789L;
        String name = "New World";
        assertEquals(String.format("%016x", seed * 31 + name.hashCode()), WorldIds.of(seed, name));
        assertEquals(String.format("%016x", seed * 31), WorldIds.of(seed, null));
        assertTrue(WorldIds.of(-5L, "x").matches("[0-9a-f]{16}"));
    }
}
