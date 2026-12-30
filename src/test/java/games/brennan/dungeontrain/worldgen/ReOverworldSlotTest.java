package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.worldgen.legacy.LegacyBandKind;
import games.brennan.dungeontrain.worldgen.legacy.LegacySpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link WorldGenCycle#isInOverworldSlot}: the part of the "Re-Over-World" gate that keeps it on overworld.
 * The End-only zone test reads the Nether passes, both ends of an End slot and the mix zone as overworld, so
 * on a later cycle the advancement landed there (the last blocks of the End, right before the spheres).
 */
final class ReOverworldSlotTest {

    private static final long START = 10_000L;
    private static final CycleLayout.Fades FADES =
            new CycleLayout.Fades(232, 0, 300, 120, 500, 600, 600, 10_000, 1500, 1500, 1500, 480);

    private static LegacySpan[] eraDefaults() {
        List<LegacySpan> out = new ArrayList<>();
        for (LegacyBandKind k : LegacyBandKind.values()) out.add(new LegacySpan(k, 3000, 480, 6000));
        return out.toArray(new LegacySpan[0]);
    }

    private static WorldGenCycle cycle(CycleLayout layout) {
        return new WorldGenCycle(START, 10_000, 40, new int[] {1, 2, 4, 8, 15}, 32, 0, 300, 5000,
                120, 500, 5000, 600, 5000, 600, 10_000, 8000, 1500, 5000, 0.3, 0.4, 12_000, 1500, 5000, 8000, 1500, 10_000, 0.08,
                eraDefaults(), layout, 0);
    }

    private static CycleLayout shipped() {
        List<String> warnings = new ArrayList<>();
        CycleLayout layout = CycleLayout.parse(CycleLayout.DEFAULT_ORDER, FADES, eraDefaults(), t -> true, warnings::add);
        assertTrue(warnings.isEmpty(), warnings.toString());
        return layout;
    }

    /** World X of base coordinate {@code u} on doubling run {@code run}. */
    private static int worldX(CycleLayout layout, int run, long u) {
        return (int) (START + CycleLayout.runStart(run, layout.period()) + (u << run));
    }

    @Test
    @DisplayName("shipped order, cycles 2 and 3: only overworld slots count, never the End's last blocks before the spheres")
    void onlyOverworldSlotsCount() {
        CycleLayout layout = shipped();
        WorldGenCycle c = cycle(layout);
        for (int run = 1; run <= 2; run++) {
            for (int i = 0; i < layout.count(); i++) {
                boolean overworld = layout.slot(i).type() == CycleLayout.Type.OVERWORLD;
                long first = layout.start(i);
                long last = first + layout.length(i) - 1L;
                for (long u : new long[] {first, (first + last) / 2L, last}) {
                    int x = worldX(layout, run, u);
                    assertEquals(run, c.cycleIndex(x), "run of slot " + i);
                    assertEquals(overworld, c.isInOverworldSlot(x),
                            "slot " + i + " (" + layout.slot(i).type() + ") at base " + u + ", run " + run);
                }
            }
        }
    }

    @Test
    @DisplayName("the column right before the spheres is the End slot's, not overworld; the cycle's first column is")
    void endTailBeforeSpheres() {
        CycleLayout layout = shipped();
        WorldGenCycle c = cycle(layout);
        int spheres = -1;
        for (int i = 0; i < layout.count(); i++) {
            if (layout.slot(i).type() == CycleLayout.Type.SPHERES) spheres = i;
        }
        assertTrue(spheres > 0, "the shipped order has a spheres slot");
        assertEquals(CycleLayout.Type.END, layout.slot(spheres - 1).type(), "the End runs straight into the spheres");
        assertFalse(c.isInOverworldSlot(worldX(layout, 2, layout.start(spheres) - 1L)));
        assertFalse(c.isInOverworldSlot(worldX(layout, 2, layout.start(spheres))));
        assertTrue(c.isInOverworldSlot(worldX(layout, 1, 0L)));
    }

    @Test
    @DisplayName("classic order has no slots: always true, so its gate is unchanged")
    void classicIsUnchanged() {
        WorldGenCycle classic = cycle(null);
        assertTrue(classic.isInOverworldSlot((int) START + 1));
        assertTrue(classic.isInOverworldSlot((int) START + 50_000));
    }
}
