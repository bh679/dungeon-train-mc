package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Each case is a strip of ticks: W forward, B both keys, S sprinting on forward alone, R both keys and sprinting, . nothing. */
class TrainSprintStartTest {

    private static TrainSprintStart.Keys keys(char c, boolean canSprint) {
        return switch (c) {
            case 'W' -> new TrainSprintStart.Keys(true, false, false, canSprint);
            case 'B' -> new TrainSprintStart.Keys(true, true, false, canSprint);
            case 'S' -> new TrainSprintStart.Keys(true, false, true, canSprint);
            case 'R' -> new TrainSprintStart.Keys(true, true, true, canSprint);
            case 'C' -> new TrainSprintStart.Keys(false, true, false, canSprint);
            default -> new TrainSprintStart.Keys(false, false, false, canSprint);
        };
    }

    /** The same strip with an x on each tick a new sprint began. */
    private static String starts(String ticks, boolean canSprint) {
        StringBuilder out = new StringBuilder();
        TrainSprintStart state = TrainSprintStart.NONE;
        for (char c : ticks.toCharArray()) {
            state = state.next(keys(c, canSprint));
            out.append(state.began() ? 'x' : '-');
        }
        return out.toString();
    }

    private static String starts(String ticks) {
        return starts(ticks, true);
    }

    @Test
    void bothKeysStartOneSprintHoweverLongTheyAreHeld() {
        assertEquals("--x---------------", starts("..BBBBBBBBBBBBBBBB"));
    }

    @Test
    void theSprintKeyPressedWhileWalkingIntoTheBlockStarts() {
        assertEquals("------x--", starts("WWWWWWBBB"));
    }

    @Test
    void forwardPressedWithSprintToggledOnStarts() {
        assertEquals("---x--", starts("CCCBBB"));
    }

    @Test
    void aQuickSecondTryStartsAgain() {
        assertEquals("x---x--", starts("BBB.BBB"));
        assertEquals("x---x--", starts("BBBWBBB"), "sprint key let go and pressed again");
    }

    @Test
    void doubleTapStartsWithoutTheSprintEverShowing() {
        assertEquals("---x---", starts("W..WWWW"));
    }

    @Test
    void tapsTooFarApartAreNotADoubleTap() {
        assertEquals("------x", starts("W.....W"));
        assertEquals("--------", starts("W......W"));
    }

    @Test
    void walkingInDoesNothing() {
        assertEquals("----------", starts("..WWWWWWWW"));
    }

    @Test
    void aRunThatHitsTheBlockWithItsKeysHeldIsNotNew() {
        assertEquals("x--------------", starts("BRRRRRRBBBBBBBB"));
        assertEquals("--x---------------", starts("W.WSSSSWWWWWWWWWWW"));
    }

    @Test
    void theSprintKeyPressedDuringASprintIsNotNew() {
        assertEquals("--x-----", starts("W.WSSRRR"));
    }

    @Test
    void aSprintThatComesBackByItselfNeedsARest() {
        assertEquals("--x--------", starts("W.WSSWWWSSS"));
        assertEquals("--x-------------x", starts("W.WSSWWWWWWWWWWWS"));
    }

    @Test
    void tooHungryToSprintDoesNothing() {
        assertEquals("-----", starts("..BBB", false));
        assertEquals("----", starts("W.WW", false));
    }
}
