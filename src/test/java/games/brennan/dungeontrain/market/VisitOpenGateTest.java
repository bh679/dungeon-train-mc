package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VisitOpenGateTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    @AfterEach
    void reset() {
        VisitOpenGate.clear();
    }

    @Test
    void clickingATraderOverAndOverOpensOneVisitPerGap() {
        assertTrue(VisitOpenGate.tryOpen(A, 100));
        for (long t = 101; t < 100 + VisitOpenGate.GAP_TICKS; t++) assertFalse(VisitOpenGate.tryOpen(A, t), "tick " + t);
        assertTrue(VisitOpenGate.tryOpen(B, 101), "per player");
        assertTrue(VisitOpenGate.tryOpen(A, 100 + VisitOpenGate.GAP_TICKS));
    }

    @Test
    void forgottenAtLogoutAndAfterAClockReset() {
        assertTrue(VisitOpenGate.tryOpen(A, 5000));
        assertTrue(VisitOpenGate.tryOpen(A, 10), "tick counter went back (new server): not stuck");
        VisitOpenGate.forget(A);
        assertTrue(VisitOpenGate.tryOpen(A, 11));
    }
}
