package games.brennan.dungeontrain.client.perks.feature;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The crafting slot's range replaces only Durability Tooltip's number, in the lines that mod builds. */
class CraftLevelStatsTooltipTest {

    private static final String HINT_KEY = "durabilitytooltip.info.numbers.durability_hint";
    private static final String RANGE = "250 → 305";

    /** The mod's number for an unworn item, as its {@code TooltipStyle.NUMBERS} makes it. */
    private static MutableComponent number() {
        return Component.translatable(CraftLevelStatsTooltip.FULL_DURABILITY_KEY,
            Component.literal("250").withStyle(ChatFormatting.GREEN)).withStyle(ChatFormatting.GRAY);
    }

    private static MutableComponent rangeNumber() {
        return Component.translatable(CraftLevelStatsTooltip.FULL_DURABILITY_KEY,
            Component.literal(RANGE).withStyle(ChatFormatting.GREEN)).withStyle(ChatFormatting.GRAY);
    }

    @Test
    void replacesTheNumberInsideTheHint() {
        Component line = Component.translatable(HINT_KEY, number()).withStyle(ChatFormatting.GRAY);
        Component expected = Component.translatable(HINT_KEY, rangeNumber()).withStyle(ChatFormatting.GRAY);
        assertEquals(expected, CraftLevelStatsTooltip.rewriteDurability(line, RANGE));
        // The original line is left as it was.
        assertEquals(number(), ((TranslatableContents) line.getContents()).getArgs()[0]);
    }

    @Test
    void replacesTheNumberWithTheHintOff() {
        assertEquals(rangeNumber(), CraftLevelStatsTooltip.rewriteDurability(number(), RANGE));
    }

    @Test
    void leavesOtherLinesAlone() {
        assertNull(CraftLevelStatsTooltip.rewriteDurability(Component.literal("Iron Sword"), RANGE));
        assertNull(CraftLevelStatsTooltip.rewriteDurability(Component.translatable("item.durability", 200, 250), RANGE));
        assertNull(CraftLevelStatsTooltip.rewriteDurability(
            Component.translatable("durabilitytooltip.info.text.durability_hint",
                Component.translatable("durabilitytooltip.info.text.full_durability")), RANGE));
    }
}
