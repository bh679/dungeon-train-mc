package games.brennan.dungeontrain.client.menu.editorscreen;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What players said, spread over as many pages as it takes. */
final class PlayerCommentPagesTest {

    private static List<Integer> lines(int count) {
        return IntStream.range(0, count).boxed().toList();
    }

    @Test
    @DisplayName("every line is on exactly one page, in order, whatever the page holds")
    void nothingIsCut() {
        for (int perPage = 1; perPage <= 8; perPage++) {
            for (int count = 0; count <= 30; count++) {
                List<List<Integer>> pages = PlayerCommentPages.paged(lines(count), perPage);
                assertEquals(lines(count), pages.stream().flatMap(List::stream).toList());
                assertEquals((count + perPage - 1) / perPage, pages.size());
            }
        }
    }

    @Test
    @DisplayName("a page fills before the next begins, and nothing to say is no page")
    void fills() {
        assertEquals(List.of(List.of(0, 1, 2, 3, 4), List.of(5, 6)), PlayerCommentPages.paged(lines(7), 5));
        assertEquals(1, PlayerCommentPages.paged(lines(5), 5).size());
        assertEquals(List.of(), PlayerCommentPages.paged(List.of(), 5));
    }

    @Test
    @DisplayName("a sheet too short for one line still shows one to a page")
    void tooShort() {
        assertEquals(3, PlayerCommentPages.paged(lines(3), 0).size());
    }
}
