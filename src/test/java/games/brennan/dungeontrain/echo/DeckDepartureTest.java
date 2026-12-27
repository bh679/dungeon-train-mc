package games.brennan.dungeontrain.echo;

import games.brennan.dungeontrain.echo.DeckDeparture.Reading;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static games.brennan.dungeontrain.echo.DeckDeparture.NEVER_STRUCK;
import static games.brennan.dungeontrain.echo.DeckDeparture.Reading.OFF_DECK;
import static games.brennan.dungeontrain.echo.DeckDeparture.Reading.ON_DECK;
import static games.brennan.dungeontrain.echo.DeckDeparture.Reading.UNKNOWN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** When an echo counts as off the train, and when the player gets the blame for it. */
final class DeckDepartureTest {

    private static final long START = 1000L;

    /** The state and logged beats after feeding {@code readings}, one per 10 ticks from {@link #START}. */
    private record Run(DeckDeparture state, List<EchoEvent> beats) {}

    private static Run run(long struckTick, Reading... readings) {
        DeckDeparture state = DeckDeparture.start(true);
        List<EchoEvent> beats = new ArrayList<>();
        for (int i = 0; i < readings.length; i++) {
            DeckDeparture.Step step = state.scan(readings[i], START + i * 10L, struckTick);
            state = step.next();
            if (step.beat() != null) beats.add(step.beat());
        }
        return new Run(state, beats);
    }

    @Test
    @DisplayName("an echo nobody struck fell, it was not shoved")
    void neverStruck_fell() {
        assertEquals(List.of(EchoEvent.FELL_OFF_TRAIN),
                run(NEVER_STRUCK, OFF_DECK, OFF_DECK, OFF_DECK, OFF_DECK).beats());
    }

    @Test
    @DisplayName("struck just before leaving = shoved, logged once")
    void struckThenLeft_shoved() {
        assertEquals(List.of(EchoEvent.PUSHED_OFF_TRAIN),
                run(START - 5, OFF_DECK, OFF_DECK, OFF_DECK, OFF_DECK).beats());
    }

    @Test
    @DisplayName("a strike older than the window is a fall")
    void staleStrike_fell() {
        assertEquals(List.of(EchoEvent.FELL_OFF_TRAIN),
                run(START - DeckDeparture.SHOVE_WINDOW_TICKS - 1, OFF_DECK, OFF_DECK, OFF_DECK).beats());
    }

    @Test
    @DisplayName("a hit on an echo already over the side does not make its fall a shove")
    void struckAfterLeaving_fell() {
        DeckDeparture falling = DeckDeparture.start(true).scan(OFF_DECK, START, NEVER_STRUCK).next();
        falling = falling.scan(OFF_DECK, START + 10, START + 5).next();
        assertEquals(EchoEvent.FELL_OFF_TRAIN, falling.scan(OFF_DECK, START + 20, START + 15).beat());
    }

    @Test
    @DisplayName("a hop or a joint is not a departure, however often it happens")
    void hops_logNothing() {
        assertEquals(List.of(),
                run(START - 5, OFF_DECK, OFF_DECK, ON_DECK, OFF_DECK, OFF_DECK, ON_DECK).beats());
    }

    @Test
    @DisplayName("the carriage unloading under it is not a departure, and it ends as wandered off")
    void carriageUnloaded_logsNothing() {
        Run run = run(START - 5, ON_DECK, UNKNOWN, UNKNOWN, UNKNOWN, UNKNOWN);
        assertEquals(List.of(), run.beats());
        assertEquals(EndReason.WANDERED_OFF, run.state().unloadedEnding());
    }

    @Test
    @DisplayName("unloading off the train, or mid-fall, is left behind")
    void unloadedOffTrain_leftBehind() {
        assertEquals(EndReason.LEFT_BEHIND, DeckDeparture.start(false).unloadedEnding());
        assertEquals(EndReason.LEFT_BEHIND, run(NEVER_STRUCK, OFF_DECK).state().unloadedEnding());
        assertEquals(EndReason.LEFT_BEHIND,
                run(NEVER_STRUCK, OFF_DECK, OFF_DECK, OFF_DECK).state().unloadedEnding());
    }

    @Test
    @DisplayName("dying mid-fall logs the departure; dying mid-jump on the deck does not")
    void beatAtDeath() {
        DeckDeparture shoved = run(START - 5, OFF_DECK).state();
        assertEquals(EchoEvent.PUSHED_OFF_TRAIN, shoved.beatAtDeath(true));
        assertEquals(EchoEvent.FELL_OFF_TRAIN, run(NEVER_STRUCK, OFF_DECK).state().beatAtDeath(true));
        assertNull(shoved.beatAtDeath(false));
        assertNull(DeckDeparture.start(true).beatAtDeath(true));
        assertNull(DeckDeparture.start(false).beatAtDeath(true));
    }
}
