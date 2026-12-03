package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;

/**
 * What this machine remembers about book replies, across every world and server, in
 * {@code config/dungeontrain-book-replies.json}:
 * <ul>
 *   <li>how many replies the player has signed to each chain (by its original's pool id), so the next
 *       one is numbered when the relay can't say;</li>
 *   <li>which reply letters they have already held, so the mailbox never offers one twice (the newest
 *       {@link BookReplyRecords#MAX_HELD}).</li>
 * </ul>
 * Saved whole to a temp file and moved into place, with the previous copy kept as {@code .bak}; a file
 * that will not parse is set aside as {@code .corrupt} and the backup read instead, so a bad write never
 * forgets every held letter. Kept apart from {@code ClientDisplayConfig}: these are records, not
 * settings. No-throw.
 */
public final class BookReplyStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE = "dungeontrain-book-replies.json";

    private static BookReplyRecords records;

    private BookReplyStore() {}

    public static synchronized int repliesTo(int rootId) {
        load();
        return records.counts.getOrDefault(rootId, 0);
    }

    public static synchronized void recordReply(int rootId) {
        if (rootId <= 0) return;
        load();
        records.counts.merge(rootId, 1, Integer::sum);
        save();
    }

    public static synchronized Set<Integer> heldMail() {
        load();
        return Set.copyOf(records.held);
    }

    public static synchronized void markHeld(int id) {
        load();
        if (records.markHeld(id)) save();
    }

    private static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    private static Path sibling(String suffix) {
        Path p = path();
        return p.resolveSibling(p.getFileName() + suffix);
    }

    private static void load() {
        if (records != null) return;
        records = read(path());
        if (records != null) return;
        if (Files.exists(path())) {
            try {
                Files.move(path(), sibling(".corrupt"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LOGGER.warn("[DungeonTrain] could not set aside unreadable {}: {}", FILE, e.toString());
            }
        }
        records = read(sibling(".bak"));
        if (records != null) {
            LOGGER.warn("[DungeonTrain] {} unreadable, using its backup", FILE);
            return;
        }
        records = new BookReplyRecords();
    }

    /** The records in {@code p}, or null when it is missing or unreadable. */
    private static BookReplyRecords read(Path p) {
        try {
            if (!Files.exists(p)) return null;
            return BookReplyRecords.parse(Files.readString(p, StandardCharsets.UTF_8));
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] {} unreadable: {}", p.getFileName(), e.toString());
            return null;
        }
    }

    private static void save() {
        Path main = path();
        Path tmp = sibling(".tmp");
        try {
            Files.writeString(tmp, records.toJson(), StandardCharsets.UTF_8);
            if (Files.exists(main)) Files.copy(main, sibling(".bak"), StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(tmp, main, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, main, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] could not save {}: {}", FILE, e.toString());
        }
    }
}
