package games.brennan.dungeontrain.chat;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Dungeon Train's official social accounts: one entry each, in the order they are listed. The relay's
 * {@code /socials} (dp-relay socials-command.js) and the game's {@code /socials} ({@code command.SocialsCommand})
 * send them as {@code Platform@handle} words joined by {@link #SEPARATOR}; {@code client.links.ChatLinks} draws
 * each exact word as a link to its account, wherever it is typed. Only these words link, and only to these
 * addresses, so a line from anyone can never make a link that goes somewhere else.
 *
 * <p>Keep in lock-step with dp-relay socials-command.js. Common code: no client imports.</p>
 */
public final class OfficialSocials {

    /** One account: {@code id} is the word that picks it ({@code /socials tiktok}), {@code label} what chat shows. */
    public record Social(String id, String label, String url) {}

    /** Between two labels in a line. */
    public static final String SEPARATOR = " · ";

    /** The Discord invite when nothing newer is known: the same as {@code OfficialLinks}' baked one. */
    public static final String DISCORD_INVITE = "https://discord.gg/jdKAwb6rbW";

    public static final List<Social> ALL = List.of(
        new Social("youtube", "YouTube@dungeontrain", "https://www.youtube.com/@dungeontrain"),
        new Social("tiktok", "TikTok@dungeontrain", "https://www.tiktok.com/@dungeontrain"),
        new Social("instagram", "Instagram@dungeontrain", "https://www.instagram.com/dungeontrain"),
        new Social("x", "X@dungeontraining", "https://x.com/dungeontraining"),
        new Social("threads", "Threads@dungeontrain", "https://www.threads.com/@dungeontrain"),
        new Social("bluesky", "Bluesky@dungeon.training", "https://bsky.app/profile/dungeon.training"),
        new Social("twitch", "Twitch@dungeontrainmc", "https://www.twitch.tv/dungeontrainmc"),
        new Social("kick", "Kick@dungeontrain", "https://kick.com/dungeontrain"),
        new Social("facebook", "Facebook@dungeontrain", "https://www.facebook.com/100746411470742"),
        new Social("discord", "Discord@dungeontrain", DISCORD_INVITE),
        new Social("bilibili", "Bilibili@BrennanHatton", "https://space.bilibili.com/3707029436762273"));

    /** One label found in a line of text. */
    public record Span(int start, int end, Social social) {}

    private OfficialSocials() {}

    /** The account picked by {@code word} ({@code TikTok}, {@code tiktok}), or null. */
    @Nullable
    public static Social byId(@Nullable String word) {
        if (word == null) return null;
        String w = word.trim().toLowerCase(Locale.ROOT);
        for (Social s : ALL) {
            if (s.id().equals(w)) return s;
        }
        return null;
    }

    /**
     * The accounts {@code words} pick, in list order without repeats; every account when there are none.
     * Null when any word picks nothing.
     */
    @Nullable
    public static List<Social> pick(Collection<String> words) {
        Set<Social> picked = new LinkedHashSet<>();
        for (String w : words) {
            if (w == null || w.isBlank()) continue;
            Social s = byId(w);
            if (s == null) return null;
            picked.add(s);
        }
        if (picked.isEmpty()) return ALL;
        return ALL.stream().filter(picked::contains).toList();
    }

    /** The words after {@code /socials}, split on whitespace. Null when any word picks nothing. */
    @Nullable
    public static List<Social> parse(@Nullable String args) {
        if (args == null || args.isBlank()) return ALL;
        return pick(List.of(args.trim().split("\\s+")));
    }

    /** The plain line for {@code socials}: {@code YouTube@dungeontrain · TikTok@dungeontrain}. */
    public static String line(List<Social> socials) {
        return String.join(SEPARATOR, socials.stream().map(Social::label).toList());
    }

    /** Every id, for the reply to a word that picks nothing. */
    public static String ids() {
        return String.join(", ", ALL.stream().map(Social::id).toList());
    }

    /** Whether {@code text} could hold a label: cheap, for lines that have none. */
    public static boolean mayContain(@Nullable String text) {
        return text != null && text.indexOf('@') >= 0;
    }

    /**
     * Every label in {@code text}, in order: exact case, and not part of a longer word on either side
     * ({@code MyTikTok@dungeontrain} and {@code TikTok@dungeontrainer} are not ours).
     */
    public static List<Span> find(@Nullable String text) {
        if (!mayContain(text)) return List.of();
        List<Span> out = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            Social hit = at(text, i);
            if (hit != null) {
                out.add(new Span(i, i + hit.label().length(), hit));
                i += hit.label().length();
            } else {
                i++;
            }
        }
        return List.copyOf(out);
    }

    @Nullable
    private static Social at(String text, int from) {
        if (from > 0 && isWordChar(text.charAt(from - 1))) return null;
        for (Social s : ALL) {
            String label = s.label();
            int end = from + label.length();
            if (text.startsWith(label, from) && (end == text.length() || !continuesLabel(text, end))) return s;
        }
        return null;
    }

    /** A label ends before anything that could carry on a name: a letter, digit, {@code _}, {@code -}, or {@code .} + letter. */
    private static boolean continuesLabel(String text, int at) {
        char c = text.charAt(at);
        if (isWordChar(c)) return true;
        return c == '.' && at + 1 < text.length() && Character.isLetterOrDigit(text.charAt(at + 1));
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '@' || c == '/';
    }
}
