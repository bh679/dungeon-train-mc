package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The photo sets under {@link EarnedPhotos}' folder. The current set ({@link #NOW}) sits in the folder itself,
 * as it always has; each advancement reset moves it, whole, into {@code sets/<n>/}, numbered from 1. An
 * earlier set is never written to again except by a photo that was still arriving when the reset came, and
 * nothing here deletes a photo. Plain file work, no Minecraft: tested on a temp folder.
 */
final class EarnedPhotoSets {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The set being filled now. */
    static final int NOW = 0;
    /** The folder earlier sets live in. No advancement's file or album is named this: theirs all hold "__". */
    static final String SETS_DIR = "sets";

    private EarnedPhotoSets() {}

    /** Where set {@code set}'s photos are, under the photo folder {@code root}. */
    static Path dir(Path root, int set) {
        return set == NOW ? root : root.resolve(SETS_DIR).resolve(Integer.toString(set));
    }

    /** The earlier sets' numbers, newest first. */
    static List<Integer> earlier(Path root) {
        List<Integer> out = new ArrayList<>();
        for (Path p : children(root.resolve(SETS_DIR))) {
            int n = number(p);
            if (n > NOW && Files.isDirectory(p)) out.add(n);
        }
        out.sort(Comparator.reverseOrder());
        return List.copyOf(out);
    }

    /**
     * Put the current photos away as the next earlier set. A file that won't move stays where it is, and is
     * logged.
     *
     * @param expecting photos of the current set are still on their way, so make the set even when it is empty
     * @return the new set's number, or {@link #NOW} when there was nothing to put away
     */
    static int archive(Path root, boolean expecting) {
        List<Path> current = children(root).stream()
            .filter(p -> !SETS_DIR.equals(p.getFileName().toString())).toList();
        if (current.isEmpty() && !expecting) return NOW;
        List<Integer> earlier = earlier(root);
        int set = earlier.isEmpty() ? 1 : earlier.get(0) + 1;
        Path into = dir(root, set);
        try {
            Files.createDirectories(into);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't make the photo set folder {}: {}", into, e.toString());
            return NOW;
        }
        int moved = 0;
        for (Path p : current) {
            try {
                Files.move(p, into.resolve(p.getFileName()));
                moved++;
            } catch (IOException e) {
                LOGGER.warn("[DungeonTrain] Couldn't put {} away in photo set {}: {}", p, set, e.toString());
            }
        }
        LOGGER.info("[DungeonTrain] Put {} of {} photo files and albums away as set {}", moved, current.size(), set);
        return set;
    }

    private static List<Path> children(Path dir) {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> files = Files.list(dir)) {
            return files.toList();
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't list {}: {}", dir, e.toString());
            return List.of();
        }
    }

    private static int number(Path p) {
        try {
            return Integer.parseInt(p.getFileName().toString());
        } catch (NumberFormatException e) {
            return NOW;
        }
    }
}
