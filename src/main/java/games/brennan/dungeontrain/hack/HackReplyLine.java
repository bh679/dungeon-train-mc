package games.brennan.dungeontrain.hack;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.Optional;

/**
 * Brennan's written reply to a hack report, as one chat line: a gold "Brennan replied:" and his words in
 * white. His words are shown as plain text, never read for formatting codes.
 */
public final class HackReplyLine {

    /** After the verdict line: "Brennan replied:". */
    public static final String REPLY_KEY = "chat.dungeontrain.hack_report.reply";
    /** A reply with no verdict: "Brennan replied to your hack report:". */
    public static final String REPLY_ONLY_KEY = "chat.dungeontrain.hack_report.reply_only";
    /** The relay keeps at most this many characters (hack-reports.js MAX_REPLY). */
    static final int MAX_CHARS = 300;

    private HackReplyLine() {}

    /** The line for {@code outcome}'s message, or empty when it carries none. */
    public static Optional<MutableComponent> of(HackOutcome outcome) {
        if (outcome == null) return Optional.empty();
        String text = clean(outcome.message());
        if (text.isEmpty()) return Optional.empty();
        MutableComponent line = Component.translatable(outcome.isReplyOnly() ? REPLY_ONLY_KEY : REPLY_KEY)
            .withStyle(ChatFormatting.GOLD);
        return Optional.of(line.append(" ").append(Component.literal(text).withStyle(ChatFormatting.WHITE)));
    }

    /** No section signs or control characters, trimmed, at most {@link #MAX_CHARS}. Pure. */
    static String clean(String message) {
        if (message == null) return "";
        String text = message.replace("§", "").replaceAll("\\p{Cntrl}", " ").trim();
        return text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS).trim() : text;
    }
}
