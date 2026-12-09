package games.brennan.dungeontrain.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PauseEvidenceTest {

    private long gc;
    private final PauseEvidence evidence = new PauseEvidence(() -> gc);

    @Test
    @DisplayName("a sleep that ran on time is not late; an early wake is not negative")
    void lateMs() {
        assertEquals(0, PauseEvidence.lateMs(250, 250));
        assertEquals(0, PauseEvidence.lateMs(240, 250));
        assertEquals(2750, PauseEvidence.lateMs(3000, 250));
    }

    @Test
    @DisplayName("a real stall: the watchdog keeps waking on time")
    void realStall() {
        evidence.onWake(251, 250);
        evidence.startEpisode();
        for (int i = 0; i < 8; i++) evidence.onWake(252, 250);
        assertEquals(" watchdogLateMs=2 gcMs=0", evidence.suffix());
    }

    @Test
    @DisplayName("a process pause inside a stall shows as lateness, with the collector's share")
    void pauseInsideStall() {
        evidence.onWake(250, 250);
        evidence.startEpisode();
        evidence.onWake(250, 250);
        gc = 1800;
        assertEquals(1900, evidence.onWake(2150, 250));
        assertEquals(1800, evidence.lastWakeGcMs());
        evidence.onWake(250, 250);
        assertEquals(1900, evidence.maxLateMs());
        assertEquals(1800, evidence.gcMs());
        assertEquals(0, evidence.lastWakeGcMs());
    }

    @Test
    @DisplayName("the sleep that opens a stretch stays in it; older ones do not")
    void episodeKeepsItsOpeningSleep() {
        gc = 100;
        evidence.onWake(5250, 250); // an old pause, before the stretch
        evidence.startEpisode();
        gc = 700;
        evidence.onWake(900, 250);  // the watched thread's new tick began inside this sleep
        evidence.startEpisode();
        assertEquals(650, evidence.maxLateMs());
        assertEquals(600, evidence.gcMs());
    }
}
