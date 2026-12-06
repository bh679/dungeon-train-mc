package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.building.BuildingCategory;
import games.brennan.dungeontrain.building.BuildingCategorySettings;
import games.brennan.dungeontrain.building.BuildingDensity;
import games.brennan.dungeontrain.worldgen.legacy.LegacyBandKind;
import games.brennan.dungeontrain.worldgen.legacy.LegacyBands;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The building-category band gate ({@link LostCityStructures#bandAt}) against the rule it replaced. */
final class BuildingBandGateTest {

    private static final long SEED = 1450L;
    private static final WorldGenCycle C = LostCityStructuresTest.C;
    private static final CycleLayout LAYOUT = LostCityStructuresTest.LAYOUT;
    private static final BuildingCategorySettings DEFAULTS = BuildingCategorySettings.defaults();

    /** The chunk rule exactly as it stood before categories (LostCityStructures, v0.2235.0). */
    private static boolean oldRule(long seed, WorldGenCycle cycle, int chunkX, int chunkZ) {
        double density = LostCityStructures.density(cycle, chunkX);
        if (density <= 0.0D) return false;
        boolean wwoo = cycle.overworldStyleAt(chunkX << 4) == CycleLayout.Style.WWOO;
        if (!wwoo && LegacyBands.kindOfChunk(seed, cycle, chunkX, chunkZ) != LegacyBandKind.LOST_CITY) return false;
        return LostCityStructures.hash01(seed, chunkX, chunkZ) < density;
    }

    private static int cx(long u) {
        return LostCityStructuresTest.x(u, 0) >> 4;
    }

    @Test
    @DisplayName("default settings keep exactly the starts the old rule kept, across a whole lap of the cycle")
    void defaultsAreTheOldRule() {
        int from = cx(0L);
        int to = cx(LAYOUT.period());
        int kept = 0;
        for (int x = from; x < to; x++) {
            for (int z = -6; z < 6; z++) {
                boolean old = oldRule(SEED, C, x, z);
                TrainPhase band = LostCityStructures.bandAt(SEED, C, x, z, DEFAULTS);
                assertEquals(old, band != null, "x=" + x + " z=" + z);
                if (band != null) {
                    kept++;
                    assertTrue(band == TrainPhase.LOST_CITY || band == TrainPhase.OVERWORLD, band + " at x=" + x);
                }
            }
        }
        assertTrue(kept > 1000, "the sweep reached the city: " + kept);
    }

    @Test
    @DisplayName("Sprinkle is the WWOO foretaste and City the Lost City's full rate")
    void stepsMatchTheOldRates() {
        assertEquals(LostCityStructures.WWOO_STRETCH_DENSITY, BuildingDensity.SPRINKLE.share());
        assertEquals(1.0D, BuildingDensity.CITY.share());
        assertEquals(BuildingDensity.CITY, DEFAULTS.densityOf(TrainPhase.LOST_CITY));
        assertEquals(BuildingDensity.SPRINKLE, DEFAULTS.densityOf(TrainPhase.OVERWORLD));
    }

    @Test
    @DisplayName("no category in a band: nothing starts there")
    void unusedBandIsEmpty() {
        BuildingCategorySettings noLostCity = DEFAULTS
            .with(DEFAULTS.find("buildings").orElseThrow().withBand(TrainPhase.LOST_CITY, false))
            .with(DEFAULTS.find("lost_city").orElseThrow().withBand(TrainPhase.LOST_CITY, false));
        int core = cx(LostCityStructuresTest.coreStart() + 2500L);
        for (int z = -100; z < 100; z++) assertNull(LostCityStructures.bandAt(SEED, C, core, z, noLostCity));
        // a category of its own brings it back
        BuildingCategorySettings ruins = noLostCity.with(new BuildingCategory("ruins", "Ruins", TrainPhase.LOST_CITY.bit()));
        int kept = 0;
        for (int z = -100; z < 100; z++) if (LostCityStructures.bandAt(SEED, C, core, z, ruins) != null) kept++;
        assertEquals(200, kept);
    }

    @Test
    @DisplayName("the Lost City's step scales its fade-in")
    void lostCityStepScales() {
        BuildingCategorySettings town = DEFAULTS.withDensity(TrainPhase.LOST_CITY, BuildingDensity.TOWN);
        int core = cx(LostCityStructuresTest.coreStart() + 2500L);
        assertEquals(0.6D, LostCityStructures.density(C, core, TrainPhase.LOST_CITY, town), 1e-9);
        int kept = 0;
        for (int z = -500; z < 500; z++) if (LostCityStructures.bandAt(SEED, C, core, z, town) != null) kept++;
        assertTrue(kept > 540 && kept < 660, "about 60% kept: " + kept);
    }

    @Test
    @DisplayName("Amplified, once a category uses it, keeps its step clear of its edges")
    void amplifiedOptIn() {
        int ampSlot = LAYOUT.legacySlotOf(LegacyBandKind.AMPLIFIED);
        assertTrue(ampSlot >= 0);
        BuildingCategorySettings amp = DEFAULTS
            .with(new BuildingCategory("towers", "Towers", TrainPhase.AMPLIFIED.bit()))
            .withDensity(TrainPhase.AMPLIFIED, BuildingDensity.VILLAGE);
        int inCore = 0;
        int nearEdge = 0;
        int total = 0;
        int from = cx(LAYOUT.start(ampSlot));
        int to = cx(LAYOUT.start(ampSlot) + LAYOUT.length(ampSlot));
        for (int x = from; x < to; x++) {
            for (int z = -4; z < 4; z++) {
                TrainPhase band = LostCityStructures.bandAt(SEED, C, x, z, amp);
                if (band != TrainPhase.AMPLIFIED) continue;
                assertTrue(C.isInLegacyBand(LegacyBandKind.AMPLIFIED, (x << 4) - LostCityStructures.EXIT_MARGIN_BLOCKS));
                assertTrue(C.isInLegacyBand(LegacyBandKind.AMPLIFIED, (x << 4) + 15 + LostCityStructures.EXIT_MARGIN_BLOCKS));
                inCore++;
            }
            for (int z = -4; z < 4; z++) {
                if (C.isInLegacyBand(LegacyBandKind.AMPLIFIED, x << 4)
                        && BuildingBand.clearInLegacy(C, LegacyBandKind.AMPLIFIED, x << 4)) total++;
                else if (LostCityStructures.bandAt(SEED, C, x, z, amp) == TrainPhase.AMPLIFIED) nearEdge++;
            }
        }
        assertEquals(0, nearEdge);
        assertTrue(total > 0, "Amplified has a core in the default order");
        double share = (double) inCore / total;
        assertTrue(share > 0.18 && share < 0.32, "about 25% kept: " + share);
        // and nothing there with the defaults
        for (int z = -4; z < 4; z++) assertNull(LostCityStructures.bandAt(SEED, C, (from + to) / 2, z, DEFAULTS));
    }
}
