package games.brennan.dungeontrain.cheat;

import com.blackgear.platform.core.util.config.neoforge.ForgeConfigBuilder;
import com.blackgear.vanillabackport.common.CommonConfig;
import games.brennan.dungeontrain.cheat.DtConfigIntegrity.Key;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tech.thatgravyboat.creeperoverhaul.common.config.SpawningConfig;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bundled mods' spawn settings. A wrong key is a check that never fires; a wrong default puts every
 * player in Free Play. So the list is compared with the mods' own specs, from the jars DT is built against.
 */
class ModSpawnConfigCheckTest {

    /** Every key listed for {@code file} exists in the mod's spec, with the default we expect. */
    private static void assertMatchesSpec(String file, ModConfigSpec spec) {
        List<Key> keys = ModSpawnConfigCheck.FILE_KEYS.stream().filter(k -> k.file().equals(file)).toList();
        assertFalse(keys.isEmpty(), file);
        for (Key key : keys) {
            Object entry = spec.getSpec().get(key.path());
            assertNotNull(entry, file + " has no setting called " + key.path());
            assertEquals(key.expected(), ((ModConfigSpec.ValueSpec) entry).getDefault(), file + " " + key.path());
        }
    }

    private static ModConfigSpec staticSpec(String className, String field) throws ReflectiveOperationException {
        return (ModConfigSpec) Class.forName(className).getField(field).get(null);
    }

    @Test
    @DisplayName("Luminous Monsters: every key and default matches the jar, and no spawn switch is missed")
    void luminousMatches() throws ReflectiveOperationException {
        ModConfigSpec spec = staticSpec(
            "net.mcreator.luminousmonsters.configuration.LuminousMonstersConfigConfiguration", "SPEC");
        assertMatchesSpec(ModSpawnConfigCheck.LUMINOUS_FILE, spec);
        com.electronwill.nightconfig.core.UnmodifiableConfig mobs = spec.getSpec().get("Mob Parameters");
        assertEquals(mobs.valueMap().size(), ModSpawnConfigCheck.FILE_KEYS.stream()
            .filter(k -> k.file().equals(ModSpawnConfigCheck.LUMINOUS_FILE)).count());
    }

    @Test
    @DisplayName("Deeper Darker: every key and default matches the jar")
    void deeperDarkerMatches() throws ReflectiveOperationException {
        assertMatchesSpec(ModSpawnConfigCheck.DEEPER_DARKER_FILE,
            staticSpec("com.kyanite.deeperdarker.DeeperDarkerConfig", "CONFIG_SPEC"));
    }

    @Test
    @DisplayName("Piglin Proliferation: every key and default matches the jar")
    void piglinProliferationMatches() throws ReflectiveOperationException {
        assertMatchesSpec(ModSpawnConfigCheck.PIGLIN_PROLIFERATION_FILE,
            staticSpec("tallestred.piglinproliferation.configuration.PPConfig", "COMMON_SPEC"));
    }

    @Test
    @DisplayName("VanillaBackport: every key and default matches the jar")
    void vanillaBackportMatches() {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        new CommonConfig(new ForgeConfigBuilder(builder));
        assertMatchesSpec(ModSpawnConfigCheck.VANILLA_BACKPORT_FILE, builder.build());
    }

    @Test
    @DisplayName("Creeper Overhaul: all its switches are covered and ship on")
    void creeperOverhaulMatches() {
        Map<String, Boolean> switches = ModSpawnConfigCheck.creeperOverhaulSwitches();
        assertEquals(Arrays.stream(SpawningConfig.class.getFields()).map(Field::getName).collect(Collectors.toSet()),
            switches.keySet());
        assertTrue(ModSpawnConfigCheck.creeperOverhaulDeviations(switches).isEmpty());
        assertEquals(List.of("creeperoverhaul: spawning.allowSpawning=false (expected true)"),
            ModSpawnConfigCheck.creeperOverhaulDeviations(Map.of("allowSpawning", false)));
    }

