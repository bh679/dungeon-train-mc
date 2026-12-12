package games.brennan.dungeontrain.archivebot.archive;

import java.util.regex.Pattern;

/**
 * A stable key for one book, so a player sorts each book once and the relay can tally votes per book.
 * Built from what identifies the book across copies: its relay pool id, its random-book or letter
 * identity, or otherwise its author and title.
 */
public final class ArchiveBookKey {

    private static final Pattern VALID = Pattern.compile("[a-z0-9:_.-]{1,128}");

    private ArchiveBookKey() {}

    public static boolean isValid(String key) {
        return key != null && VALID.matcher(key).matches();
    }

    public static String shared(int poolId) {
        return "shared:" + poolId;
    }

    public static String random(String basename, int variant) {
        return clip("random:" + slug(basename) + ":" + variant);
    }

    public static String starting(String basename, int variant) {
        return clip("start:" + slug(basename) + ":" + variant);
    }

    public static String letter(String story, int letter) {
        return clip("letter:" + slug(story) + ":" + letter);
    }

    /** A book known only by author and title: hashed, so names never travel as text. */
    public static String titled(String author, String title) {
        String joined = (author == null ? "" : author.trim()) + "\n" + (title == null ? "" : title.trim());
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                .digest(joined.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "book:" + java.util.HexFormat.of().formatHex(d, 0, 10);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 missing", e);
        }
    }

    static String slug(String s) {
        String out = s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        return out.isEmpty() ? "_" : out;
    }

    private static String clip(String key) {
        return key.length() <= 128 ? key : key.substring(0, 128);
    }
}
