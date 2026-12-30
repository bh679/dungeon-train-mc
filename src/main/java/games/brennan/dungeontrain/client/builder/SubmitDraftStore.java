package games.brennan.dungeontrain.client.builder;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.builder.relay.SubmitNote;
import games.brennan.dungeontrain.net.BuilderProfilePacket;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Submit for Review answers kept on this computer until the relay has them, in
 * {@code <game folder>/dungeontrain/submit-drafts.json}.
 *
 * <p>A submit that fails ("Couldn't reach the relay") used to take the author's answers with it: the
 * question screen had closed, and the next one refilled from the relay, which never got them. Saved
 * here on Submit, they are what the screen opens with until a listing shows the relay holding them —
 * across a retry, a profile refresh, leaving the world and restarting the game.</p>
 *
 * <p>Written whole to a temp file and moved into place. A file that will not parse is set aside as
 * {@code .corrupt} and the store starts empty: these are drafts, and losing them is today's behaviour.
 * No-throw — a failed write is logged and the submit carries on.</p>
 */
public final class SubmitDraftStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE = "submit-drafts.json";

    private static SubmitDraftRecords records;

    private SubmitDraftStore() {}

    /** What the question screen for {@code relayId} should open with — see {@link SubmitDraftRecords#pick}. */
    public static synchronized SubmitNote pick(int relayId, SubmitNote relayNote) {
        load();
        return records.pick(relayId, relayNote);
    }

    /** Submit was pressed: keep the answers, in the form the relay will store them. */
    public static synchronized void remember(int relayId, SubmitNote note) {
        load();
        replace(records.with(relayId, note == null ? SubmitNote.EMPTY : note.cleaned()));
    }

    /** The author wrote newer answers another way (Edit answers): the draft is out of date. */
    public static synchronized void forget(int relayId) {
        load();
        replace(records.without(relayId));
    }

    /** A listing of the player's own builds arrived: drop every draft the relay is seen to hold. */
    public static synchronized void settle(List<BuilderProfilePacket.Entry> ownBuilds) {
        if (ownBuilds == null || ownBuilds.isEmpty()) return;
        load();
        if (records.size() == 0) return;
        SubmitDraftRecords next = records;
        for (BuilderProfilePacket.Entry entry : ownBuilds) {
            next = next.settled(entry.relayId(), entry.note(), entry.published());
        }
        replace(next);
    }

    private static void replace(SubmitDraftRecords next) {
        if (next == records) return;
        records = next;
        save();
    }

    private static Path path() {
        return FMLPaths.GAMEDIR.get().resolve("dungeontrain").resolve(FILE);
    }

    private static void load() {
        if (records != null) return;
        Path file;
        try {
            file = path();
        } catch (RuntimeException e) {
            // No game folder (a unit test): nothing to read, and save() will say why it cannot write.
            records = SubmitDraftRecords.EMPTY;
            return;
        }
        try {
            if (Files.exists(file)) {
                records = SubmitDraftRecords.parse(Files.readString(file, StandardCharsets.UTF_8));
                return;
            }
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] {} unreadable, starting empty: {}", FILE, e.toString());
            try {
                Files.move(file, file.resolveSibling(FILE + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException moveFailed) {
                LOGGER.warn("[DungeonTrain] could not set aside unreadable {}: {}", FILE, moveFailed.toString());
            }
        }
        records = SubmitDraftRecords.EMPTY;
    }

    private static void save() {
        Path main = path();
        Path tmp = main.resolveSibling(FILE + ".tmp");
        try {
            Files.createDirectories(main.getParent());
            Files.writeString(tmp, records.toJson(), StandardCharsets.UTF_8);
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
