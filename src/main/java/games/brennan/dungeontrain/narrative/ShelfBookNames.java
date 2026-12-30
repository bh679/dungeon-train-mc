package games.brennan.dungeontrain.narrative;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.player.RunBooks;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;

import java.util.OptionalInt;

/**
 * Remembers the books whose name a player was shown on a chiseled bookshelf (Jade's label). They have met
 * that book now, so it does not turn up again that life. The one on the shelf can still be taken.
 */
public final class ShelfBookNames {

    private static final Logger LOGGER = LogUtils.getLogger();

    private ShelfBookNames() {}

    /** {@code player} was just shown the name of {@code stack}, a book standing on a shelf. */
    public static void shown(ServerPlayer player, ItemStack stack) {
        RunBooks books = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).books();
        if (record(books, stack)) {
            LOGGER.debug("[DungeonTrain] ShelfBooks: {} saw the name of {}, not given again this life",
                    player.getName().getString(), describe(stack));
        }
    }

    /** Record {@code stack} in {@code books}. Returns whether it was a book not named before. */
    static boolean record(RunBooks books, ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.WRITTEN_BOOK)) return false;
        OptionalInt id = communityId(stack);
        if (id.isPresent()) return books.markNamed(id.getAsInt());
        // Its built-in identity is not the book it shows: that is a leaderboard.
        if (LeaderboardBookPendingTag.isPending(stack)) return false;
        return RandomBookTag.read(stack).map(b -> books.markNamed(b.basename(), b.variantIndex())).orElse(false);
    }

    /** The community book {@code stack} shows: a shelf's pick, or a book someone already found. */
    private static OptionalInt communityId(ItemStack stack) {
        return ShelfPickTag.read(stack).map(pick -> OptionalInt.of(pick.id()))
                .orElseGet(() -> SharedBookReadTag.readId(stack));
    }

    private static String describe(ItemStack stack) {
        OptionalInt id = communityId(stack);
        return id.isPresent() ? "community book " + id.getAsInt() : "a built-in book";
    }
}
