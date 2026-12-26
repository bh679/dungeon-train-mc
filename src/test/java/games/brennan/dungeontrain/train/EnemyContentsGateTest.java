package games.brennan.dungeontrain.train;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link EnemyContentsGate}: no Enemies contents where the run's mobs would still be switched off. */
final class EnemyContentsGateTest {

    private static final Path DATA = RepoPaths.resources().resolve("data/dungeontrain");
    /** Default train: three 9-long carriages and two half pads. */
    private static final int GROUP = 3;
    private static final int STRIDE = 37;
    private static final int SEEDS = 200;
    private static final int CARRIAGES = 30;

    @BeforeEach
    void cleanSlate() {
        CarriageContentsRegistry.clear();
        CarriageContentsWeights.clear();
        CarriageContentsPools.clearCache();
    }

    @AfterEach
    void restore() {
        cleanSlate();
        Trains.clearRegistry();
    }

    private static int progress(int travelled, double blocksAway) {
        return EnemyContentsGate.progressAtMobSpawn(travelled, blocksAway, 0, GROUP, STRIDE);
    }

    @Test
    @DisplayName("a group whose mobs go in at once is judged at today's progress")
    void nearGroupUsesProgressNow() {
        assertEquals(0, progress(0, 0));
        assertEquals(4, progress(4, 48));
        assertEquals(5, progress(-5, 10), "riding backwards counts the same");
    }

    @Test
    @DisplayName("a group far ahead counts the whole groups still to ride")
    void farGroupCountsTheRide() {
        assertEquals(3, progress(0, 48 + STRIDE));
        assertEquals(0, progress(0, 48 + STRIDE - 1));
        assertEquals(8, progress(5, 48 + STRIDE + 13));
    }

    @Test
    @DisplayName("with nobody near, the group's own carriage number stands in")
    void nobodyNearUsesCarriageNumber() {
        for (double away : new double[] {Double.POSITIVE_INFINITY, 5000}) {
            assertEquals(0, EnemyContentsGate.progressAtMobSpawn(0, away, 0, GROUP, STRIDE));
            assertEquals(0, EnemyContentsGate.progressAtMobSpawn(0, away, 3, GROUP, STRIDE));
            assertEquals(3, EnemyContentsGate.progressAtMobSpawn(0, away, 6, GROUP, STRIDE), "still before slimes");
            assertEquals(6, EnemyContentsGate.progressAtMobSpawn(0, away, 9, GROUP, STRIDE), "slimes are on by then");
            assertEquals(6, EnemyContentsGate.progressAtMobSpawn(0, away, -12, GROUP, STRIDE), "backwards");
        }
    }

    @Test
    @DisplayName("a respawned group keeps its first answer; another train starts afresh")
    void firstAnswerIsKept() {
        UUID train = UUID.randomUUID();
        assertTrue(Trains.withoutEnemiesOrRecord(train, 3, true));
        assertTrue(Trains.withoutEnemiesOrRecord(train, 3, false));
        assertFalse(Trains.withoutEnemiesOrRecord(train, 6, false));
        assertFalse(Trains.withoutEnemiesOrRecord(UUID.randomUUID(), 3, false));
    }

    @Test
    @DisplayName("every shipped Enemies group counts, and nothing else does")
    void coversShippedEnemies() throws IOException {
        assertFalse(EnemyContentsGate.isEnemyContents(null));
        for (String id : List.of("things", "cargocontents", "passanger", "default", "narrative")) {
            assertFalse(EnemyContentsGate.isEnemyContents(id), id);
        }
        JsonObject weights = json(DATA.resolve("contents/weights.json"));
        List<String> enemies = weights.keySet().stream().filter(EnemyContentsGate::isEnemyContents).toList();
        assertTrue(enemies.containsAll(List.of("enemies_undead", "enemies_pillagers", "enemies_nether", "enemies_end",
            "enemies_deeper_dark", "enemies_spiders_slimes", "enemies_odd", "enemies_box", "enemies_group",
            "enemies_outside", "enemies_path", "enemiesgroup2")), enemies.toString());
    }

    @Test
    @DisplayName("no shipped shell draws an Enemies contents while the gate holds, and each still gets a real room")
    void shippedShellsDrawSomethingElse() throws IOException {
        JsonObject weights = json(DATA.resolve("contents/weights.json"));
        JsonObject sizes = json(DATA.resolve("contents/sizes.json")).getAsJsonObject("sizes");
        for (String id : weights.keySet()) {
            if (CarriageContentsRegistry.find(id).isEmpty()) {
                CarriageContentsRegistry.register((CarriageContents.Custom) CarriageContents.custom(id));
            }
        }
        for (boolean full : new boolean[] {false, true}) {
            Predicate<String> size = id -> full == (sizes.has(id) && "full".equals(sizes.get(id).getAsString()));
            for (Path file : allowLists(full)) {
                CarriageContentsAllowList allow = allowList(file, weights);
                Set<String> before = draw(allow, size.and(EnemyContentsGate.filter(false)));
                Set<String> held = draw(allow, size.and(EnemyContentsGate.filter(true)));
                assertEquals(before, draw(allow, size), file + ": the open gate changes nothing");
                assertTrue(held.stream().noneMatch(EnemyContentsGate::isEnemyContents), file + ": " + held);
                assertTrue(CarriageContentsRegistry.anyAllowed(allow, size.and(EnemyContentsGate.filter(true))),
                    file + " has nothing but Enemies contents");
            }
        }
    }

    private static Set<String> draw(CarriageContentsAllowList allow, Predicate<String> ok) {
        Set<String> out = new HashSet<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            for (int i = 0; i < CARRIAGES; i++) {
                out.add(CarriageContentsRegistry.pick(seed * 7919L, i, allow, null, ok).id());
            }
        }
        return out;
    }

    private static List<Path> allowLists(boolean full) throws IOException {
        try (Stream<Path> files = Files.list(DATA.resolve(full ? "templates/group" : "templates"))) {
            List<Path> out = new ArrayList<>(files.filter(p -> p.toString().endsWith(".contents-allow.json"))
                .filter(p -> !p.getFileName().toString().startsWith("portal")).sorted().toList());
            assertFalse(out.isEmpty());
            return out;
        }
    }

    /** The shipped file, plus an exclusion for every opt-in contents it does not switch on. */
    private static CarriageContentsAllowList allowList(Path file, JsonObject weights) throws IOException {
        JsonObject o = json(file);
        Set<String> excluded = strings(o, "excluded");
        Set<String> included = strings(o, "included");
        for (String id : weights.keySet()) {
            if (weights.get(id).isJsonObject() && weights.getAsJsonObject(id).has("optIn") && !included.contains(id)) {
                excluded.add(id);
            }
        }
        return new CarriageContentsAllowList(excluded, included);
    }

    private static Set<String> strings(JsonObject o, String key) {
        Set<String> out = new HashSet<>();
        if (o.has(key)) o.getAsJsonArray(key).forEach(e -> out.add(e.getAsString()));
        return out;
    }

    private static JsonObject json(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }
}
