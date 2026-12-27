package games.brennan.dungeontrain.echo;

import games.brennan.dungeontrain.discord.DiscordMarkdown;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a finished {@link EchoEncounter} into the Discord story — a title and a short third-person
 * narrative woven from the ordered beats plus the terminal {@link EndReason}. Pure string logic
 * (no Minecraft types), so it is unit-testable without a game bootstrap, like
 * {@code util.SecondPersonDeathMessage}.
 *
 * <p>The feed is public, so everything is third person: the player by name, the echo as "the echo".
 * The opener (the spawn) and the closer (the outcome) bracket the middle beats, which are joined into
 * one flowing paragraph in the order they happened.</p>
 *
 * <p>Every player-supplied piece (names, item names, the chat line) goes through
 * {@link DiscordMarkdown#escape} so a name like {@code ashy_} can't underline the rest of the post.</p>
 */
final class EchoEncounterFormat {

    private EchoEncounterFormat() {}

    /** Embed title, e.g. "👁 Brennan met the echo of Steve". */
    static String title(String playerName, String sourceName) {
        return "👁 " + DiscordMarkdown.escape(playerName) + " met the echo of " + DiscordMarkdown.escape(sourceName);
    }

    /** The full story body: opener · the beats · closer, separated by blank lines. */
    static String story(String rawPlayerName, EchoEncounter enc, EndReason reason) {
        String playerName = DiscordMarkdown.escape(rawPlayerName);
        String source = DiscordMarkdown.escape(enc.sourceName);
        StringBuilder out = new StringBuilder();
        out.append(opener(playerName, source, enc));

        String items = items(enc);
        if (items != null) {
            out.append(' ').append(items);
        }

        // The action paragraph: the beats and any gear claimed along the way, read as one flow.
        List<String> action = new ArrayList<>();
        String middle = middle(playerName, enc);
        if (!middle.isEmpty()) {
            action.add(middle);
        }
        String acquired = acquired(enc);
        if (acquired != null) {
            action.add(acquired);
        }
        if (!action.isEmpty()) {
            out.append("\n\n").append(String.join(" ", action));
        }

        out.append("\n\n").append(closer(playerName, source, enc, reason));
        return out.toString();
    }

    private static String opener(String playerName, String source, EchoEncounter enc) {
        String where = enc.sourceCarriage >= 0
                ? " — a soul lost around carriage " + enc.sourceCarriage
                : "";
        return "A remote echo of " + source + where
                + " stepped aboard " + playerName + "'s train.";
    }

    /**
     * One sentence naming the echo's most notable gear (already rendered with stats/enchants/trim),
     * or {@code null} when it carried nothing worth mentioning. Sits right after the opener as
     * scene-setting before the action.
     */
    private static String items(EchoEncounter enc) {
        List<String> items = enc.bestItems.stream().map(DiscordMarkdown::escape).toList();
        if (items.isEmpty()) {
            return null;
        }
        if (items.size() == 1) {
            return "It still bore " + items.get(0) + ".";
        }
        return "It still bore " + items.get(0) + " and " + items.get(1) + ".";
    }

    /**
     * One sentence naming the gear the echo bettered its kit with during the ride (already rendered
     * with stats/enchants/trim), or {@code null} when it gained nothing. Reads as escalation after
     * the beats.
     */
    private static String acquired(EchoEncounter enc) {
        List<String> gained = enc.acquiredItems.stream().map(DiscordMarkdown::escape).toList();
        if (gained.isEmpty()) {
            return null;
        }
        if (gained.size() == 1) {
            return "Along the way it claimed " + gained.get(0) + ".";
        }
        String last = gained.get(gained.size() - 1);
        String rest = String.join(", ", gained.subList(0, gained.size() - 1));
        return "Along the way it claimed " + rest + ", and then " + last + ".";
    }

    /** The middle beats (everything but SPAWNED), each as a sentence, joined into one paragraph. */
    private static String middle(String playerName, EchoEncounter enc) {
        List<String> lines = new ArrayList<>();
        for (EchoEvent beat : enc.beats()) {
            String s = beat == EchoEvent.CHAT ? chat(playerName, enc) : sentence(beat, playerName);
            if (s != null) {
                lines.add(s);
            }
        }
        return String.join(" ", lines);
    }

    /**
     * The chat beat: quotes the player's words when contents are shown, else just notes they spoke.
     * The include/withhold decision is made server-side at capture (random, or forced to note-only by
     * the recent-dev-contact privacy guard) and baked into {@link EchoEncounter#chatLine}.
     */
    private static String chat(String playerName, EchoEncounter enc) {
        if (enc.chatLine != null) {
            return playerName + " spoke up: “" + DiscordMarkdown.escape(enc.chatLine) + "”";
        }
        return playerName + " spoke as the echo listened.";
    }

    /** One sentence per middle beat; {@code null} for beats handled by the opener/closer. */
    private static String sentence(EchoEvent beat, String playerName) {
        return switch (beat) {
            case SPAWNED -> null; // the opener
            case MET -> "They crossed paths.";
            case EYE_CONTACT -> "Their eyes met across the carriage.";
            case PLAYER_CROUCHED -> playerName + " bowed low in greeting.";
            case ECHO_CROUCHED -> "The echo bowed back.";
            case PLAYER_STRUCK_ECHO -> playerName + " drew steel and struck the echo.";
            case ECHO_STRUCK_PLAYER -> "The echo struck back.";
            case GAVE_GIFT -> playerName + " pressed a gift into its hands.";
            case RECEIVED_GIFT -> "The echo offered a gift in return.";
            case CHAT -> null; // rendered by chat() — needs the dynamic message line

            case PUSHED_OFF_TRAIN -> playerName + " shoved it from the carriage.";
            case FELL_OFF_TRAIN -> "It lost its footing and slipped from the train.";
        };
    }

    private static String closer(String playerName, String source, EchoEncounter enc, EndReason reason) {
        return switch (reason) {
            case ECHO_SLAIN_BY_YOU -> "And there, by " + playerName + "'s " + killedWith(enc)
                    + ", the echo of " + source + " fell once more.";
            case ECHO_SLAIN -> "The echo of " + source + " fell.";
            case YOU_SLAIN_BY_ECHO -> "The echo of " + source + " struck " + playerName + " down.";
            case YOU_DIED -> playerName + " fell, and the echo of " + source + " wandered on.";
            case LEFT_BEHIND -> "The train rolled on, and the echo of " + source + " was left behind.";
            case WANDERED_OFF -> "The echo of " + source + " wandered on down the train, out of sight.";
        };
    }

    /** The weapon that finished the echo ("Netherite Sword"), or "hand" for a bare-handed or weaponless kill. */
    private static String killedWith(EchoEncounter enc) {
        return enc.killWeapon != null ? DiscordMarkdown.escape(enc.killWeapon) : "hand";
    }
}
