package games.brennan.dungeontrain.client.bugresponse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrawlReportHintTest {

    private static final List<String> WORDS = List.of("crawl");

    @Test
    @DisplayName("a comment that mentions crawling matches, in any letter case and inside a longer word")
    void mentions() {
        assertTrue(CrawlReportHint.mentions("I crawl when I jump", WORDS));
        assertTrue(CrawlReportHint.mentions("stuck CRAWLING under the roof", WORDS));
        assertTrue(CrawlReportHint.mentions("it\nCrawled", WORDS));
    }

    @Test
    @DisplayName("no comment, or one about something else, does not match")
    void noMention() {
        assertFalse(CrawlReportHint.mentions(null, WORDS));
        assertFalse(CrawlReportHint.mentions("  ", WORDS));
        assertFalse(CrawlReportHint.mentions("the train derailed", WORDS));
        assertFalse(CrawlReportHint.mentions("I crawl when I jump", List.of()));
    }

    @Test
    @DisplayName("the line is only for players who still have Train Crawl on")
    void onlyWhileOn() {
        assertTrue(CrawlReportHint.applies("I crawl when I jump", true));
        assertFalse(CrawlReportHint.applies("I crawl when I jump", false));
        assertFalse(CrawlReportHint.applies("lag", true));
    }
}
