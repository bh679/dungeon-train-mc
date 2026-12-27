package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveState;

import java.text.NumberFormat;
import java.util.Locale;

/** How a stat number reads on a tile. Pure, so it is unit-tested. */
final class ArchiveFormat {

    private ArchiveFormat() {}

    static String value(ArchiveState.Stat s) {
        return switch (s.unit()) {
            case SECONDS -> duration(s.value());
            case COUNT, BLOCKS -> NumberFormat.getIntegerInstance(Locale.ROOT).format(s.value());
        };
    }

    /** h:mm:ss, or m:ss under an hour. */
    static String duration(long seconds) {
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        long sec = seconds % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec)
            : String.format(Locale.ROOT, "%d:%02d", m, sec);
    }
}
