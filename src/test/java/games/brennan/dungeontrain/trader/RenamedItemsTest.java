package games.brennan.dungeontrain.trader;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.trader.RenamedItems.Mark.CLEAR;
import static games.brennan.dungeontrain.trader.RenamedItems.Mark.KEEP;
import static games.brennan.dungeontrain.trader.RenamedItems.Mark.STAMP;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the anvil does with the "renamed by" mark ({@link RenamedItems#decide}). */
final class RenamedItemsTest {

    @Test
    void namingAnUnnamedItemStamps() {
        assertEquals(STAMP, RenamedItems.decide(Component.literal("Grandpa's Sword"), null));
    }

    @Test
    void renamingAGeneratedNameStamps() {
        assertEquals(STAMP, RenamedItems.decide(Component.literal("Grandpa's Sword"), Component.literal("Ashen Blade of Dusk")));
    }

    @Test
    void repairingWithTheNameUnchangedKeeps() {
        assertEquals(KEEP, RenamedItems.decide(Component.literal("Ashen Blade of Dusk"), Component.literal("Ashen Blade of Dusk")));
    }

    @Test
    void clearingTheNameClears() {
        assertEquals(CLEAR, RenamedItems.decide(null, Component.literal("Grandpa's Sword")));
    }

    @Test
    void noNameEitherSideClears() {
        assertEquals(CLEAR, RenamedItems.decide(null, null));
    }
}
