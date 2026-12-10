package games.brennan.dungeontrain.client.localization.glossary;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A translated line that names glossary terms instead of spelling them out, and how to fill it in.
 *
 * <p>A translator who links a line writes {@code Stań na {{drifting_carriage:on}}, aby go zgłosić.}
 * and the game reads it as {@code Stań na dryfującym wagonie, aby go zgłosić.} — with whatever their
 * language's glossary says the "on / in" form of "drifting carriage" is today. Change the glossary
 * once and every linked line follows.</p>
 *
 * <ul>
 *   <li>{@code {{id}}} — the term's Basic form.</li>
 *   <li>{@code {{Id}}} — the same, its first letter capitalised, for the start of a sentence.</li>
 *   <li>{@code {{id:form}}} — one of the forms a language adds (plural, a grammatical case…).</li>
 * </ul>
 *
 * <p>Nothing here ever shows a token raw: a form the language has not filled in falls back to the
 * Basic form, and a term with no words at all reads as its id with spaces. Kept free of Minecraft
 * so it can be tested and shared with the scripts' rules ({@code scripts/localization/glossary.py}
 * implements the same grammar).</p>
 */
public final class TermTemplate {

    /** Term and form ids: lower-case snake case, starting with a letter. */
    static final String ID = "[a-z][a-z0-9_]*";

    private static final Pattern TOKEN =
        Pattern.compile("\\{\\{([a-zA-Z][a-z0-9_]*)(?::(" + ID + "))?}}");

    private TermTemplate() {}

    /**
     * One term reference in a template.
     *
     * @param start       index of the opening {@code {{}
     * @param end         index just past the closing {@code }}}
     * @param termId      the term's id, always lower case
     * @param form        the form id, or {@code ""} for Basic
     * @param capitalised whether the token asked for a capital first letter
     */
    public record Token(int start, int end, String termId, String form, boolean capitalised) {
        /** The token as it would be written for this term and form. */
        public static String write(String termId, String form, boolean capitalised) {
            String id = capitalised && !termId.isEmpty()
                ? Character.toUpperCase(termId.charAt(0)) + termId.substring(1)
                : termId;
            return "{{" + id + (form == null || form.isEmpty() ? "" : ":" + form) + "}}";
        }
    }

    /** The words a template is filled with. */
    @FunctionalInterface
    public interface Words {
        /**
         * The word for one term and form, or null/blank when this language has none. Called with
         * {@code ""} for Basic, and again with {@code ""} when a form comes back empty.
         */
        String word(String termId, String form);
    }

    /** Every term reference in {@code template}, in order. Empty for null or plain text. */
    public static List<Token> tokens(String template) {
        if (template == null || template.indexOf("{{") < 0) {
            return List.of();
        }
        List<Token> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(template);
        while (m.find()) {
            String raw = m.group(1);
            boolean capitalised = Character.isUpperCase(raw.charAt(0));
            String termId = capitalised
                ? Character.toLowerCase(raw.charAt(0)) + raw.substring(1)
                : raw;
            String form = m.group(2) == null ? "" : m.group(2);
            out.add(new Token(m.start(), m.end(), termId, form, capitalised));
        }
        return List.copyOf(out);
    }

    /** Whether {@code text} links at least one term. */
    public static boolean hasTokens(String text) {
        return !tokens(text).isEmpty();
    }

    /** {@code template} with every term reference replaced by its word in {@code words}. */
    public static String fill(String template, Words words) {
        if (template == null) {
            return "";
        }
        List<Token> tokens = tokens(template);
        if (tokens.isEmpty()) {
            return template;
        }
        StringBuilder out = new StringBuilder(template.length() + 16);
        int cursor = 0;
        for (Token token : tokens) {
            out.append(template, cursor, token.start());
            out.append(wordFor(token, words));
            cursor = token.end();
        }
        out.append(template, cursor, template.length());
        return out.toString();
    }

    private static String wordFor(Token token, Words words) {
        String word = words == null ? null : words.word(token.termId(), token.form());
        if (isBlank(word) && !token.form().isEmpty() && words != null) {
            word = words.word(token.termId(), "");
        }
        if (isBlank(word)) {
            word = token.termId().replace('_', ' ');
        }
        return token.capitalised() ? capitalise(word) : word;
    }

    /** {@code word} with its first letter upper-cased; the rest is left as the glossary has it. */
    static String capitalise(String word) {
        if (word.isEmpty()) {
            return word;
        }
        int first = word.codePointAt(0);
        int upper = Character.toUpperCase(first);
        if (upper == first) {
            return word;
        }
        return new StringBuilder(word.length())
            .appendCodePoint(upper)
            .append(word, Character.charCount(first), word.length())
            .toString();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /** Lang key of a term's Basic form. */
    public static String basicKey(String termId) {
        return "term.dungeontrain." + termId;
    }

    /** Lang key of one of a term's forms; {@code ""} is the Basic key. */
    public static String formKey(String termId, String form) {
        return form == null || form.isEmpty()
            ? basicKey(termId)
            : basicKey(termId) + ".form." + form.toLowerCase(Locale.ROOT);
    }
}
