package games.brennan.dungeontrain.narrative;

import com.google.gson.JsonObject;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Builds the letter a player gets when someone fought a Duel Note against one of their echoes. The
 * prose lives in the starting-book folders {@code duel_won_kill/}, {@code duel_won_friend/} and
 * {@code duel_lost/} (so it is localised like every other book), and is filled with the same tokens
 * as a note story ({@link CursedBookFactory#fill}): {@code %TARGET%} is the player who called the
 * echo, {@code %CARRIAGE%} the carriage it died at, {@code %STORY%} / {@code %GEAR%} /
 * {@code %ENDING%} the duel's encounter journal, told to "you" (the echo's player), and
 * {@code %DAYS%} is always 0.
 *
 * <p>{@code %MESSAGE%} is the duel note's own message (what its signer wrote under the name), one
 * line per line. It is filled after every other token, so nothing the signer wrote is read as a
 * token. With no message, the whole page holding {@code %MESSAGE%} is left out.</p>
 *
 * <p>The letter is a keepable book: no starting-book stamp, so it does not burn when closed.</p>
 */
public final class DuelLetterFactory {

    private DuelLetterFactory() {}

    /** Token for the duel note's message; the page holding it is dropped when there is none. */
    static final String MESSAGE_TOKEN = "%MESSAGE%";

    /** The message a preview letter carries, so the page can be seen. */
    public static final List<String> STUB_MESSAGE = List.of("You took my sword.", "I want it back.");

    /** The folder a duel outcome's letter comes from, or empty for an outcome this build does not know. */
    public static Optional<StartingBookContext> contextFor(String outcome) {
        if (outcome == null) return Optional.empty();
        return switch (outcome) {
            case "duel_won_kill" -> Optional.of(StartingBookContext.DUEL_WON_KILL);
            case "duel_won_friend" -> Optional.of(StartingBookContext.DUEL_WON_FRIEND);
            case "duel_lost" -> Optional.of(StartingBookContext.DUEL_LOST);
            default -> Optional.empty();
        };
    }

    /** Whether a letter can be written for {@code outcome}: a known outcome with books authored. */
    public static boolean canBuild(String outcome) {
        Optional<StartingBookContext> context = contextFor(outcome);
        return context.isPresent() && !StartingBookRegistry.booksIn(context.get()).isEmpty();
    }

    /** The relay outcome a duel-letter folder tells (for previews). */
    public static String outcomeOf(StartingBookContext context) {
        return switch (context) {
            case DUEL_WON_KILL -> "duel_won_kill";
            case DUEL_WON_FRIEND -> "duel_won_friend";
            case DUEL_LOST -> "duel_lost";
            default -> "";
        };
    }

    /**
     * The letter for one settled duel, or empty when its outcome is unknown or its folder has no
     * books. {@code encounter} is the relay's journal object (null when none was reported).
     */
    public static Optional<ItemStack> build(String authorName, int carriage, String outcome,
                                            JsonObject encounter, List<String> message, long seed) {
        Optional<StartingBookContext> context = contextFor(outcome);
        if (context.isEmpty()) return Optional.empty();
        List<RandomBookFile> endings = usable(context.get());
        if (endings.isEmpty()) return Optional.empty();
        RandomBookFile book = pick(endings, seed, 0x0D0E1L);
        int variant = Math.floorMod(StartingBookFactory.mix(seed, 0x0D0E2L), book.variants().size());
        String body = compose(opening(seed), book.variants().get(variant));
        CursedStoryPool.Story story = story(authorName, carriage, outcome, encounter);
        RandomBookFile titled = new RandomBookFile(book.id(), CursedBookFactory.fill(book.title(), story),
            book.author(), book.generation(), book.weight(), book.variants());
        String filled = withMessage(CursedBookFactory.fill(body, story), message);
        return Optional.of(StartingBookFactory.buildUnstampedBook(titled, filled, variant));
    }

    /**
     * One of the shared openings ({@code duel_opening/}), chosen apart from the ending so every
     * outcome draws on all of them; empty when none is authored, and the ending then stands alone.
     */
    private static String opening(long seed) {
        List<RandomBookFile> openings = usable(StartingBookContext.DUEL_OPENING);
        if (openings.isEmpty()) return "";
        RandomBookFile book = pick(openings, seed, 0x0D0E3L);
        return book.variants().get(Math.floorMod(StartingBookFactory.mix(seed, 0x0D0E4L), book.variants().size()));
    }

    /** Opening, then ending, a page apart. Package-private for tests. */
    static String compose(String opening, String ending) {
        if (opening == null || opening.isBlank()) return ending;
        return opening + "\n%PAGE%\n" + ending;
    }

    /**
     * Put {@code message} where {@link #MESSAGE_TOKEN} stands, or, with no message, leave out every
     * page that holds the token. A {@code %PAGE%} the signer wrote is defused so it cannot break the
     * letter's pages. Package-private for tests.
     */
    static String withMessage(String body, List<String> message) {
        List<String> lines = new ArrayList<>();
        if (message != null) {
            for (String line : message) {
                if (line == null || line.isBlank()) continue;
                lines.add(line.trim().replace("%PAGE%", "PAGE"));
            }
        }
        if (!lines.isEmpty()) return body.replace(MESSAGE_TOKEN, String.join("\n", lines));
        if (!body.contains(MESSAGE_TOKEN)) return body;
        List<String> kept = new ArrayList<>();
        for (String page : StartingBookFactory.PAGE_BREAK.split(body, -1)) {
            if (!page.contains(MESSAGE_TOKEN)) kept.add(page);
        }
        return String.join("\n%PAGE%\n", kept);
    }

    private static List<RandomBookFile> usable(StartingBookContext context) {
        List<RandomBookFile> out = new ArrayList<>();
        for (RandomBookFile b : StartingBookRegistry.booksIn(context)) {
            if (b.weight() > 0 && !b.variants().isEmpty()) out.add(b);
        }
        return out;
    }

    private static RandomBookFile pick(List<RandomBookFile> books, long seed, long salt) {
        return books.get(Math.floorMod(StartingBookFactory.mix(seed, salt), books.size()));
    }

    /** A note story shaped from the duel, so the shared narrative tells it. Package-private for tests. */
    static CursedStoryPool.Story story(String authorName, int carriage, String outcome, JsonObject encounter) {
        CursedStoryPool.Encounter enc = null;
        if (encounter != null) {
            JsonObject wrap = new JsonObject();
            wrap.add("encounter", encounter);
            enc = CursedStoryPool.parseEncounter(wrap);
        }
        // The bare-outcome fallback ending, in the note story's own vocabulary.
        String legacy = switch (outcome == null ? "" : outcome) {
            case "duel_won_kill" -> "target_killed_echo";
            case "duel_lost" -> "echo_killed_target";
            default -> "";
        };
        return new CursedStoryPool.Story(0, authorName, carriage, 0L, 0L, legacy, enc, NoteKind.DEATH);
    }

    /** A plausible journal for previewing each folder. */
    public static JsonObject stubEncounter(StartingBookContext context) {
        JsonObject o = new JsonObject();
        com.google.gson.JsonArray beats = new com.google.gson.JsonArray();
        for (String b : context == StartingBookContext.DUEL_WON_FRIEND
                ? List.of("SPAWNED", "MET", "EYE_CONTACT", "GAVE_GIFT", "GAVE_GIFT")
                : List.of("SPAWNED", "MET", "PLAYER_STRUCK_ECHO", "ECHO_STRUCK_PLAYER")) {
            beats.add(b);
        }
        o.add("beats", beats);
        com.google.gson.JsonArray items = new com.google.gson.JsonArray();
        items.add("a diamond sword");
        o.add("items", items);
        o.add("acquired", new com.google.gson.JsonArray());
        o.addProperty("end", switch (context) {
            case DUEL_WON_KILL -> "ECHO_SLAIN_BY_YOU";
            case DUEL_LOST -> "YOU_SLAIN_BY_ECHO";
            default -> "";
        });
        o.addProperty("sec", 61);
        return o;
    }
}
