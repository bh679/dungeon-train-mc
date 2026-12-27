package games.brennan.dungeontrain.client.links;

import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds our own addresses in a line of text, with or without {@code https://}: our sites, every subdomain
 * included ({@link #SITES}), and our mod and modpack pages on CurseForge and Modrinth ({@link OwnProjects}).
 * They link in chat ({@link ChatLinks}) and stay readable while a stream is on air ({@code PatternCensor}).
 *
 * <p>The text can come from anyone: the pattern only finds candidates, and the parsed host and path decide.
 * The address is always {@code https}. Pure: no Minecraft on any path.</p>
 */
public final class OwnAddresses {

    private static final Set<String> SITES = Set.of("dungeon.training", "brennan.games", "brennanhatton.com");
    private static final Set<String> CURSEFORGE = Set.of("curseforge.com", "www.curseforge.com", "legacy.curseforge.com");
    private static final Set<String> MODRINTH = Set.of("modrinth.com", "www.modrinth.com");

    /** Every domain the pattern looks for. */
    private static final List<String> DOMAINS =
        List.of("dungeon.training", "brennan.games", "brennanhatton.com", "curseforge.com", "modrinth.com");

    /**
     * One of the domains as a whole host: not the end of a longer word, an email address or another address's
     * path, and not the start of a longer host ({@code dungeon.training.evil.com}) or a user name ({@code …@evil.com}).
     */
    private static final Pattern ADDRESS = Pattern.compile(
        "(?<![A-Za-z0-9._~%+@/\\\\=&?#-])(?:https?://)?((?:[a-z0-9-]+\\.)*(?:"
            + String.join("|", DOMAINS).replace(".", "\\.") + "))"
            + "(?![A-Za-z0-9_@-]|\\.[A-Za-z0-9-]|:[A-Za-z0-9])"
            + "([/?#][A-Za-z0-9\\-._~:/?#@!$&'()*+,;=%]*)?",
        Pattern.CASE_INSENSITIVE);

    /** Punctuation that ends the sentence, not the address. A {@code )} only when it closes nothing inside. */
    private static final String TRAILING = ".,;:!?'*~";

    /** One address: where it sits in the text, and the {@code https} address it opens. */
    public record Span(int start, int end, String url) {}

    private OwnAddresses() {}

    /** Every address of ours in {@code text}, in order. */
    public static List<Span> find(@Nullable String text) {
        if (text == null || !mayContain(text)) return List.of();
        List<Span> out = new ArrayList<>();
        Matcher m = ADDRESS.matcher(text);
        while (m.find()) {
            String path = m.group(2) == null ? "" : trimTrailing(m.group(2));
            String url = "https://" + m.group(1).toLowerCase(Locale.ROOT) + path;
            URI uri = LinkPolicy.parse(url);
            if (uri != null && allowed(uri)) out.add(new Span(m.start(), m.end(1) + path.length(), url));
        }
        return List.copyOf(out);
    }

    /** Whether {@code text} could hold an address: cheap, for lines that have none. */
    static boolean mayContain(String text) {
        if (text.indexOf('.') < 0) return false;
        for (String domain : DOMAINS) {
            for (int i = text.length() - domain.length(); i >= 0; i--) {
                if (text.regionMatches(true, i, domain, 0, domain.length())) return true;
            }
        }
        return false;
    }

    private static boolean allowed(URI uri) {
        String host = uri.getHost();
        for (String site : SITES) {
            if (host.equals(site) || host.endsWith("." + site)) return true;
        }
        List<String> segments = segments(uri.getRawPath());
        if (segments == null) return false;
        return CURSEFORGE.contains(host) ? OwnProjects.curseForge(segments)
            : MODRINTH.contains(host) && OwnProjects.modrinth(segments);
    }

    /** The path's parts, or null when it isn't read plainly: an escape, an empty part or {@code ..} could lead to another project. */
    @Nullable
    private static List<String> segments(@Nullable String path) {
        if (path == null || path.length() < 2 || path.indexOf('%') >= 0) return null;
        String inner = path.substring(1, path.endsWith("/") ? path.length() - 1 : path.length());
        List<String> out = Arrays.asList(inner.split("/", -1));
        return out.contains("") || out.contains(".") || out.contains("..") ? null : out;
    }

    private static String trimTrailing(String path) {
        int end = path.length();
        while (end > 0) {
            char c = path.charAt(end - 1);
            boolean unopened = c == ')' && count(path, end, ')') > count(path, end, '(');
            if (TRAILING.indexOf(c) < 0 && !unopened) break;
            end--;
        }
        return path.substring(0, end);
    }

    private static int count(String s, int end, char wanted) {
        int n = 0;
        for (int i = 0; i < end; i++) {
            if (s.charAt(i) == wanted) n++;
        }
        return n;
    }
}
