package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where clouds are hidden, and which Distant Horizons object counts as clouds. No DH needed. */
final class BandCloudsTest {

    @Test
    @DisplayName("clouds stay in the open overworld and in the first half of a band's fade")
    void shownOutsideBands() {
        assertFalse(BandClouds.hides(0.0, 0.0));
        assertFalse(BandClouds.hides(BandClouds.HIDE_THRESHOLD, BandClouds.HIDE_THRESHOLD));
    }

    @Test
    @DisplayName("either band hides clouds once its sky has mostly faded in")
    void hiddenInEitherBand() {
        assertTrue(BandClouds.hides(0.51, 0.0));
        assertTrue(BandClouds.hides(0.0, 0.51));
        assertTrue(BandClouds.hides(1.0, 0.0));
        assertTrue(BandClouds.hides(0.0, 1.0));
    }

    @Test
    @DisplayName("only Distant Horizons' own clouds match")
    void onlyCloudsMatch() {
        assertTrue(BandClouds.isDistantHorizonsClouds("DistantHorizons", "Clouds"));
        assertFalse(BandClouds.isDistantHorizonsClouds("DistantHorizons", "Beacons"));
        assertFalse(BandClouds.isDistantHorizonsClouds("othermod", "Clouds"));
        assertFalse(BandClouds.isDistantHorizonsClouds(null, null));
    }
}
