package games.brennan.dungeontrain.advancement;

import games.brennan.dungeontrain.chat.ChatClick;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The {@code [+N]} an earn's vanilla chat line gets on the earner's own client: how many advancements
 * that earn just revealed (shown on their advancement screen for the first time, not yet earned), with
 * their names in its hover tooltip.
 *
 * <p>Which advancements became visible is decided by the server's own visibility pass (vanilla plus
 * {@code AdvancementVisibilityEvaluatorMixin}); the client reads the newly visible set off the update
 * packet, for the tabs the player has switched on, and re-draws the "has made the advancement" line
 * already in chat — see {@code games.brennan.dungeontrain.client.AdvancementRevealClient}. A whole tab
 * appearing adds a clickable {@code [+Tab]} per tab ({@link #tabSuffixes}).</p>
 */
public final class AdvancementReveal {

    /** Names listed in the tooltip before the rest collapse into "+N more". */
    public static final int MAX_NAMED = 10;

    /** Vanilla's "%s has made the advancement %s" family: {@code .task}, {@code .goal}, {@code .challenge}. */
    static final String VANILLA_LINE_PREFIX = "chat.type.advancement.";

    // Not a plural family: neither key states a count in words, so ".one"/".other" suffixes would only
    // trip PluralRules' per-locale key validation.
    static final String KEY_HEADER = "chat.dungeontrain.advancement_revealed_header";
    static final String KEY_MORE = "chat.dungeontrain.advancement_revealed_more";
    static final String KEY_TAB = "chat.dungeontrain.advancement_new_tab";

    private AdvancementReveal() {}

    /**
     * The revealed advancements among {@code newlyVisible}, sorted by title: not yet earned (an earned
     * hidden advancement turning visible is not a reveal) and with a title (recipe advancements have none).
     */
    public static <T> List<T> select(Collection<T> newlyVisible, Predicate<T> isDone,
                                     Function<T, Optional<String>> title) {
        List<T> revealed = new ArrayList<>();
        for (T node : newlyVisible) {
            if (!isDone.test(node) && title.apply(node).isPresent()) revealed.add(node);
        }
        revealed.sort(Comparator.comparing((T node) -> title.apply(node).orElse("")));
        return revealed;
    }

    /** Grey {@code " [+N]"} with the revealed {@code titles} in its tooltip; empty when nothing was revealed. */
    public static Optional<Component> suffix(List<Component> titles) {
        if (titles.isEmpty()) return Optional.empty();
        Style style = Style.EMPTY.withColor(ChatFormatting.GRAY)
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, tooltip(titles)));
        return Optional.of(Component.literal(" [+" + titles.size() + "]").withStyle(style));
    }

    /** "Revealed" in grey, then one white title per line, past {@link #MAX_NAMED} a "+N more". */
    static Component tooltip(List<Component> titles) {
        MutableComponent text = Component.translatable(KEY_HEADER).withStyle(ChatFormatting.GRAY);
        int shown = Math.min(titles.size(), MAX_NAMED);
        for (int i = 0; i < shown; i++) {
            text.append("\n").append(titles.get(i).copy().withStyle(ChatFormatting.WHITE));
        }
        if (titles.size() > shown) {
            text.append("\n").append(Component.translatable(KEY_MORE, titles.size() - shown).withStyle(ChatFormatting.GRAY));
        }
        return text;
    }

    /** A copy of {@code line} with {@code suffixes} on the end, in order; {@code line} itself is left as it was. */
    public static Component withSuffix(Component line, List<Component> suffixes) {
        MutableComponent out = line.copy();
        for (Component suffix : suffixes) out.append(suffix);
        return out;
    }

    /**
     * Is {@code line} vanilla's "{@code playerName} has made the advancement [X]" for one of
     * {@code earnedNames} (the bracketed names, as {@code Advancement#name} prints them)? Looks at the
     * line and its direct children, since some chat mods wrap system lines (timestamps, heads).
     */
    public static boolean isOwnAdvancementLine(Component line, String playerName, Set<String> earnedNames) {
        if (matches(line, playerName, earnedNames)) return true;
        for (Component child : line.getSiblings()) {
            if (matches(child, playerName, earnedNames)) return true;
        }
        return false;
    }

    private static boolean matches(Component part, String playerName, Set<String> earnedNames) {
        if (!(part.getContents() instanceof TranslatableContents t)) return false;
        if (!t.getKey().startsWith(VANILLA_LINE_PREFIX)) return false;
        Object[] args = t.getArgs();
        if (args.length < 2) return false;
        return playerName.equals(argString(args[0])) && earnedNames.contains(argString(args[1]));
    }

    private static String argString(Object arg) {
        return arg instanceof Component c ? c.getString() : String.valueOf(arg);
    }

    /** A tab that just appeared: its root advancement's id and the name its tab shows. */
    public record TabRef(ResourceLocation rootId, Component name) {}

    /** The chat click that opens the advancements screen on a tab: {@code adv-tab/<namespace>/<path...>}. */
    public static final String OPEN_TAB_ACTION = "adv-tab";

    /**
     * One grey {@code " [+Tab]"} per new tab: hovering names the tab, clicking opens the advancements
     * screen on it ({@link #OPEN_TAB_ACTION}). Empty when no tab appeared.
     */
    public static List<Component> tabSuffixes(List<TabRef> tabs) {
        List<Component> out = new ArrayList<>(tabs.size());
        for (TabRef tab : tabs) {
            Style style = Style.EMPTY.withColor(ChatFormatting.GRAY)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, tab.name().copy().withStyle(ChatFormatting.WHITE)))
                .withClickEvent(ChatClick.event(openTabSegments(tab.rootId())));
            out.add(Component.literal(" [").append(Component.translatable(KEY_TAB)).append("]").withStyle(style));
        }
        return out;
    }

    /** {@code adv-tab}, the namespace, then the path split on '/' (a chat-click segment can't hold one). */
    static String[] openTabSegments(ResourceLocation rootId) {
        List<String> segments = new ArrayList<>();
        segments.add(OPEN_TAB_ACTION);
        segments.add(rootId.getNamespace());
        segments.addAll(List.of(rootId.getPath().split("/")));
        return segments.toArray(String[]::new);
    }

    /** The root id an {@link #OPEN_TAB_ACTION} click carries (its arguments, action stripped); null when malformed. */
    @Nullable
    public static ResourceLocation openTabRoot(List<String> args) {
        if (args.size() < 2) return null;
        return ResourceLocation.tryBuild(args.get(0), String.join("/", args.subList(1, args.size())));
    }
}
