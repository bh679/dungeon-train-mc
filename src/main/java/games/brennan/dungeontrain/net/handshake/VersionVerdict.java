package games.brennan.dungeontrain.net.handshake;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * What the version handshake decided about one join, and who should update. Pure: no game classes,
 * so both sides (and the tests) reach the same answer from the same four strings.
 *
 * <p>Only {@link Outcome#MATCH} lets a player in. The protocol version decides that, never the mod
 * version: two releases with the same packets may play together, two builds of one release with
 * different packets may not. The mod versions only decide what the refusal tells each side to do.</p>
 *
 * @param outcome       the decision
 * @param joinerVersion the joining player's mod version, cleaned for display
 * @param hostVersion   the host's mod version, cleaned for display
 */
public record VersionVerdict(Outcome outcome, String joinerVersion, String hostVersion) {

    public enum Outcome {
        /** Same protocol: let them in. */
        MATCH,
        /** The joiner is on an older release: they update. */
        JOINER_BEHIND,
        /** The joiner is on a newer release: the host updates, or the joiner installs the host's. */
        JOINER_AHEAD,
        /** One version number, two different builds (a dev build, or a changed jar). */
        SAME_VERSION_DIFFERENT_BUILD
    }

    static final String UNKNOWN = "unknown";
    private static final Pattern VERSION = Pattern.compile("[0-9A-Za-z.+_-]{1,48}");
    private static final Pattern NAME = Pattern.compile("[0-9A-Za-z_/.$]{1,96}");

    public static VersionVerdict of(String joinerVersion, String joinerProtocol, String hostVersion, String hostProtocol) {
        String joiner = clean(joinerVersion);
        String host = clean(hostVersion);
        if (hostProtocol != null && !hostProtocol.isEmpty() && hostProtocol.equals(joinerProtocol)) {
            return new VersionVerdict(Outcome.MATCH, joiner, host);
        }
        int order = compare(joiner, host);
        Outcome outcome = order < 0 ? Outcome.JOINER_BEHIND
            : order > 0 ? Outcome.JOINER_AHEAD
            : Outcome.SAME_VERSION_DIFFERENT_BUILD;
        return new VersionVerdict(outcome, joiner, host);
    }

    public boolean matches() {
        return outcome == Outcome.MATCH;
    }

    /** A version string from the other side, safe to show and log: anything odd becomes "unknown". */
    static String clean(String version) {
        return version != null && VERSION.matcher(version).matches() ? version : UNKNOWN;
    }

    /**
     * Numeric, segment by segment ({@code 0.2792.0} vs {@code 0.2795.0}); a suffix after {@code -} or
     * {@code +} is ignored. Versions that are not numbers compare equal, which reads as "different
     * build" and tells nobody to update in the wrong direction.
     */
    static int compare(String a, String b) {
        long[] left = segments(a);
        long[] right = segments(b);
        if (left == null || right == null) return 0;
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            long l = i < left.length ? left[i] : 0;
            long r = i < right.length ? right[i] : 0;
            if (l != r) return Long.compare(l, r);
        }
        return 0;
    }

    private static long[] segments(String version) {
        String core = version.split("[-+]", 2)[0];
        String[] parts = core.split("\\.");
        long[] out = new long[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = Long.parseLong(parts[i]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return out;
    }

    /** Names whose fingerprints differ between the two sides, or that only one side has. Sorted. */
    public static List<String> differing(Map<String, String> mine, Map<String, String> theirs) {
        TreeSet<String> names = new TreeSet<>(mine.keySet());
        names.addAll(theirs.keySet());
        List<String> out = new ArrayList<>();
        for (String name : names) {
            String a = mine.get(name);
            if (a == null || !a.equals(theirs.get(name))) out.add(name);
        }
        return out;
    }

    /** The joiner's list of differing names, cut down to what is safe to put in a server log. */
    static List<String> cleanNames(List<String> names) {
        return names.stream().filter(n -> n != null && NAME.matcher(n).matches())
            .limit(HelloReplyPacket.MAX_DIFFERING).toList();
    }
}
