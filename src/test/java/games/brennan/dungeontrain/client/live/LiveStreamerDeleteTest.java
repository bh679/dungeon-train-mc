package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.client.ChatClickTokens;
import games.brennan.dungeontrain.client.live.LiveStreamerDelete.Marked;
import games.brennan.dungeontrain.client.live.LiveStreamerDelete.Outcome;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Source;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Live Eye holder's chat delete: who gets a cross, its click values, and what the relay's answer means. */
final class LiveStreamerDeleteTest {

    @AfterEach
    void tearDown() {
        LiveStreamerDelete.forget();
        ChatClickTokens.useClock(null);
    }

    private static List<String> clickValues(Component line) {
        List<String> out = new ArrayList<>();
        line.visit((style, text) -> {
            ClickEvent e = style.getClickEvent();
            if (e != null && !text.isEmpty()) out.add(e.getValue());
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        return out;
    }

    @Test
    @DisplayName("only the Live Eye holder on air, with a stream token and not in Kid mode, gets the cross")
    void holderOnly() {
        assertTrue(LiveStreamerDelete.holder(true, "tok", false));
        assertFalse(LiveStreamerDelete.holder(false, "tok", false), "not streaming: a TV viewer");
        assertFalse(LiveStreamerDelete.holder(true, null, false), "no token yet");
        assertFalse(LiveStreamerDelete.holder(true, "", false));
        assertFalse(LiveStreamerDelete.holder(true, "tok", true), "Kid mode");
    }

    @Test
    @DisplayName("only Kick and Twitch lines can be deleted")
    void kickAndTwitchOnly() {
        assertTrue(LiveStreamerDelete.deletable(Source.KICK));
        assertTrue(LiveStreamerDelete.deletable(Source.TWITCH));
        for (Source s : Source.values()) {
            if (s != Source.KICK && s != Source.TWITCH) assertFalse(LiveStreamerDelete.deletable(s), s.name());
        }
    }

    @Test
    @DisplayName("the cross asks first; the confirm's [Delete] and [Cancel] carry the seq and a fresh token")
    void confirmCarriesToken() {
        assertEquals(List.of("dungeontrain:live-streamer-delete/ask/7"), clickValues(LiveStreamerDelete.chipComponent(7)));
        Marked m = new Marked("spammer", Source.TWITCH, null);
        Component a = LiveStreamerDelete.confirmLine(42, m);
        Component b = LiveStreamerDelete.confirmLine(42, m);
        String goA = clickValues(a).stream().filter(v -> v.contains("/go/")).findFirst().orElseThrow();
        String goB = clickValues(b).stream().filter(v -> v.contains("/go/")).findFirst().orElseThrow();
        assertTrue(goA.matches("dungeontrain:live-streamer-delete/go/42/[A-Za-z0-9_-]{22}"), goA);
        assertFalse(goA.equals(goB), "each confirm mints its own token");
        assertTrue(clickValues(b).stream().anyMatch(v -> v.matches("dungeontrain:live-streamer-delete/cancel/42/[A-Za-z0-9_-]{22}")));
    }

    @Test
    @DisplayName("a [Delete] click without this client's confirm token sends nothing")
    void forgedGoSendsNothing() {
        AtomicLong now = new AtomicLong(1_000_000);
        ChatClickTokens.useClock(now::get);
        LiveStreamerDelete.markForTest(42, new Marked("spammer", Source.KICK, null));

        LiveStreamerDelete.go(42, "A".repeat(22));
        assertFalse(LiveStreamerDelete.sent(42), "no confirm was shown");

        LiveStreamerDelete.confirmLine(42, new Marked("spammer", Source.KICK, null));
        now.addAndGet(1_000);
        LiveStreamerDelete.go(42, "B".repeat(22));
        assertFalse(LiveStreamerDelete.sent(42), "a guessed token");
    }

    @Test
    @DisplayName("click args: ask has two segments, go and cancel three")
    void seqParsing() {
        assertEquals(42, LiveStreamerDelete.seqOf(List.of("ask", "42"), LiveStreamerDelete.ASK, 2));
        assertEquals(-1, LiveStreamerDelete.seqOf(List.of("go", "42"), LiveStreamerDelete.GO, 3));
        assertEquals(42, LiveStreamerDelete.seqOf(List.of("go", "42", "t"), LiveStreamerDelete.GO, 3));
        assertEquals(-1, LiveStreamerDelete.seqOf(List.of("go", "0", "t"), LiveStreamerDelete.GO, 3));
        assertEquals(-1, LiveStreamerDelete.seqOf(List.of("go", "x", "t"), LiveStreamerDelete.GO, 3));
    }

    @Test
    @DisplayName("the relay's answer: deleted, kept by the platform, already gone, not allowed, or failed")
    void outcomes() {
        assertEquals(Outcome.DONE, LiveStreamerDelete.outcome(200, null, "deleted"));
        assertEquals(Outcome.LOCAL, LiveStreamerDelete.outcome(200, null, "failed"));
        assertEquals(Outcome.GONE, LiveStreamerDelete.outcome(404, "no_line", null));
        assertEquals(Outcome.NOT_ALLOWED, LiveStreamerDelete.outcome(403, "not_deletable", null));
        assertEquals(Outcome.FAILED, LiveStreamerDelete.outcome(403, "forbidden", null));
        assertEquals(Outcome.FAILED, LiveStreamerDelete.outcome(404, null, null), "an older relay");
        assertEquals(Outcome.FAILED, LiveStreamerDelete.outcome(429, "rate_limited", null));
        assertEquals(Outcome.FAILED, LiveStreamerDelete.outcome(0, null, null));
        assertEquals(Outcome.FAILED, LiveStreamerDelete.outcome(409, "wrong_room", null), "read in the other room");
    }
}
