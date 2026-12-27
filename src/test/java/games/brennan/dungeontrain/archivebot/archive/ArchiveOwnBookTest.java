package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.narrative.BookFactory;
import games.brennan.dungeontrain.narrative.BookModerationState;
import games.brennan.dungeontrain.narrative.BookModerationTag;
import games.brennan.dungeontrain.narrative.PlayerWrittenBookTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which books an Archive Bot counts as the player's own, for unlocking My books. */
class ArchiveOwnBookTest {

    private static final String ME = "Writer";

    private static ItemStack bookBy(String author) {
        return BookFactory.buildPlainBook("A title", author, List.of("A page"));
    }

    @Test
    void aBookSignedAndKeptCounts() {
        ItemStack book = bookBy(ME);
        PlayerWrittenBookTag.stamp(book);
        assertTrue(ArchiveBotBookEvents.isOwnBook(book, ME));
    }

    @ParameterizedTest
    @EnumSource(value = BookModerationState.class, names = "PUBLIC", mode = EnumSource.Mode.EXCLUDE)
    void aSharedCopyMarkedAsYoursCounts(BookModerationState state) {
        ItemStack book = bookBy(ME);
        BookModerationTag.stamp(book, state);
        assertTrue(ArchiveBotBookEvents.isOwnBook(book, ME));
    }

    @Test
    void aSharedCopyWithNoMarkDoesNotCount() {
        assertFalse(ArchiveBotBookEvents.isOwnBook(bookBy(ME), ME));
    }

    @Test
    void someoneElsesBookNeverCounts() {
        ItemStack marked = bookBy("Friend");
        BookModerationTag.stamp(marked, BookModerationState.APPROVED);
        assertFalse(ArchiveBotBookEvents.isOwnBook(marked, ME));

        ItemStack kept = bookBy("Friend");
        PlayerWrittenBookTag.stamp(kept);
        assertFalse(ArchiveBotBookEvents.isOwnBook(kept, ME));
    }

    @Test
    void anUnsignedBookDoesNotCount() {
        assertFalse(ArchiveBotBookEvents.isOwnBook(new ItemStack(Items.WRITABLE_BOOK), ME));
    }
}
