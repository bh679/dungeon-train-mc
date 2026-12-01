package games.brennan.dungeontrain.trader.broker;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;

/** A player the gate turns away gets no screen, even once an opener is registered. */
class ConsignmentScreensGateTest {

    @Test
    void gateRefusesBeforeTheOpenerRuns() {
        AtomicBoolean opened = new AtomicBoolean();
        ConsignmentScreens.setOpener((player, broker) -> opened.set(true));
        ConsignmentScreens.setGate(player -> false);
        try {
            assertFalse(ConsignmentScreens.open(null, null));
            assertFalse(opened.get());
        } finally {
            ConsignmentScreens.setGate(player -> true);
        }
    }
}
