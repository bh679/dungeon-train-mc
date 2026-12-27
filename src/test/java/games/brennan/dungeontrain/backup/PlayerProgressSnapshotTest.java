package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.backup.PlayerProgressSnapshot.Advancements;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Pins the {@code progress} block the relay's player-progress.js validates. */
class PlayerProgressSnapshotTest {

    private static final ResourceLocation STONE = ResourceLocation.parse("minecraft:story/mine_stone");
    private static final ResourceLocation MOBS = ResourceLocation.parse("dungeontrain:enchiridion/most_wanted");

    private static PlayerProgressSnapshot sample() {
        return new PlayerProgressSnapshot(
            Map.of("hard", new Advancements(Set.of(STONE), Set.of(), Map.of(MOBS, Set.of("b", "a")), true)),
            Map.of("normal_freeplay", Map.of("health", 3)));
    }

    @Test
    @DisplayName("the wire shape the relay expects")
    void wireShape() {
        assertEquals(JsonParser.parseString("""
            {"v":1,
             "advancements":{"hard":{"granted":["minecraft:story/mine_stone"],"absorbed":[],
               "criteria":{"dungeontrain:enchiridion/most_wanted":["a","b"]},"tainted":true}},
             "perks":{"normal_freeplay":{"health":3}}}"""), sample().toJson());
    }

    @Test
    @DisplayName("what is written reads back the same")
    void roundTrip() {
        assertEquals(sample(), PlayerProgressSnapshot.parse(sample().toJson()));
    }

    @Test
    @DisplayName("nothing to save, or too much for the relay, sends no block")
    void emptyAndOversize() {
        assertNull(PlayerProgressSnapshot.EMPTY.toUpload());
        Set<ResourceLocation> many = new LinkedHashSet<>();
        for (int i = 0; i < 12_000; i++) many.add(ResourceLocation.parse("dungeontrain:pad/some_long_advancement_name_" + i));
        assertNull(new PlayerProgressSnapshot(
            Map.of("normal", new Advancements(many, Set.of(), Map.of(), false)), Map.of()).toUpload());
    }

    @Test
    @DisplayName("bad entries are dropped, and a block with nothing left is no block")
    void parseDropsBadEntries() {
        assertNull(PlayerProgressSnapshot.parse(null));
        assertNull(PlayerProgressSnapshot.parse(JsonParser.parseString("[]")));
        assertNull(PlayerProgressSnapshot.parse(JsonParser.parseString("{\"v\":2,\"perks\":{\"normal\":{\"health\":1}}}")));
        JsonObject o = JsonParser.parseString("""
            {"v":1,"advancements":{"../x":{"granted":["a:b"]},"normal":{"granted":["BAD ID",7,"minecraft:story/mine_stone"]}},
             "perks":{"normal":{"health":-2,"speed":"x","jump":2}}}""").getAsJsonObject();
        PlayerProgressSnapshot p = PlayerProgressSnapshot.parse(o);
        assertEquals(Set.of("normal"), p.advancements().keySet());
        assertEquals(Set.of(STONE), p.advancements().get("normal").granted());
        assertEquals(Map.of("normal", Map.of("jump", 2)), p.perks());
    }
}
