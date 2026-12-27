package games.brennan.dungeontrain.advancement;

import games.brennan.dungeontrain.chat.ChatClick;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("AdvancementReveal")
class AdvancementRevealTest {

    private static final Map<String, Optional<String>> TITLES = Map.of(
        "b", Optional.of("Bravo"),
        "a", Optional.of("Alpha"),
        "done", Optional.of("Already earned"),
        "recipe", Optional.empty());

    @Test
    @DisplayName("keeps unearned, titled advancements, sorted by title")
    void selectsUnearnedTitled() {
        List<String> revealed = AdvancementReveal.select(List.of("b", "done", "recipe", "a"),
            Set.of("done")::contains, TITLES::get);
        assertEquals(List.of("a", "b"), revealed);
    }

    @Test
    @DisplayName("nothing revealed means no suffix")
    void emptyMeansNoSuffix() {
        assertTrue(AdvancementReveal.suffix(List.of()).isEmpty());
    }

    @Test
    @DisplayName("suffix is [+N] with the titles in its tooltip")
    void suffixCountsAndHovers() {
        Component suffix = AdvancementReveal.suffix(List.of(Component.literal("A"), Component.literal("B"))).orElseThrow();
        assertEquals(" [+2]", suffix.getString());
        HoverEvent hover = suffix.getStyle().getHoverEvent();
        assertNotNull(hover);
        Component tooltip = hover.getValue(HoverEvent.Action.SHOW_TEXT);
        assertEquals(AdvancementReveal.KEY_HEADER, ((TranslatableContents) tooltip.getContents()).getKey());
        assertTrue(tooltip.getString().endsWith("\nA\nB"), tooltip.getString());
    }

    @Test
    @DisplayName("past the cap, the tooltip's rest collapse into a +N more count")
    void capsNames() {
        List<Component> names = new ArrayList<>();
        for (int i = 0; i < AdvancementReveal.MAX_NAMED + 3; i++) names.add(Component.literal("n" + i));
        Component tooltip = AdvancementReveal.tooltip(names);
        Component more = tooltip.getSiblings().get(tooltip.getSiblings().size() - 1);
        TranslatableContents moreContents = (TranslatableContents) more.getContents();
        assertEquals(AdvancementReveal.KEY_MORE, moreContents.getKey());
        assertEquals(3, moreContents.getArgs()[0]);
        assertEquals(2 * (AdvancementReveal.MAX_NAMED + 1), tooltip.getSiblings().size()); // "\n"+title each, then "\n"+more
    }

    @Test
    @DisplayName("withSuffix copies the line and leaves the original alone")
    void withSuffixCopies() {
        Component line = Component.literal("line");
        Component out = AdvancementReveal.withSuffix(line,
            List.of(Component.literal(" [+1]"), Component.literal(" [+Tab]"), Component.literal(" [+Tab]")));
        assertEquals("line [+1] [+Tab] [+Tab]", out.getString());
        assertEquals("line", line.getString());
    }

    @Test
    @DisplayName("no new tab means no tab suffix")
    void noTabNoSuffix() {
        assertTrue(AdvancementReveal.tabSuffixes(List.of()).isEmpty());
    }

    @Test
    @DisplayName("one [+Tab] per new tab: hover names it, click opens it")
    void tabSuffixPerTab() {
        ResourceLocation dt = ResourceLocation.fromNamespaceAndPath("dungeontrain", "dungeon_train/root");
        ResourceLocation souls = ResourceLocation.fromNamespaceAndPath("dungeontrain", "lost_souls/root");
        List<Component> suffixes = AdvancementReveal.tabSuffixes(List.of(
            new AdvancementReveal.TabRef(dt, Component.literal("Dungeon Train")),
            new AdvancementReveal.TabRef(souls, Component.literal("Lost Souls"))));
        assertEquals(2, suffixes.size());
        Component first = suffixes.get(0);
        assertEquals(AdvancementReveal.KEY_TAB, ((TranslatableContents) first.getSiblings().get(0).getContents()).getKey());
        assertEquals("Dungeon Train", first.getStyle().getHoverEvent().getValue(HoverEvent.Action.SHOW_TEXT).getString());
        ClickEvent click = suffixes.get(1).getStyle().getClickEvent();
        assertNotNull(click);
        List<String> parts = ChatClick.parse(click.getValue());
        assertEquals(AdvancementReveal.OPEN_TAB_ACTION, parts.get(0));
        assertEquals(souls, AdvancementReveal.openTabRoot(parts.subList(1, parts.size())));
    }

    @Test
    @DisplayName("a malformed open-tab click carries no root")
    void openTabRootMalformed() {
        assertNull(AdvancementReveal.openTabRoot(List.of()));
        assertNull(AdvancementReveal.openTabRoot(List.of("dungeontrain")));
    }

    private static Component vanillaLine(String key, String player, String advancement) {
        return Component.translatable(key, Component.literal(player), Component.literal(advancement));
    }

    @Test
    @DisplayName("matches only the player's own vanilla line for an earned advancement")
    void matchesOwnLine() {
        Set<String> earned = Set.of("[Mind the Gap]");
        assertTrue(AdvancementReveal.isOwnAdvancementLine(
            vanillaLine("chat.type.advancement.task", "Brennan", "[Mind the Gap]"), "Brennan", earned));
        assertTrue(AdvancementReveal.isOwnAdvancementLine(
            vanillaLine("chat.type.advancement.challenge", "Brennan", "[Mind the Gap]"), "Brennan", earned));
        assertFalse(AdvancementReveal.isOwnAdvancementLine(
            vanillaLine("chat.type.advancement.task", "Alex", "[Mind the Gap]"), "Brennan", earned));
        assertFalse(AdvancementReveal.isOwnAdvancementLine(
            vanillaLine("chat.type.advancement.task", "Brennan", "[Other]"), "Brennan", earned));
        assertFalse(AdvancementReveal.isOwnAdvancementLine(
            vanillaLine("chat.type.text", "Brennan", "[Mind the Gap]"), "Brennan", earned));
        assertFalse(AdvancementReveal.isOwnAdvancementLine(Component.literal("hi"), "Brennan", earned));
    }

    @Test
    @DisplayName("finds the vanilla line inside a chat-mod wrapper")
    void matchesWrappedLine() {
        Component wrapped = Component.literal("[12:00] ")
            .append(vanillaLine("chat.type.advancement.goal", "Brennan", "[Mind the Gap]"));
        assertTrue(AdvancementReveal.isOwnAdvancementLine(wrapped, "Brennan", Set.of("[Mind the Gap]")));
    }
}
