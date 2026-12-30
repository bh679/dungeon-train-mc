package games.brennan.dungeontrain.cheat;

import com.google.gson.JsonParser;
import games.brennan.dungeontrain.cheat.SpawnPackIntegrity.Kind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which data pack files count as changing mob spawns. A wrong yes costs a player their run, so the clean cases matter most. */
class SpawnPackIntegrityTest {

    private static boolean added(Kind kind, String json) {
        return SpawnPackIntegrity.changesSpawns(kind, JsonParser.parseString(json), false, null);
    }

    private static boolean replacing(Kind kind, String json, String shipped) {
        return SpawnPackIntegrity.changesSpawns(kind, JsonParser.parseString(json), true, JsonParser.parseString(shipped));
    }

    @Test
    @DisplayName("Biome modifiers that add or remove spawns or spawn costs count")
    void spawnModifiersCount() {
        for (String type : new String[] {"add_spawns", "remove_spawns", "add_spawn_costs", "remove_spawn_costs"}) {
            assertTrue(added(Kind.BIOME_MODIFIER, "{\"type\":\"neoforge:" + type + "\"}"), type);
        }
        assertTrue(added(Kind.STRUCTURE_MODIFIER, "{\"type\":\"neoforge:add_spawns\"}"));
    }

    @Test
    @DisplayName("Modifiers that only add or remove features or carvers do not count")
    void featureModifiersAreClean() {
        for (String type : new String[] {"add_features", "remove_features", "add_carvers", "remove_carvers", "none"}) {
            assertFalse(added(Kind.BIOME_MODIFIER, "{\"type\":\"neoforge:" + type + "\"}"), type);
        }
    }

    @Test
    @DisplayName("A modifier type we don't know, or none at all, counts")
    void unknownModifierCounts() {
        assertTrue(added(Kind.BIOME_MODIFIER, "{\"type\":\"creeperoverhaul:cave_creeper\"}"));
        assertTrue(added(Kind.BIOME_MODIFIER, "{}"));
    }

    @Test
    @DisplayName("Replacing a shipped file counts, even with one that does nothing: it switches the original off")
    void replacingCounts() {
        assertTrue(replacing(Kind.BIOME_MODIFIER, "{\"type\":\"neoforge:none\"}", "{\"type\":\"neoforge:add_spawns\"}"));
        assertTrue(replacing(Kind.STRUCTURE, "{\"spawn_overrides\":{}}", "{\"spawn_overrides\":{\"monster\":{}}}"));
    }

    @Test
    @DisplayName("An identical copy of a shipped file changes nothing")
    void identicalCopyIsClean() {
        assertFalse(replacing(Kind.BIOME, "{\"spawners\":{}, \"downfall\":0.5}", "{\"downfall\":0.5,\"spawners\":{}}"));
    }

    @Test
    @DisplayName("A new biome counts; a new structure only when it lists its own spawns")
    void biomesAndStructures() {
        assertTrue(added(Kind.BIOME, "{\"spawners\":{}}"));
        assertFalse(added(Kind.STRUCTURE, "{\"type\":\"minecraft:jigsaw\",\"spawn_overrides\":{}}"));
        assertFalse(added(Kind.STRUCTURE, "{\"type\":\"minecraft:jigsaw\"}"));
        assertTrue(added(Kind.STRUCTURE, "{\"spawn_overrides\":{\"monster\":{\"spawns\":[]}}}"));
    }

    @Test
    @DisplayName("A file that can't be read never counts")
    void unreadableIsClean() {
        assertFalse(SpawnPackIntegrity.changesSpawns(Kind.BIOME, null, true, null));
        assertFalse(added(Kind.BIOME, "[]"));
    }

    @Test
    @DisplayName("The player sees the pack's file name")
    void names() {
        assertEquals("My Pack.zip", SpawnPackIntegrity.displayName("file/My Pack.zip"));
    }
}
