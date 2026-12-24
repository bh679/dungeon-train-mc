package games.brennan.dungeontrain.client.snapshot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The list of ride photos kept for a run ({@link NapRideSnapshots}, {@link RideSnapshotGallery}), as
 * {@code index.json} beside them, and which old folders to drop. Pure, so it is unit tested without a client.
 */
final class NapRideIndex {

    /** The list's file name, in a nap folder and in the live run's folder alike. */
    static final String FILE = "index.json";

    /** Folders kept at most (a nap per slot, a few slots); older ones beyond this are dropped. */
    static final int MAX_FOLDERS = 4;
    /** A nap folder older than this is dropped: its nap has long since been woken or abandoned. */
    static final long MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000;

    /** A save-folder name safe to use as one path segment (DT's run worlds: letters, digits, {@code _ - .} and spaces). */
    private static final Pattern SAFE_FOLDER = Pattern.compile("[A-Za-z0-9 _.\\-]{1,128}");
    private static final Pattern SAFE_FILE = Pattern.compile("ride-\\d{1,4}\\.png");
    private static final Gson GSON = new GsonBuilder().create();

    /** One carried photo: its file in the folder and what the gallery needs to show it again. */
    record Entry(String file, String tag, String biome, String band, int difficulty, int cart,
                 String gfx, String shaderpack, int width, int height) {

        static Entry of(String file, RideSnapshot shot) {
            SnapshotMeta m = shot.meta();
            return new Entry(file, shot.tag().name(), m.biome(), m.band(), m.difficulty(), m.cart(),
                    m.gfx(), m.shaderpack(), shot.width(), shot.height());
        }

        SnapshotMeta meta() {
            return new SnapshotMeta(nz(biome), nz(band), difficulty, cart, nz(gfx), nz(shaderpack));
        }

        /** The tag, or null when this version has no such tag (the photo is then skipped). */
        SnapshotTag snapshotTag() {
            try {
                return SnapshotTag.valueOf(tag.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException | NullPointerException e) {
                return null;
            }
        }

        boolean valid() {
            return file != null && SAFE_FILE.matcher(file).matches() && width > 0 && height > 0 && snapshotTag() != null;
        }
    }

    /** {@code levelId}: the save folder the photos were taken in; absent in a nap's list, whose folder names it. */
    private record Index(int version, String levelId, List<Entry> photos) {}

    /** A nap folder on disk: its name and when it was last written. */
    record Folder(String name, long modifiedMs) {}

    private NapRideIndex() {}

    static boolean isSafeFolder(String levelId) {
        return levelId != null && SAFE_FOLDER.matcher(levelId).matches() && !levelId.startsWith(".");
    }

    static String fileName(int ordinal) {
        return String.format(Locale.ROOT, "ride-%d.png", ordinal);
    }

    static String toJson(List<Entry> photos) {
        return toJson(null, photos);
    }

    static String toJson(String levelId, List<Entry> photos) {
        return GSON.toJson(new Index(1, levelId, List.copyOf(photos)));
    }

    /** Whether {@code json} is a readable list of at least one photo taken in {@code levelId}. */
    static boolean isFor(String json, String levelId) {
        if (levelId == null) return false;
        try {
            Index index = GSON.fromJson(json, Index.class);
            return index != null && levelId.equals(index.levelId()) && !fromJson(json).isEmpty();
        } catch (JsonParseException e) {
            return false;
        }
    }

    /** The valid entries in {@code json}, in order; empty for unreadable input. */
    static List<Entry> fromJson(String json) {
        try {
            Index index = GSON.fromJson(json, Index.class);
            if (index == null || index.photos() == null) return List.of();
            List<Entry> out = new ArrayList<>();
            for (Entry e : index.photos()) if (e != null && e.valid()) out.add(e);
            return List.copyOf(out);
        } catch (JsonParseException e) {
            return List.of();
        }
    }

    /** Folders to delete: any older than {@link #MAX_AGE_MS}, and all but the newest {@link #MAX_FOLDERS}. */
    static List<String> toPrune(List<Folder> folders, long nowMs) {
        List<Folder> newestFirst = new ArrayList<>(folders);
        newestFirst.sort(Comparator.comparingLong(Folder::modifiedMs).reversed());
        List<String> out = new ArrayList<>();
        for (int i = 0; i < newestFirst.size(); i++) {
            Folder f = newestFirst.get(i);
            if (i >= MAX_FOLDERS || nowMs - f.modifiedMs() > MAX_AGE_MS) out.add(f.name());
        }
        return List.copyOf(out);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
