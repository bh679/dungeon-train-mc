package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.moderation.CompiledWords;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static games.brennan.dungeontrain.client.live.StreamableScreens.shown;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which menus a Live Eye stream may show: listed ones, and never while the player types into them. */
class StreamableScreensTest {

    private static final String SCREEN = "net.minecraft.client.gui.screens.Screen";
    private static final String CONTAINER = "net.minecraft.client.gui.screens.inventory.AbstractContainerScreen";

    private static Set<String> line(String... names) {
        return Set.of(names);
    }

    @Test
    void inventoriesPauseAndAdvancementsAreShown() {
        assertTrue(shown(line("net.minecraft.client.gui.screens.inventory.InventoryScreen", CONTAINER, SCREEN), false));
        assertTrue(shown(line("some.mod.BackpackScreen", CONTAINER, SCREEN), false));
        assertTrue(shown(line("net.minecraft.client.gui.screens.PauseScreen", SCREEN), false));
        assertTrue(shown(line("net.minecraft.client.gui.screens.advancements.AdvancementsScreen", SCREEN), false));
        assertTrue(shown(line("betteradvancements.common.gui.BetterAdvancementsScreen", SCREEN), false));
    }

    @Test
    void typingScreensAndUnknownScreensAreNot() {
        assertFalse(shown(line("net.minecraft.client.gui.screens.ChatScreen", SCREEN), false));
        assertFalse(shown(line("net.minecraft.client.gui.screens.inventory.SignEditScreen", SCREEN), false));
        assertFalse(shown(line("net.minecraft.client.gui.screens.inventory.CommandBlockEditScreen", SCREEN), false));
        assertFalse(shown(line("some.mod.AccountScreen", SCREEN), false));
    }

    @Test
    void theAnvilIsShownUnlessItsNameIsNotClean() {
        Set<String> anvil = line("net.minecraft.client.gui.screens.inventory.AnvilScreen",
            "net.minecraft.client.gui.screens.inventory.ItemCombinerScreen", CONTAINER, SCREEN);
        assertTrue(shown(anvil, false));
        assertFalse(shown(anvil, true));
    }

    @Test
    void anItemNameIsCleanUnlessTheFilterWouldMaskIt() {
        assertTrue(StreamableScreens.cleanName(""));
        assertTrue(StreamableScreens.cleanName("Diamond Pickaxe"));
        assertFalse(StreamableScreens.cleanName("fuck"), "a one-word name counts, with nothing after it");
        assertFalse(StreamableScreens.cleanName("https://example.com/x"));
    }

    @Test
    void thePerksMenuIsShown() {
        // The class itself, so a rename or a move fails here rather than dropping it off the stream.
        Set<String> perks = StreamableScreens.lineage(games.brennan.dungeonperks.client.perks.PerksScreen.class);
        assertTrue(shown(perks, false));
    }

    @Test
    void booksPhotosAndAlbumsAreShown() {
        String view = "net.minecraft.client.gui.screens.inventory.BookViewScreen";
        String photo = "io.github.mortuusars.exposure.client.gui.screen.PhotographScreen";
        String albumView = "io.github.mortuusars.exposure.client.gui.screen.album.AlbumViewScreen";
        assertTrue(shown(line(view, SCREEN), false));
        assertTrue(shown(line("net.minecraft.client.gui.screens.inventory.LecternScreen", view, SCREEN), false));
        assertTrue(shown(line(StreamableScreens.BOOK_EDIT, SCREEN), false));
        assertTrue(shown(line(photo, SCREEN), false));
        assertTrue(shown(line("io.github.mortuusars.exposure.client.gui.screen.album.ChildPhotographScreen", photo, SCREEN), false));
        assertTrue(shown(line("io.github.mortuusars.exposure.client.gui.screen.album.AlbumScreen", CONTAINER, SCREEN), false));
        assertTrue(shown(line(albumView, SCREEN), false));
        assertTrue(shown(line("io.github.mortuusars.exposure.client.gui.screen.album.LecternAlbumScreen", albumView, SCREEN), false));
    }

    @Test
    void albumSigningAndUnfilteredWritingAreNot() {
        assertFalse(shown(line("io.github.mortuusars.exposure.client.gui.screen.album.AlbumSigningScreen", SCREEN), false));
        assertFalse(shown(line("io.github.mortuusars.exposure.client.gui.screen.album.AlbumScreen", CONTAINER, SCREEN), true));
        assertFalse(shown(line(StreamableScreens.BOOK_EDIT, SCREEN), true));
    }

    @Test
    void aListedMenuIsNotShownWhileTyping() {
        assertFalse(shown(line(CONTAINER, SCREEN), true));
        assertFalse(shown(line("net.minecraft.client.gui.screens.PauseScreen", SCREEN), true));
    }

    @Test
    void theArchiveBotMenuIsShownUntilThePlayerTypes() {
        // The class itself, so a rename or a move fails here rather than dropping it off the stream.
        Set<String> bot = StreamableScreens.lineage(games.brennan.dungeontrain.client.archivebot.ArchiveBotScreen.class);
        assertTrue(shown(bot, false));
        assertFalse(shown(bot, true));
    }

    @Test
    void lineageWalksSuperclasses() {
        Set<String> names = StreamableScreens.lineage(java.util.ArrayList.class);
        assertTrue(names.contains("java.util.AbstractList"));
        assertTrue(names.contains("java.lang.Object"));
        assertEquals("java.util.ArrayList", names.iterator().next());
    }

    @Test
    void theDiscordLinkScreenNeverGoesOut() {
        // It shows a link code large: a viewer could spend it first.
        assertFalse(shown(line("games.brennan.dungeontrain.client.credits.DiscordLinkScreen", SCREEN), false));
    }

    @Test
    void aNewWordListIsAskedAboutTheSameNameAgain() {
        CompiledWords before = CompiledWords.EMPTY;
        CompiledWords after = new CompiledWords(java.util.List.of("gloopy"), java.util.List.of(), java.util.List.of(),
            java.util.List.of(), java.util.List.of());
        assertTrue(StreamableScreens.cleanName("gloopy", before, before));
        assertTrue(StreamableScreens.cleanName("gloopy", before, before));
        assertFalse(StreamableScreens.cleanName("gloopy", after, before), "a word the relay just added");
        assertFalse(StreamableScreens.cleanName("gloopy", before, after), "a mild word counts too");
        assertTrue(StreamableScreens.cleanName("gloopy", before, before));
        assertTrue(StreamableScreens.cleanName("Pickaxe", after, before));
        assertFalse(StreamableScreens.cleanName("gloopy", after, before));
    }
}
