package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.SettingsSearch.Group;
import games.brennan.dungeontrain.client.SettingsSearch.Item;
import games.brennan.dungeontrain.client.SettingsSearch.Piece;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the Options screen's Search tab finds, and how it groups and colours it. */
class SettingsSearchTest {

    private static final List<Item<String>> ITEMS = List.of(
            item("engine", "Train", "", "Engine volume\nHow loud the engine plays", "sound, audio, mute"),
            item("view", "Train", "", "Perk view\nHow a cosmic apple shows your perks", "sky, 3d, skill tree"),
            item("live", "Stream", "Broadcast", "Livestreaming\nBroadcast with the headpiece on", "live eye, twitch"),
            item("mic", "Stream", "Microphone", "Mic device\nWhich one", "headset, audio"),
            item("tips", "Performance", "", "Lower your render distance", ""),
            item("tips", "Performance", "", "Turn shaders off for more fps", ""),
            item("live", "Performance", "", "Livestreaming\nBroadcast with the headpiece on", "live eye, twitch"));

    private static Item<String> item(String key, String tab, String section, String text, String tags) {
        return new Item<>(key, tab, section, text, SettingsSearch.tags(List.of(tags)), text.split("\n")[0]);
    }

    private static List<String> found(String query) {
        return SettingsSearch.find(ITEMS, SettingsSearch.words(query)).stream()
                .flatMap(g -> g.items().stream()).map(Item::payload).toList();
    }

    private static List<String> titles(String query) {
        return SettingsSearch.find(ITEMS, SettingsSearch.words(query)).stream().map(Group::title).toList();
    }

    @Test
    @DisplayName("nothing typed finds nothing")
    void blank() {
        assertTrue(found("").isEmpty());
        assertTrue(found("   ").isEmpty());
    }

    @Test
    @DisplayName("names and hints match anywhere, in any case; tags only from the start of a word")
    void textAndTags() {
        assertEquals(List.of("Engine volume"), found("VOLU"));
        assertEquals(List.of("Perk view"), found("cosmic"));
        assertEquals(List.of("Engine volume", "Mic device"), found("audio"));
        assertEquals(List.of("Perk view"), found("tree"), "the second word of a tag");
        assertTrue(found("dio").isEmpty(), "the middle of a tag");
    }

    @Test
    @DisplayName("every typed word must match")
    void allWords() {
        assertEquals(List.of("Mic device"), found("stream audio"));
        assertTrue(found("engine sky").isEmpty());
    }

    @Test
    @DisplayName("a tab's or section's title brings in everything under it")
    void titlesMatch() {
        assertEquals(List.of("Engine volume", "Perk view"), found("train"));
        assertEquals(List.of("Mic device"), found("microphone"));
        assertEquals(List.of("Stream > Microphone"), titles("microphone"));
    }

    @Test
    @DisplayName("a setting on two tabs is found once, under the first")
    void onceEach() {
        assertEquals(List.of("Livestreaming"), found("twitch"));
        assertEquals(List.of("Stream > Broadcast"), titles("twitch"));
    }

    @Test
    @DisplayName("found only through its second tab's title, a shared setting is listed there")
    void secondTabTitle() {
        assertEquals(List.of("Lower your render distance", "Turn shaders off for more fps", "Livestreaming"), found("performance"));
    }

    @Test
    @DisplayName("the lag tips are found line by line")
    void tipLines() {
        assertEquals(List.of("Turn shaders off for more fps"), found("fps"));
    }

    @Test
    @DisplayName("accents and full-width commas don't matter; a language without spaces matches inside a tag")
    void otherLanguages() {
        Item<String> camera = item("c", "Tela", "", "Câmera", "gravação");
        assertTrue(SettingsSearch.matches(camera, SettingsSearch.words("camera")));
        assertTrue(SettingsSearch.matches(camera, SettingsSearch.words("gravacao")));
        assertEquals(List.of("声音", "音量"), SettingsSearch.tags(List.of("声音，音量")));
        assertTrue(SettingsSearch.matches(item("v", "列车", "", "x", "背景音乐"), SettingsSearch.words("音乐")));
    }

    @Test
    @DisplayName("the coloured pieces join back up to the line")
    void pieces() {
        assertEquals(List.of(new Piece("Perk", true), new Piece(" view", false)),
                SettingsSearch.pieces("Perk view", SettingsSearch.words("perk")));
        assertEquals(List.of(new Piece("Câ", true), new Piece("mera", false)),
                SettingsSearch.pieces("Câmera", SettingsSearch.words("ca")));
        String line = "İstanbul ẞtraße";
        assertEquals(line, SettingsSearch.pieces(line, SettingsSearch.words("s a")).stream().map(Piece::text).collect(Collectors.joining()));
        assertTrue(SettingsSearch.pieces("", SettingsSearch.words("a")).isEmpty());
    }

    @Test
    @DisplayName("the Search tab never narrows the others while there is room, and says its word only with room to spare")
    void tabWidths() {
        // 8 other tabs, 60px with the word.
        assertEquals(new OptionsTabBar.Widths(46, 60, true), OptionsTabBar.widths(480, 8, 60));
        assertEquals(new OptionsTabBar.Widths(46, OptionsTabBar.ICON_TAB_W, false), OptionsTabBar.widths(427, 8, 60));
        for (int width = 320; width <= 2000; width++) {
            OptionsTabBar.Widths w = OptionsTabBar.widths(width, 8, 60);
            assertTrue(w.tab() * 8 + w.last() <= width - 28, "fits at " + width);
            assertTrue(w.tab() >= 32, "tabs stay usable at " + width);
        }
    }
}
