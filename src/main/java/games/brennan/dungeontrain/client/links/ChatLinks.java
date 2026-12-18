package games.brennan.dungeontrain.client.links;

import games.brennan.dungeontrain.chat.OfficialSocials;
import games.brennan.dungeontrain.client.live.LiveChatFlip;
import games.brennan.dungeontrain.client.live.LiveOptionsCommand;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What becomes a link in a chat line: our own addresses ({@link OwnAddresses}), the path of an Options
 * setting ({@link SettingsPath}), which opens it, and our social accounts' {@code Platform@handle} labels
 * ({@link OfficialSocials}, what {@code /socials} sends), which open that account. Chat text can come from
 * anyone, so everything else stays text.
 */
public final class ChatLinks {

    /** One link: where it sits in the text, and what it opens: an {@code https} address, or a setting. The other is null. */
    public record Span(int start, int end, @Nullable String url, @Nullable SettingsPath.Target setting) {}

    private ChatLinks() {}

    /** Everything in {@code text} that links, in order. Pure. */
    public static List<Span> find(@Nullable String text) {
        if (text == null || !mayContain(text)) return List.of();
        List<Span> out = new ArrayList<>();
        for (OwnAddresses.Span address : OwnAddresses.find(text)) {
            out.add(new Span(address.start(), address.end(), address.url(), null));
        }
        for (int at = text.indexOf(SettingsPath.PREFIX); at >= 0; at = text.indexOf(SettingsPath.PREFIX, at + 1)) {
            int words = at + SettingsPath.PREFIX.length();
            SettingsPath.Entry setting = SettingsPath.at(text, words);
            if (setting != null) out.add(new Span(at, words + setting.words().length(), null, setting.target()));
        }
        for (OfficialSocials.Span social : OfficialSocials.find(text)) {
            out.add(new Span(social.start(), social.end(), socialUrl(social.social()), null));
        }
        out.sort(Comparator.comparingInt(Span::start));
        return withoutOverlaps(out);
    }

    /** A social's address; Discord's is the invite the relay keeps current ({@link OfficialLinks#discord()}). */
    private static String socialUrl(OfficialSocials.Social social) {
        return "discord".equals(social.id()) ? OfficialLinks.discord() : social.url();
    }

    /** The spans in order, each one that starts inside an earlier one dropped (no kind should ever hold another). */
    private static List<Span> withoutOverlaps(List<Span> sorted) {
        List<Span> out = new ArrayList<>(sorted.size());
        int end = -1;
        for (Span span : sorted) {
            if (span.start() < end) continue;
            out.add(span);
            end = span.end();
        }
        return List.copyOf(out);
    }

    /** Whether {@code text} could hold a link: cheap, for lines that have none. */
    public static boolean mayContain(String text) {
        return text.contains(SettingsPath.PREFIX) || OwnAddresses.mayContain(text) || OfficialSocials.mayContain(text);
    }

    /**
     * Whether text in {@code style} may become a link: it has no click of its own. A translated Live line's
     * click-to-flip gives way, on the address alone; the rest of the line still flips.
     */
    public static boolean linkable(Style style) {
        return style.getClickEvent() == null || LiveChatFlip.isFlip(style.getClickEvent());
    }

    /** {@code span} of {@code text} as a link, over {@code style}. A hover already there (a translation's original) is kept. */
    public static MutableComponent component(Span span, String text, Style style) {
        if (span.setting() != null) {
            return LiveOptionsCommand.settingLink(span.setting().tab(), span.setting().row(), style);
        }
        Style link = style.withColor(ChatFormatting.AQUA).withUnderlined(true)
            .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, span.url()));
        return Component.literal(text.substring(span.start(), span.end())).withStyle(style.getHoverEvent() != null ? link
            : link.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(span.url()))));
    }
}
