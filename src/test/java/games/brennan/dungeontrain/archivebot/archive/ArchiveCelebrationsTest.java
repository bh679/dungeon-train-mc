package games.brennan.dungeontrain.archivebot.archive;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArchiveCelebrationsTest {

    private final UUID player = UUID.randomUUID();

    @Test
    void unlockWhileClosedIsShownOnceOnNextOpen() {
        ArchiveCelebrations c = new ArchiveCelebrations();
        c.remember(player, "my_stats");
        assertEquals("my_stats", c.take(player, ""));
        assertEquals("", c.take(player, ""));
    }

    @Test
    void nothingRememberedShowsNothing() {
        assertEquals("", new ArchiveCelebrations().take(player, ""));
    }

    @Test
    void emptyUnlockIsNotRemembered() {
        ArchiveCelebrations c = new ArchiveCelebrations();
        c.remember(player, "life_stats");
        c.remember(player, "");
        assertEquals("life_stats", c.take(player, ""));
    }

    @Test
    void anUnlockHappeningNowWinsAndClearsTheOldOne() {
        ArchiveCelebrations c = new ArchiveCelebrations();
        c.remember(player, "life_stats");
        assertEquals("leaderboards", c.take(player, "leaderboards"));
        assertEquals("", c.take(player, ""));
    }

    @Test
    void aResetForgetsTheUnlock() {
        ArchiveCelebrations c = new ArchiveCelebrations();
        c.remember(player, "life_stats");
        c.forget(player);
        assertEquals("", c.take(player, ""));
    }

    @Test
    void playersAreKeptApart() {
        ArchiveCelebrations c = new ArchiveCelebrations();
        UUID other = UUID.randomUUID();
        c.remember(player, "my_books");
        assertEquals("", c.take(other, ""));
        assertEquals("my_books", c.take(player, ""));
    }
}
