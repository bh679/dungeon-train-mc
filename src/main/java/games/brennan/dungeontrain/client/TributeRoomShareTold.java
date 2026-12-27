package games.brennan.dungeontrain.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What the relay was last told about "Share My Tribute Room", one entry per account ({@code <uuid>=true|false}):
 * one game folder can be played by several accounts, and each has its own rooms on the relay. Pure.
 */
public final class TributeRoomShareTold {

    private TributeRoomShareTold() {}

    /** What {@code uuid}'s relay record says, if this folder ever told it. */
    public static Optional<Boolean> told(List<String> entries, String uuid) {
        String prefix = uuid + "=";
        for (String entry : entries) {
            if (!entry.startsWith(prefix)) continue;
            String value = entry.substring(prefix.length());
            if ("true".equals(value)) return Optional.of(true);
            if ("false".equals(value)) return Optional.of(false);
        }
        return Optional.empty();
    }

    /** Whether {@code uuid} needs telling that sharing is {@code share}. Never told: the relay shares by default. */
    public static boolean needsTelling(List<String> entries, String uuid, boolean share) {
        return told(entries, uuid).orElse(true) != share;
    }

    /**
     * The entries to start from: before accounts were told apart, a folder kept one answer ({@code legacy}). It is
     * taken as {@code uuid}'s, the account playing when the folder first reads the new list.
     */
    public static List<String> seeded(List<String> entries, String uuid, boolean legacy) {
        return entries.isEmpty() ? with(entries, uuid, legacy) : entries;
    }

    /** {@code entries} with {@code uuid}'s answer set to {@code share}; a new list. */
    public static List<String> with(List<String> entries, String uuid, boolean share) {
        String prefix = uuid + "=";
        List<String> out = new ArrayList<>();
        for (String entry : entries) {
            if (!entry.startsWith(prefix)) out.add(entry);
        }
        out.add(prefix + share);
        return List.copyOf(out);
    }
}
