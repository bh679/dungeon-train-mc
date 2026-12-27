package games.brennan.dungeontrain.archivebot.archive;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.BookIdentity;
import games.brennan.dungeontrain.event.SharedBookReadMirror;
import games.brennan.dungeontrain.narrative.NarrativeBookTag;
import games.brennan.dungeontrain.narrative.RandomBookTag;
import games.brennan.dungeontrain.narrative.SharedBookReadTag;
import games.brennan.dungeontrain.narrative.StartingBookTag;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.WrittenBookContent;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Adds books to a player's My Reads list. Called where a read is already counted for the "books read"
 * stat (opening a held written book, a lectern letter), so "read" means the same thing in both places.
 * Never throws: a failure here must not break reading.
 */
public final class ArchiveReadRecorder {

    private static final Logger LOGGER = LogUtils.getLogger();

    private ArchiveReadRecorder() {}

    /** The player opened {@code book} from their hand. */
    public static void onHeldBookRead(ServerPlayer player, ItemStack book) {
        try {
            if (ArchiveBookRebuild.isPrint(book)) return;
            ArchiveRead read = fromStack(book, System.currentTimeMillis());
            if (read != null) ArchiveReadsStore.save(player.getUUID(), ArchiveReadsStore.read(player.getUUID()).with(read));
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] My Reads: couldn't record a read: {}", e.toString());
        }
    }

    /** The player read story letter {@code id} at a lectern. */
    public static void onLetterRead(ServerPlayer player, NarrativeBookTag.NarrativeIdentity id) {
        try {
            ArchiveRead.Rebuild ref = new ArchiveRead.Rebuild(ArchiveRead.Rebuild.Kind.LETTER,
                id.storyBasename(), id.letterIndex(), Math.max(0, id.variantIndex()));
            String title = "";
            String author = "";
            Optional<ItemStack> built = ArchiveBookRebuild.original(ref);
            if (built.isPresent()) {
                WrittenBookContent c = built.get().get(DataComponents.WRITTEN_BOOK_CONTENT);
                if (c != null) {
                    title = c.title().raw();
                    author = c.author();
                }
            }
            ArchiveRead read = new ArchiveRead(ArchiveBookKey.letter(id.storyBasename(), id.letterIndex()), "narrative",
                id.storyBasename() + "#" + id.letterIndex(), title, author, built.isPresent() ? ref : ArchiveRead.Rebuild.NONE,
                System.currentTimeMillis());
            ArchiveReadsStore.save(player.getUUID(), ArchiveReadsStore.read(player.getUUID()).with(read));
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] My Reads: couldn't record a letter: {}", e.toString());
        }
    }

    /**
     * Community books this computer already marked read (the client's list, mirrored on login) and not
     * yet on the list. They go in untitled, dated 0 so they sort last; the relay lookup names them.
     */
    public static void backfillShared(ServerPlayer player) {
        UUID id = player.getUUID();
        ArchiveReads reads = ArchiveReadsStore.read(id);
        ArchiveReads next = reads;
        for (int poolId : SharedBookReadMirror.snapshot(player)) {
            String key = ArchiveBookKey.shared(poolId);
            if (!next.has(key)) {
                next = next.with(new ArchiveRead(key, "shared", Integer.toString(poolId), "", "",
                    ArchiveRead.Rebuild.NONE, 0L));
            }
        }
        if (next != reads) ArchiveReadsStore.save(id, next);
    }

    /** The My Reads row for {@code book}, or null when it isn't a written book. */
    static ArchiveRead fromStack(ItemStack book, long now) {
        WrittenBookContent content = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (content == null) return null;
        String title = content.title().raw();
        String author = content.author();
        Optional<BookIdentity> identity = BookIdentity.resolve(book);
        String type = identity.map(BookIdentity::bookType).orElse("");
        String bookId = identity.map(BookIdentity::bookId).orElse("");

        OptionalInt shared = SharedBookReadTag.readId(book);
        if (shared.isPresent()) {
            return new ArchiveRead(ArchiveBookKey.shared(shared.getAsInt()), type, bookId, title, author,
                ArchiveRead.Rebuild.NONE, now);
        }
        Optional<RandomBookTag.RandomBookIdentity> random = RandomBookTag.read(book);
        if (random.isPresent()) {
            return new ArchiveRead(ArchiveBookKey.random(random.get().basename(), random.get().variantIndex()), type, bookId,
                title, author, new ArchiveRead.Rebuild(ArchiveRead.Rebuild.Kind.RANDOM, random.get().basename(), 0,
                    random.get().variantIndex()), now);
        }
        Optional<NarrativeBookTag.NarrativeIdentity> letter = NarrativeBookTag.read(book);
        if (letter.isPresent()) {
            NarrativeBookTag.NarrativeIdentity l = letter.get();
            return new ArchiveRead(ArchiveBookKey.letter(l.storyBasename(), l.letterIndex()), type, bookId, title, author,
                new ArchiveRead.Rebuild(ArchiveRead.Rebuild.Kind.LETTER, l.storyBasename(), l.letterIndex(),
                    Math.max(0, l.variantIndex())), now);
        }
        Optional<StartingBookTag.StartingBookIdentity> starting = StartingBookTag.read(book);
        if (starting.isPresent()) {
            return new ArchiveRead(ArchiveBookKey.starting(starting.get().basename(), starting.get().variantIndex()), type,
                bookId, title, author, new ArchiveRead.Rebuild(ArchiveRead.Rebuild.Kind.STARTING,
                    starting.get().basename(), 0, starting.get().variantIndex()), now);
        }
        return new ArchiveRead(ArchiveBookKey.titled(author, title), "", "", title, author, ArchiveRead.Rebuild.NONE, now);
    }
}
