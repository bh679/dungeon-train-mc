package games.brennan.dungeontrain.perks;

import games.brennan.dungeonperks.perks.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keeps {@code docs/perks/progression.json} (the website's Progression tab) on the code. Fails when a
 * perk's maths, a stat, tree.json or a stat label changed without regenerating it:
 * {@code ./gradlew test --tests '*PerkProgressionExportTest' -PwritePerkProgression}.
 */
class PerkProgressionExportTest {

    private static Path output() {
        String repo = System.getProperty("dungeontrain.test.repoDir", ".");
        return Path.of(repo).resolve(PerkProgressionExport.OUTPUT);
    }

    @Test
    @DisplayName("docs/perks/progression.json matches the perk code")
    void fileIsCurrent() throws Exception {
        String fresh = PerkProgressionExport.render();
        Path file = output();
        if (Boolean.getBoolean("dungeontrain.test.writePerkProgression")) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, fresh, StandardCharsets.UTF_8);
        }
        String committed = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
        assertEquals(committed, fresh, PerkProgressionExport.OUTPUT + " is stale. Regenerate it: "
            + "./gradlew test --tests '*PerkProgressionExportTest' -PwritePerkProgression");
    }

    @Test
    @DisplayName("the numbers are the code's: Totem, Healing, Armour and the rank costs")
    void spotChecks() throws Exception {
        JsonObject root = JsonParser.parseString(PerkProgressionExport.render()).getAsJsonObject();
        assertEquals(1, root.getAsJsonObject("costs").getAsJsonArray("perkPointsPerRank").get(0).getAsInt());
        assertEquals(2, root.getAsJsonObject("costs").getAsJsonArray("perkPointsPerRank").get(10).getAsInt());
        JsonObject totem = stat(root, "totem", "cooldown");
        assertEquals(27.9, totem.getAsJsonArray("values").get(1).getAsDouble(), 1e-9);
        assertEquals(14.52, totem.getAsJsonArray("values").get(10).getAsDouble(), 1e-2);
        assertEquals(20, stat(root, "armour", "armour").getAsJsonArray("values").get(10).getAsDouble(), 1e-9);
        boolean anyUnbuilt = false;
        for (var p : root.getAsJsonArray("perks")) {
            JsonObject o = p.getAsJsonObject();
            if (!o.get("built").getAsBoolean()) {
                anyUnbuilt = true;
                assertTrue(o.getAsJsonArray("stats").isEmpty(), "an unbuilt perk has stats: " + o.get("id"));
            }
        }
        assertTrue(anyUnbuilt, "expected some coming-soon perks");
    }

    private static JsonObject stat(JsonObject root, String perk, String stat) {
        for (var p : root.getAsJsonArray("perks")) {
            JsonObject o = p.getAsJsonObject();
            if (!o.get("id").getAsString().equals(perk)) continue;
            for (var s : o.getAsJsonArray("stats")) {
                if (s.getAsJsonObject().get("id").getAsString().equals(stat)) return s.getAsJsonObject();
            }
        }
        throw new AssertionError("no stat " + perk + "/" + stat);
    }
}
