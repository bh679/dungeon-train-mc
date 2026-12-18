package games.brennan.dungeontrain.hack;

import java.util.ArrayList;
import java.util.List;

/**
 * The item names a hack report verdict line lists, so the player knows which items it is about. Names come from the
 * relay as the item was named when reported, which the player may have renamed: they are shown as plain text with no
 * formatting codes, each cut to {@link #MAX_CHARS}, at most {@link #MAX_SHOWN} listed and the rest counted ("+3").
 * Pure.
 */
public final class HackItemNames {

    /** Names listed before the rest are only counted. */
    static final int MAX_SHOWN = 5;
    /** One name's longest shown length. */
    static final int MAX_CHARS = 40;

    private HackItemNames() {}

    /** {@code raw} without section signs or control characters, collapsed and trimmed, at most {@link #MAX_CHARS}. */
    public static String clean(String raw) {
        if (raw == null) return "";
        String text = raw.replaceAll("§.?", "").replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim();
        return text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS - 3).trim() + "..." : text;
    }

    /**
     * The list to show: the distinct non-empty names joined with ", ", then "+N" for every item past
     * {@link #MAX_SHOWN} and every item with no name. Empty when no item has a name (the caller then says the
     * verdict without one).
     */
    public static String list(List<String> rawNames) {
        List<String> names = new ArrayList<>();
        int unnamed = 0;
        for (String raw : rawNames) {
            String name = clean(raw);
            if (name.isEmpty()) unnamed++;
            else if (!names.contains(name)) names.add(name);
        }
        if (names.isEmpty()) return "";
        int more = unnamed + Math.max(0, names.size() - MAX_SHOWN);
        String shown = String.join(", ", names.subList(0, Math.min(MAX_SHOWN, names.size())));
        return more > 0 ? shown + " +" + more : shown;
    }
}
