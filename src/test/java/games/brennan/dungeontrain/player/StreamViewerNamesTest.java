package games.brennan.dungeontrain.player;

import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatLine;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Source;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Via;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which chatters count as viewers, and that a mob takes each name once a stream. */
class StreamViewerNamesTest {

    private static ChatLine line(long seq, String author, Source source) {
        return new ChatLine(seq, 1L, author, null, "hi", source);
    }

    private static ChatLine other(String author, String sourceId) {
        return new ChatLine(1, 1L, author, null, "hi", Source.OTHER, null, null, null, null, null, null, null, null, null, sourceId, null, false);
    }

    private static StreamViewerNames with(ChatLine... lines) {
        StreamViewerNames names = new StreamViewerNames("Streamer");
        names.accept(List.of(lines), List.of());
        return names;
    }

    @Test
    void chattersFromEveryPlatformCount() {
        long seq = 0;
        StreamViewerNames names = new StreamViewerNames("Streamer");
        for (Source source : Source.values()) {
            if (source != Source.OTHER) names.accept(List.of(line(++seq, "On" + source, source)), List.of());
        }
        assertEquals(Source.values().length - 1, names.names().size());
        assertTrue(StreamViewerNames.isPerson(other("Bo", "bluesky")), "a platform newer than this build");
    }

    @Test
    void noticesAndTheStreamerDoNot() {
        for (String notice : List.of("admin", "system", "info", "poll", "other")) {
            assertFalse(StreamViewerNames.isPerson(other("Dungeon Train", notice)), notice);
        }
        assertFalse(StreamViewerNames.isPerson(other("Bo", null)));
        assertFalse(StreamViewerNames.isPerson(new ChatLine(1, 1L, "Bo", null, "hi", Source.GAME, null, Via.EYE)));
        assertTrue(with(line(1, "streamer", Source.TWITCH)).names().isEmpty(), "the streamer on their own Twitch");
    }

    @Test
    void oneNameIsOneViewer() {
        assertEquals(List.of("Alice"), with(line(1, "Alice", Source.TWITCH), line(2, "ALICE", Source.KICK)).names());
    }

    @Test
    void eachViewerNamesOneMobAStreamButStaysForItems() {
        StreamViewerNames names = with(line(1, "Alice", Source.TWITCH), line(2, "Bob", Source.KICK));
        assertEquals(Optional.of("Alice"), names.takeForMob());
        assertEquals(Optional.of("Bob"), names.takeForMob());
        assertFalse(names.hasNameForMob());
        names.accept(List.of(line(3, "alice", Source.YOUTUBE)), List.of());
        assertEquals(Optional.empty(), names.takeForMob());
        assertEquals(List.of("Alice", "Bob"), names.names());
    }

    @Test
    void aDeletedLineTakesItsAuthorOutForTheStream() {
        StreamViewerNames names = with(line(1, "Alice", Source.TWITCH), line(2, "Bob", Source.KICK));
        assertTrue(names.accept(List.of(), List.of(1L)));
        assertFalse(names.accept(List.of(line(3, "Alice", Source.TWITCH)), List.of()));
        assertEquals(List.of("Bob"), names.names());
    }

    @Test
    void namesTheFilterWouldChangeAreNeverUsed() {
        assertEquals(Optional.of("Alice_99"), StreamViewerNames.usableName(" Alice_99 "));
        for (String bad : new String[] {null, " ", "Someone", "Johnny", "dinnerbone", "Grumm", "fuck", "www.example.com"}) {
            assertEquals(Optional.empty(), StreamViewerNames.usableName(bad), String.valueOf(bad));
        }
        assertEquals("Ab", StreamViewerNames.usableName("A\u00a7b").orElse("").replace("\u00a7", ""));
        assertTrue(StreamViewerNames.usableName("x".repeat(80)).orElse("").length() <= StreamViewerNames.MAX_NAME_LEN);
    }

    @Test
    void theListIsCapped() {
        StreamViewerNames names = new StreamViewerNames("Streamer");
        for (int i = 0; i < StreamViewerNames.MAX_VIEWERS + 5; i++) names.accept(List.of(line(i, "Bo" + i + "z", Source.WEB)), List.of());
        assertEquals(StreamViewerNames.MAX_VIEWERS, names.names().size());
    }
}
