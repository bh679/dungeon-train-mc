package games.brennan.dungeontrain.builder.relay;

import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.builder.BuilderPhotoPaths;
import games.brennan.dungeontrain.building.BuildingStore;
import games.brennan.dungeontrain.editor.CarriageContentsStore;
import games.brennan.dungeontrain.editor.CarriageGroupTemplateStore;
import games.brennan.dungeontrain.editor.CarriagePartTemplateStore;
import games.brennan.dungeontrain.editor.CarriageTemplateStore;
import games.brennan.dungeontrain.editor.TemplateSidecars;
import games.brennan.dungeontrain.editor.UserContentPaths;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantStore;
import games.brennan.dungeontrain.train.CarriagePartKind;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Whether a template that came off the relay is still exactly what the download wrote.
 *
 * <p>Reloading a build over itself is a single press, and the unsaved-edits question only covers blocks
 * nobody has saved: an author who loaded a build, changed it and saved would lose that work without a
 * word. So each download remembers a fingerprint of the files it wrote, and a reload asks first unless
 * they still match.</p>
 *
 * <p>Held for the session only. A build loaded before a restart has no fingerprint and reads as changed,
 * which costs one question and can never cost work.</p>
 */
final class LocalCopyMarks {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Map<String, String> MARKS = new ConcurrentHashMap<>();

    private LocalCopyMarks() {}

    /** The files as they stand now are what the relay download wrote. */
    static void mark(BuilderPhotoPaths.Kind kind, String subKind, String id) {
        String print = fingerprint(kind, subKind, id);
        if (print == null) {
            MARKS.remove(keyOf(kind, subKind, id));
        } else {
            MARKS.put(keyOf(kind, subKind, id), print);
        }
    }

    /** True unless the files are known to be untouched since {@link #mark}. */
    static boolean maybeChanged(BuilderPhotoPaths.Kind kind, String subKind, String id) {
        String marked = MARKS.get(keyOf(kind, subKind, id));
        return marked == null || !marked.equals(fingerprint(kind, subKind, id));
    }

    private static String keyOf(BuilderPhotoPaths.Kind kind, String subKind, String id) {
        return kind.id() + "/" + (subKind == null ? "" : subKind) + "/" + id;
    }

    /** A hash of the template and the sidecars that hold authored work, or null when it cannot be read. */
    private static String fingerprint(BuilderPhotoPaths.Kind kind, String subKind, String id) {
        Path template = templateFile(kind, subKind, id);
        if (template == null) return null;
        List<Path> files = new ArrayList<>();
        files.add(template);
        for (TemplateSidecars.Sidecar sidecar : TemplateSidecars.filesFor(kind, subKind, id)) {
            files.add(UserContentPaths.activeSubDir(sidecar.subdir()).resolve(sidecar.basename()));
        }
        Hasher hasher = Hashing.sha256().newHasher();
        try {
            for (Path file : files) {
                hasher.putString(file.toString(), StandardCharsets.UTF_8);
                byte[] bytes = Files.isRegularFile(file) ? Files.readAllBytes(file) : new byte[0];
                hasher.putInt(bytes.length).putBytes(bytes);
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Builder relay reload: could not read '{}' to compare it: {}", id, e.toString());
            return null;
        }
        return hasher.hash().toString();
    }

    private static Path templateFile(BuilderPhotoPaths.Kind kind, String subKind, String id) {
        return switch (kind) {
            case CARRIAGE -> CarriageTemplateStore.fileForId(id);
            case CARRIAGE_GROUP -> CarriageGroupTemplateStore.fileForId(id);
            case CONTENTS -> CarriageContentsStore.fileForId(id);
            case PART -> {
                CarriagePartKind part = CarriagePartKind.fromId(subKind);
                yield part == null ? null : CarriagePartTemplateStore.fileFor(part, id);
            }
            case TRACK -> {
                TrackKind track = TrackKind.fromId(subKind);
                yield track == null ? null : TrackVariantStore.fileFor(track, id);
            }
            case PORTAL_ROOM -> TrackVariantStore.fileFor(TrackKind.PORTAL_ROOM, id);
            case BUILDING -> BuildingStore.playerFile(id);
            case CHUNK_FRAME, LOST_CITY -> null;
        };
    }
}
