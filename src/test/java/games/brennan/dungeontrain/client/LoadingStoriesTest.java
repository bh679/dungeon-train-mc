package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoadingStoriesTest {

    private static List<Integer> upTo(int last) {
        return IntStream.rangeClosed(1, last).boxed().toList();
    }

    @Test
    @DisplayName("Stories from the last two weeks are left out, then join on their fourteenth day")
    void olderStories_twoWeeks() {
        assertEquals(upTo(12), LoadingStories.olderStories(LocalDate.parse("2026-12-24")));
        assertEquals(upTo(12), LoadingStories.olderStories(LocalDate.parse("2027-01-04")));
        assertEquals(upTo(13), LoadingStories.olderStories(LocalDate.parse("2027-01-05")));
        assertEquals(upTo(14), LoadingStories.olderStories(LocalDate.parse("2027-01-06")));
    }
}