    @Test
    @DisplayName("Biomes O' Plenty: defaults and unknown values are clean, a changed weight is named")
    void biomesOPlentyWeights() {
        assertTrue(ModSpawnConfigCheck.biomesOPlentyDeviations(Map.of()).isEmpty());
        assertTrue(ModSpawnConfigCheck.biomesOPlentyDeviations(
            Map.of("nether.bop_nether_region_weight", 13)).isEmpty());
        assertEquals(List.of("biomesoplenty: nether.bop_nether_region_weight=50 (expected 13)"),
            ModSpawnConfigCheck.biomesOPlentyDeviations(Map.of("nether.bop_nether_region_weight", 50)));
    }

    @Test
    @DisplayName("A changed spawn setting is reported from the file; other settings in it are not")
    void readsFromFile(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(ModSpawnConfigCheck.VANILLA_BACKPORT_FILE),
            "[\"Mounts of Mayhem\"]\nzombie_nautilus_spawn_chance = 1.0\nhas_spears = false\nhas_nautilus = true\n");
        assertEquals(List.of("vanillabackport: Mounts of Mayhem.zombie_nautilus_spawn_chance=1.0 (expected 0.5)"),
            spawnDeviations(dir, null));
    }

    @Test
    @DisplayName("Each mod's own generated defaults, spelled as in the file, are clean")
    void generatedDefaultsAreClean(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(ModSpawnConfigCheck.PIGLIN_PROLIFERATION_FILE), """
            ["Vanilla Changes"]
            "Alchemist spawnrate weight in bastions" = 4
            "Chance of zombified piglins spawning with crossbows" = 0.5
            "Chance of zombified piglins spawning with regular piglin clothing" = 0.8999999761581421
            "Chance of zombified piglins spawning with brute clothing (including items)" = 0.014999999664723873
            "Chance of zombified piglins spawning with alchemist clothing (including items)" = 0.10000000149011612
            "Chance of zombified piglins spawning with traveler clothing " = 0.10000000149011612
            """);
        Files.writeString(dir.resolve(ModSpawnConfigCheck.DEEPER_DARKER_FILE),
            "fakeVaseChance = 0.16\nstalkerSpawnChance = 0.3125\n");
        assertTrue(spawnDeviations(dir, null).isEmpty());
    }

    @Test
    @DisplayName("A world's own copy of a SERVER config is the one judged")
    void worldCopyWins(@TempDir Path dir) throws Exception {
        Path config = Files.createDirectories(dir.resolve("config"));
        Path world = Files.createDirectories(dir.resolve("serverconfig"));
        Files.writeString(config.resolve(DtConfigIntegrity.SERVER_FILE), "[train]\nspeed = 2.0\n");
        Files.writeString(world.resolve(DtConfigIntegrity.SERVER_FILE), "[train]\nspeed = 5.0\n");
        assertTrue(DtConfigIntegrity.check(config).stream().noneMatch(d -> d.startsWith("train.speed")));
        assertTrue(DtConfigIntegrity.check(config, world).contains("train.speed=5.0 (expected 2.0)"));

        // And the other way round: a clean copy hides a changed shared file.
        Files.writeString(config.resolve(DtConfigIntegrity.SERVER_FILE), "[train]\nspeed = 5.0\n");
        Files.writeString(world.resolve(DtConfigIntegrity.SERVER_FILE), "[train]\nspeed = 2.0\n");
        assertTrue(DtConfigIntegrity.check(config, world).stream().noneMatch(d -> d.startsWith("train.speed")));
    }

    @Test
    @DisplayName("A COMMON config has no per-world copy, so one placed there is ignored")
    void commonFileIsNotOverridden(@TempDir Path dir) {
        assertEquals(dir.resolve(DtConfigIntegrity.COMMON_FILE),
            DtConfigIntegrity.fileInUse(dir, dir.resolve("serverconfig"), DtConfigIntegrity.COMMON_FILE));
    }

    private static List<String> spawnDeviations(Path config, Path world) {
        return DtConfigIntegrity.check(config, world).stream()
            .filter(d -> d.startsWith("vanillabackport: ") || d.startsWith("deeperdarker: ")
                || d.startsWith("piglinproliferation: ") || d.startsWith("luminous_monsters: "))
            .toList();
    }
}
