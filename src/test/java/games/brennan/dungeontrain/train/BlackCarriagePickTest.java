package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.portal.PortalCarriageSelection.Rate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The carriage pick takes its portal groups from the caller, so black carriages need no server to test. */
final class BlackCarriagePickTest {

    private static final long SEED = 0x5EEDL;
    private static final int GROUP_SIZE = 3;
    private static final int RANGE = 3000;
    private static final int GATE = 20;
    private static final CarriageGenerationConfig CFG =
        new CarriageGenerationConfig(CarriageGenerationMode.RANDOM, GROUP_SIZE, SEED);

    @BeforeEach
    void registerBlack() {
        clear();
        CarriageVariantRegistry.register(
            (CarriageVariant.Custom) CarriageVariant.custom(BlackCarriagePlan.VARIANT_ID));
        CarriageContentsRegistry.register(
            (CarriageContents.Custom) CarriageContents.custom(BlackCarriagePlan.CONTENTS_ID));
    }

    @AfterEach
    void clear() {
        CarriageVariantRegistry.clear();
        CarriageContentsRegistry.clear();
    }

    private static LongPredicate lottery() {
        return PortalCarriageSelection.portalGroups(GROUP_SIZE, Rate.lottery(8), SEED, GATE);
    }

    private static List<String> picks(LongPredicate portalGroups) {
        List<String> out = new ArrayList<>();
        for (int i = -RANGE; i < RANGE; i++) {
            out.add(CarriagePlacer.variantForIndex(i, CFG, CarriageWeights.EMPTY, null, portalGroups).id());
        }
        return out;
    }

    private static List<Integer> blackIndices(LongPredicate portalGroups) {
        List<String> picks = picks(portalGroups);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < picks.size(); i++) {
            if (BlackCarriagePlan.VARIANT_ID.equals(picks.get(i))) out.add(i - RANGE);
        }
        return out;
    }

    @Test
    @DisplayName("same seed, index and portal groups: same carriages")
    void sameInputs_samePick() {
        assertEquals(picks(lottery()), picks(lottery()));
    }

    @Test
    @DisplayName("the pick's black carriages are BlackCarriagePlan's for the supplied portal groups")
    void blackFollowsSuppliedPortals() {
        LongPredicate portals = lottery();
        List<Integer> planned = new ArrayList<>();
        for (int i = -RANGE; i < RANGE; i++) {
            if (BlackCarriagePlan.isBlack(SEED, i, GROUP_SIZE, portals)) planned.add(i);
        }
        List<Integer> black = blackIndices(portals);
        assertFalse(black.isEmpty());
        assertEquals(planned, black);
        for (int i : black) {
            assertFalse(portals.test(Math.floorDiv(i, GROUP_SIZE)), "black in a portal group at " + i);
        }
    }

    @Test
    @DisplayName("portal groups move black carriages; without any, the short overload gives the same pick")
    void portalsMatter() {
        assertNotEquals(blackIndices(g -> false), blackIndices(lottery()));
        List<String> plain = new ArrayList<>();
        for (int i = -RANGE; i < RANGE; i++) {
            plain.add(CarriagePlacer.variantForIndex(i, CFG, CarriageWeights.EMPTY).id());
        }
        assertEquals(picks(g -> false), plain);
    }

    @Test
    @DisplayName("portalGroups agrees with isPortalGroup for every rate, both sides of the origin")
    void portalGroups_matchesIsPortalGroup() {
        for (Rate rate : List.of(Rate.OFF, Rate.lottery(8), Rate.periodic(5))) {
            LongPredicate portals = PortalCarriageSelection.portalGroups(GROUP_SIZE, rate, SEED, GATE);
            int hits = 0;
            for (int i = -RANGE; i < RANGE; i++) {
                boolean expected = PortalCarriageSelection.isPortalGroup(i, GROUP_SIZE, rate, SEED, GATE);
                assertEquals(expected, portals.test(Math.floorDiv(i, GROUP_SIZE)), rate + " at " + i);
                if (expected) hits++;
            }
            assertTrue(rate.isOff() ? hits == 0 : hits > 0, rate + " hits " + hits);
        }
    }
}
