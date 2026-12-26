package games.brennan.dungeontrain.client.loadingnews;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class LoadingTextClockTest {

    @Test
    @DisplayName("Text time runs at the chosen speed from the start of loading")
    void steadySpeed_scalesTime() {
        assertEquals(4000, new LoadingTextClock().at(4000, 100));
        assertEquals(2000, new LoadingTextClock().at(4000, 50));
        assertEquals(12000, new LoadingTextClock().at(4000, 300));
    }

    @Test
    @DisplayName("A new speed carries on from the point reached, without a jump")
    void change_keepsThePlace() {
        LoadingTextClock clock = new LoadingTextClock();
        assertEquals(1000, clock.at(1000, 100));
        assertEquals(1000, clock.at(1000, 300));
        assertEquals(1000, clock.at(1000, 300));
        assertEquals(1300, clock.at(1100, 300));
        assertEquals(1300, clock.at(1100, 50));
        assertEquals(1350, clock.at(1200, 50));
    }

    @Test
    @DisplayName("Changing the speed never turns the page or loses the share of a line already read")
    void change_keepsLineAndShareRead() {
        ChangelogTimeline lines = new ChangelogTimeline(new long[] {3000, 4000, 5000}, false);
        LoadingTextClock clock = new LoadingTextClock();
        long before = clock.at(5000, 100); // half way through the second line
        assertEquals(1, lines.indexAt(before));
        long after = clock.at(5000, 200);
        assertEquals(before, after);
        assertEquals(1, lines.indexAt(clock.at(5999, 200)), "the 2 s left now take 1 s");
        assertEquals(2, lines.indexAt(clock.at(6000, 200)));
    }

    @Test
    @DisplayName("The wait at the end follows a speed chosen while waiting")
    void endWait_followsNewSpeed() {
        LoadingTextClock clock = new LoadingTextClock();
        ChangelogPlayer player = new ChangelogPlayer(new ChangelogTimeline(new long[] {6000, 6000}, true), true);
        long holdUntil = player.endOfPage(clock.at(3000, 100));
        assertEquals(6000, holdUntil);
        clock.at(3000, 300);
        assertEquals(holdUntil, clock.at(4000, 300), "3 s of text left passes in 1 s");
    }

    @Test
    @DisplayName("The next login starts from zero, whatever the last one did")
    void clear_startsAgain() {
        LoadingTextClock clock = new LoadingTextClock();
        clock.at(5000, 100);
        clock.at(5000, 300);
        clock.clear();
        assertEquals(0, clock.at(0, 50));
        assertEquals(500, clock.at(1000, 50));
    }
}
