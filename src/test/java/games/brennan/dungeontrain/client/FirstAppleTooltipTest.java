package games.brennan.dungeontrain.client;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a Cosmic Apple's hover text says to a player who has never eaten one. */
final class FirstAppleTooltipTest {

    @Test
    @DisplayName("only the apple's own line changes, and it keeps its place and colour")
    void swapsOnlyTheUsualLine() {
        Component name = Component.translatable("item.dungeontrain.cosmic_apple");
        Component other = Component.literal("another mod's line");
        List<Component> tooltip = new ArrayList<>(List.of(name,
            Component.translatable(FirstAppleTooltip.USUAL_KEY).withStyle(ChatFormatting.GRAY), other));

        FirstAppleTooltip.explain(tooltip);

        assertEquals(List.of(name,
            Component.translatable(FirstAppleTooltip.FIRST_KEY).withStyle(ChatFormatting.GRAY), other), tooltip);
    }

    @Test
    @DisplayName("the bigger apples keep their own line")
    void biggerApplesUntouched() {
        List<Component> tooltip = new ArrayList<>(List.of(
            Component.translatable("item.dungeontrain.celestial_bite.tooltip"),
            Component.translatable("item.dungeontrain.violet_core.tooltip")));
        List<Component> before = List.copyOf(tooltip);

        FirstAppleTooltip.explain(tooltip);

        assertEquals(before, tooltip);
    }
}
