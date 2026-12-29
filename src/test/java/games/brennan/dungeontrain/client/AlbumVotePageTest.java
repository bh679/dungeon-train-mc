package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Where the vote page of a found album lands, for the page counts Exposure allows (up to 16). */
class AlbumVotePageTest {

    private static void assertPage(int realPages, int spread, boolean right) {
        AlbumVotePage page = AlbumVotePage.after(realPages);
        assertEquals(spread, page.spread(), realPages + " pages: spread");
        assertEquals(right, page.onRight(), realPages + " pages: side");
    }

    @Test
    @DisplayName("an odd album has room beside its last photo")
    void besideTheLastPhoto() {
        assertPage(1, 0, true);
        assertPage(3, 1, true);
        assertPage(15, 7, true);
    }

    @Test
    @DisplayName("an even album gets a new spread")
    void onANewSpread() {
        assertPage(2, 1, false);
        assertPage(8, 4, false);
        assertPage(16, 8, false);
    }
}
