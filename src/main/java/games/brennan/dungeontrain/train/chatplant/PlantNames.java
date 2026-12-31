package games.brennan.dungeontrain.train.chatplant;

import games.brennan.dungeontrain.moderation.LiveWordList;
import games.brennan.dungeontrain.moderation.PatternCensor;
import games.brennan.dungeontrain.moderation.TextCensor;

/** The name over a plant, cleaned of colour codes and invisible characters, cut short and with banned words masked. */
public final class PlantNames {

    static final int MAX = 32;

    private PlantNames() {}

    /** What to show for {@code raw}; empty for no name tag. */
    public static String shown(String raw) {
        String plain = raw.replaceAll("\u00A7.?", "").replaceAll("\\p{C}", "").strip();
        String cut = plain.codePointCount(0, plain.length()) <= MAX ? plain
            : plain.substring(0, plain.offsetByCodePoints(0, MAX)).strip();
        String words = TextCensor.censor(cut, LiveWordList.effective(), LiveWordList.mild()).text();
        return PatternCensor.censor(words).text();
    }
}
