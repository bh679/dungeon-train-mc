package games.brennan.dungeontrain.archivebot.archive;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every book one player has read, newest first, one row per book key. Immutable; grow-only up to
 * {@link #CAP} rows, past which the oldest fall off.
 */
public record ArchiveReads(List<ArchiveRead> rows) {

    public static final int CAP = 2000;
    public static final ArchiveReads EMPTY = new ArchiveReads(List.of());

    public ArchiveReads {
        rows = List.copyOf(rows);
    }

    public boolean has(String key) {
        return find(key) != null;
    }

    public ArchiveRead find(String key) {
        for (ArchiveRead r : rows) if (r.key().equals(key)) return r;
        return null;
    }

    /** Add {@code read} unless its key is already listed (a re-read keeps the first read's row). */
    public ArchiveReads with(ArchiveRead read) {
        if (has(read.key())) return this;
        List<ArchiveRead> next = new ArrayList<>(rows.size() + 1);
        next.add(read);
        next.addAll(rows);
        return new ArchiveReads(capped(sorted(next)));
    }

    /** Fill in title and author for {@code key} when it has none yet (relay lookup of a backfilled row). */
    public ArchiveReads withText(String key, String title, String author) {
        ArchiveRead old = find(key);
        if (old == null || !old.title().isEmpty() || title == null || title.isBlank()) return this;
        List<ArchiveRead> next = new ArrayList<>(rows);
        next.set(next.indexOf(old), old.withText(title, author));
        return new ArchiveReads(next);
    }

    /** Union of two lists: every key once, the earlier first read winning, text filled from either. */
    public ArchiveReads union(ArchiveReads other) {
        Map<String, ArchiveRead> byKey = new LinkedHashMap<>();
        for (ArchiveRead r : other.rows) byKey.put(r.key(), r);
        for (ArchiveRead r : rows) {
            ArchiveRead o = byKey.get(r.key());
            if (o == null) {
                byKey.put(r.key(), r);
            } else {
                ArchiveRead keep = r.firstRead() <= o.firstRead() ? r : o;
                ArchiveRead textFrom = keep.title().isEmpty() ? (keep == r ? o : r) : keep;
                byKey.put(r.key(), keep.withText(textFrom.title(), textFrom.author()));
            }
        }
        return new ArchiveReads(capped(sorted(new ArrayList<>(byKey.values()))));
    }

    private static List<ArchiveRead> sorted(List<ArchiveRead> list) {
        list.sort(Comparator.comparingLong(ArchiveRead::firstRead).reversed());
        return list;
    }

    private static List<ArchiveRead> capped(List<ArchiveRead> list) {
        return list.size() <= CAP ? list : list.subList(0, CAP);
    }
}
