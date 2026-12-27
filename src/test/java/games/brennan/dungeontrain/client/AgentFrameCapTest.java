package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.client.AgentFrameCap.decide;
import static games.brennan.dungeontrain.client.AgentFrameCap.parse;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Pure-logic coverage for {@link AgentFrameCap}: the frame cap on dev clients an agent opened. */
final class AgentFrameCapTest {

    private static final int CAP = 10;
    private static final int IDLE_LIMIT = 30;
    private static final boolean WATCHED = true;
    private static final boolean UNWATCHED = false;
    private static final boolean NEEDS_FRAMES = true;
    private static final boolean NOTHING_NEEDS_FRAMES = false;
    private static final int NO_FILM = 0;

    @Test
    @DisplayName("launch value: a number in range is the cap, anything else is none")
    void parsesLaunchValue() {
        assertEquals(10, parse("10"));
        assertEquals(10, parse(" 10 "));
        assertEquals(AgentFrameCap.MIN_FPS, parse(Integer.toString(AgentFrameCap.MIN_FPS)));
        assertEquals(AgentFrameCap.MAX_FPS, parse(Integer.toString(AgentFrameCap.MAX_FPS)));
        assertEquals(0, parse(null));
        assertEquals(0, parse(""));
        assertEquals(0, parse("false"));
        assertEquals(0, parse("true"));
        assertEquals(0, parse("0"));
        assertEquals(0, parse("1"));
        assertEquals(0, parse("-5"));
        assertEquals(0, parse("260"));
        assertEquals(0, parse("10.5"));
    }

    @Test
    @DisplayName("in use = focused window and input in the last minute")
    void watchedNeedsFocusAndRecentInput() {
        long last = 1_000L;
        assertEquals(true, AgentFrameCap.watched(true, last + AgentFrameCap.WATCHED_NS - 1, last));
        assertEquals(false, AgentFrameCap.watched(true, last + AgentFrameCap.WATCHED_NS, last));
        assertEquals(false, AgentFrameCap.watched(false, last + 1, last));
    }

    @Test
    @DisplayName("no cap asked for: the limit is left alone")
    void noCap_passesThrough() {
        assertEquals(IDLE_LIMIT, decide(0, UNWATCHED, NOTHING_NEEDS_FRAMES, NO_FILM, IDLE_LIMIT));
    }

    @Test
    @DisplayName("nobody using it: capped")
    void unwatched_capped() {
        assertEquals(CAP, decide(CAP, UNWATCHED, NOTHING_NEEDS_FRAMES, NO_FILM, IDLE_LIMIT));
    }

    @Test
    @DisplayName("someone using it: no cap")
    void watched_passesThrough() {
        assertEquals(120, decide(CAP, WATCHED, NOTHING_NEEDS_FRAMES, NO_FILM, 120));
    }

    @Test
    @DisplayName("VR or the cinematic camera: no cap")
    void needsFrames_passesThrough() {
        assertEquals(IDLE_LIMIT, decide(CAP, UNWATCHED, NEEDS_FRAMES, NO_FILM, IDLE_LIMIT));
    }

    @Test
    @DisplayName("filming keeps the frame rate the film is encoded at")
    void filming_keepsFilmRate() {
        assertEquals(20, decide(CAP, UNWATCHED, NOTHING_NEEDS_FRAMES, 20, IDLE_LIMIT));
        assertEquals(IDLE_LIMIT, decide(CAP, UNWATCHED, NOTHING_NEEDS_FRAMES, 30, IDLE_LIMIT));
        // A film slower than the cap does not lower it further.
        assertEquals(CAP, decide(CAP, UNWATCHED, NOTHING_NEEDS_FRAMES, 5, IDLE_LIMIT));
    }

    @Test
    @DisplayName("never raises a limit that is already lower")
    void neverRaises() {
        assertEquals(5, decide(CAP, UNWATCHED, NOTHING_NEEDS_FRAMES, NO_FILM, 5));
        assertEquals(5, decide(CAP, UNWATCHED, NOTHING_NEEDS_FRAMES, 30, 5));
    }
}
