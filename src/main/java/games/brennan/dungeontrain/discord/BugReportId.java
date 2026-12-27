package games.brennan.dungeontrain.discord;

import org.jetbrains.annotations.Nullable;

import java.security.SecureRandom;
import java.util.regex.Pattern;

/**
 * The short id a bug report carries: 8 Crockford base32 characters mixing letters and digits, e.g.
 * {@code 7K3QX9MD}. It sits on the survey answer's footer (so it shows in the public survey-results copy
 * too, where it reveals nothing) and in a code block on the logs post in the player's thread. The relay
 * archives it in the report's {@code report.json} and serves the report by it
 * ({@code GET /<admin cap>/logs/id/<id>}), so the id copied off Discord is all that's needed to fetch the
 * logs ({@code scripts/relay/bug-report.sh <id>}). {@link BugReportIdPairing} gives the survey answer and
 * its logs the same id.
 */
public final class BugReportId {

    /** Crockford base32: no I, L, O or U, so an id read aloud or retyped can't be misread. */
    private static final char[] ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final int LENGTH = 8;
    private static final Pattern FORMAT = Pattern.compile("(?=.*[0-9])(?=.*[A-Z])[0-9A-HJKMNP-TV-Z]{8}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private BugReportId() {}

    /** A fresh random id, always holding at least one letter and one digit. */
    public static String generate() {
        while (true) {
            StringBuilder sb = new StringBuilder(LENGTH);
            for (int i = 0; i < LENGTH; i++) {
                sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
            }
            String id = sb.toString();
            if (isValid(id)) return id; // all letters or all digits (~4% of draws): draw again
        }
    }

    /** Whether {@code s} is an id of this form (an outbox entry from an older jar holds a UUID instead). */
    public static boolean isValid(@Nullable String s) {
        return s != null && FORMAT.matcher(s).matches();
    }
}
