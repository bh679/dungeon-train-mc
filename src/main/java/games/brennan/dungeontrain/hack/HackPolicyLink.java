package games.brennan.dungeontrain.hack;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

/** The public hack policy page and its chat link, shared by every hack-report line. */
public final class HackPolicyLink {

    public static final String URL = "https://dungeon.training/hack-policy/";
    public static final String LABEL_KEY = "chat.dungeontrain.hack_report.policy";

    private HackPolicyLink() {}

    /** Aqua, underlined {@code [Hack policy]} that opens {@link #URL}. */
    public static Component link() {
        return Component.literal("[")
            .append(Component.translatable(LABEL_KEY))
            .append("]")
            .withStyle(s -> s.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, URL))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(URL))));
    }
}
