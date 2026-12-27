package games.brennan.dungeontrain.perfhelp;

/** One setting that moved. {@code auto}: the game did it, not the player. Values are short and scrubbed. */
public record PerfChange(PerfSetting setting, String from, String to, boolean auto) {

    public static final int MAX_VALUE = 40;

    public PerfChange {
        from = clean(from);
        to = clean(to);
    }

    /** Letters, digits and a little punctuation, so a value can carry no markup, link or sentence. */
    static String clean(String value) {
        String s = value == null ? "" : value.replaceAll("[^A-Za-z0-9 .,()+%-]", "").trim();
        if (s.length() > MAX_VALUE) s = s.substring(0, MAX_VALUE);
        return s.isEmpty() ? "?" : s;
    }
}
