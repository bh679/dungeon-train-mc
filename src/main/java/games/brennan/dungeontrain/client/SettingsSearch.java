package games.brennan.dungeontrain.client;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What the Options screen's Search tab finds: every typed word must appear in a setting's name or hint, in
 * its tab's or section's title, or at the start of one of its hidden tags ({@code <captionKey>.tags}).
 *
 * <p>Free of Minecraft types, so a headless test can reach it. Case and Latin accents don't matter.</p>
 */
public final class SettingsSearch {

    /**
     * One searchable line. {@code key} says which setting it is: a setting on two tabs is found once.
     * {@code payload} is whatever the caller draws for it.
     */
    public record Item<T>(Object key, String tab, String section, String text, List<String> tags, T payload) {}

    /** The found lines under one title: {@code tab}, or {@code tab > section}. */
    public record Group<T>(String title, List<Item<T>> items) {}

    /** A piece of a drawn line, and whether it is one of the typed words. */
    public record Piece(String text, boolean match) {}

    private static final String TITLE_SEPARATOR = " > ";

    private SettingsSearch() {}

    /** The words of {@code query}, ready to compare; empty when nothing was typed. */
    public static List<String> words(String query) {
        return Arrays.stream(fold(query).trim().split("\\s+")).filter(w -> !w.isEmpty()).distinct().toList();
    }

    /** The tags in one lang value: comma separated, from several values at once (the player's language, then English). */
    public static List<String> tags(Collection<String> values) {
        return values.stream().flatMap(v -> Arrays.stream(v.split("[,،、，]")))
                .map(t -> fold(t).trim()).filter(t -> !t.isEmpty()).distinct().toList();
    }

    /** The lines that match {@code words}, in the order given, grouped under their titles. No words, nothing found. */
    public static <T> List<Group<T>> find(List<Item<T>> items, List<String> words) {
        if (words.isEmpty()) return List.of();
        // Which tab a setting is listed under is settled by its first matching tab, not by its first line.
        Set<Object> done = new HashSet<>();
        List<Group<T>> groups = new ArrayList<>();
        Object current = null;
        String currentTab = null;
        boolean skipping = false;
        for (Item<T> item : items) {
            if (!item.key().equals(current) || !item.tab().equals(currentTab)) {
                current = item.key();
                currentTab = item.tab();
                skipping = done.contains(current);
            }
            if (skipping || !matches(item, words)) continue;
            done.add(current);
            String title = item.section().isEmpty() ? item.tab() : item.tab() + TITLE_SEPARATOR + item.section();
            if (groups.isEmpty() || !groups.get(groups.size() - 1).title().equals(title)) {
                groups.add(new Group<>(title, new ArrayList<>()));
            }
            groups.get(groups.size() - 1).items().add(item);
        }
        return groups.stream().map(g -> new Group<>(g.title(), List.copyOf(g.items()))).toList();
    }

    static boolean matches(Item<?> item, List<String> words) {
        String text = fold(item.text() + "\n" + item.tab() + "\n" + item.section());
        return words.stream().allMatch(w -> text.contains(w) || item.tags().stream().anyMatch(t -> tagHas(t, w)));
    }

    /** At the start of a word of the tag; anywhere in it for a language written without spaces. */
    private static boolean tagHas(String tag, String word) {
        if (word.codePoints().anyMatch(SettingsSearch::unspaced)) return tag.contains(word);
        for (int at = tag.indexOf(word); at >= 0; at = tag.indexOf(word, at + 1)) {
            if (at == 0 || !Character.isLetterOrDigit(tag.charAt(at - 1))) return true;
        }
        return false;
    }

    private static boolean unspaced(int c) {
        Character.UnicodeScript script = Character.UnicodeScript.of(c);
        return switch (script) {
            case HAN, HIRAGANA, KATAKANA, HANGUL, THAI -> true;
            default -> false;
        };
    }

    /** {@code text} cut where the typed words start and end, for colouring. The pieces join up to {@code text}. */
    public static List<Piece> pieces(String text, List<String> words) {
        String folded = fold(text);
        boolean[] hit = new boolean[text.length()];
        for (String word : words) {
            for (int at = folded.indexOf(word); at >= 0; at = folded.indexOf(word, at + 1)) {
                Arrays.fill(hit, at, at + word.length(), true);
            }
        }
        List<Piece> out = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= text.length(); i++) {
            if (i == text.length() || hit[i] != hit[start]) {
                out.add(new Piece(text.substring(start, i), hit[start]));
                start = i;
            }
        }
        return out;
    }

    /** Lower case without Latin accents, one char for each char, so places in it are places in {@code text}. */
    static String fold(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean latin = c >= 0x00C0 && c <= 0x024F || c >= 0x1E00 && c <= 0x1EFF;
            char base = latin ? Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0) : c;
            out.append(String.valueOf(base).toLowerCase(Locale.ROOT).charAt(0));
        }
        return out.toString();
    }
}
