package games.brennan.dungeontrain.narrative;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;

import java.util.List;

/**
 * Broadcast line shown the moment a Duel Note's echo stands up to meet the one who called it. The
 * sibling of {@link DeathNoteSpawnMessage} and {@link LoveNoteSpawnMessage}, in the same shape: a pool
 * of one-liners picked at random, styled for chat. {@code %s} is the echo's player, {@code %2$s} the
 * duel's signer.
 */
public final class DuelNoteSpawnMessage {

    private DuelNoteSpawnMessage() {}

    private static final List<String> LINES = List.of(
        "%s's echo was called out by %s, and it came.",
        "An echo of %s stands up to answer %s's note.",
        "%2$s named %1$s. The echo is here to settle it.",
        "The echo of %s has read %s's note, and waits.",
        "%s's echo will not ride again unless it wins. %s has come to see to that.",
        "A duel is owed. %s's echo has come to collect it from %s.",
        "%s's echo was resting. %s woke it.",
        "Somewhere ahead, %s's echo turns to face %s.",
        "%2$s called for %1$s. Only the echo answered.",
        "The echo of %s steps out of the dark to meet %s."
    );

    /** How many distinct lines exist (for tests + callers). */
    public static int variantCount() {
        return LINES.size();
    }

    /** Format line {@code index}. Blank names read "someone". Package-private for tests. */
    static String lineFor(int index, String echoName, String authorName) {
        String echo = (echoName == null || echoName.isBlank()) ? "someone" : echoName;
        String author = (authorName == null || authorName.isBlank()) ? "someone" : authorName;
        return String.format(LINES.get(index), echo, author);
    }

    /** A random arrival announcement, styled gold for chat. */
    public static Component random(RandomSource rng, String echoName, String authorName) {
        return Component.literal(lineFor(rng.nextInt(LINES.size()), echoName, authorName))
                .withStyle(ChatFormatting.GOLD);
    }
}
