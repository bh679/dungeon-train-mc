package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SoulCampfireHealEventsTest {

    @Test
    void scansOnceEveryTwoSecondsWhateverTickTheServerIsOn() {
        for (int start : new int[] {0, 7, 1_000_001}) {
            long scans = IntStream.range(start, start + 400).filter(SoulCampfireHealEvents::isScanTick).count();
            assertEquals(10, scans, "from tick " + start);
        }
    }
}
