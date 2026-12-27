package games.brennan.dungeontrain.client.links;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.client.ClientOptionsTab;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ChatLinksTest {

    @ParameterizedTest
    @DisplayName("our addresses link, the sentence's punctuation left out")
    @CsvSource(delimiter = '|', value = {
        "dungeon.training | dungeon.training | https://dungeon.training",
        "see https://dungeon.training/perks/ now | https://dungeon.training/perks/ | https://dungeon.training/perks/",
        "http://dungeon.training/items | http://dungeon.training/items | https://dungeon.training/items",
        "www.dungeon.training/live | www.dungeon.training/live | https://www.dungeon.training/live",
        "Dungeon.Training/Perks | Dungeon.Training/Perks | https://dungeon.training/Perks",
        "it's on dungeon.training. | dungeon.training | https://dungeon.training",
        "dungeon.training: look | dungeon.training | https://dungeon.training",
        "(dungeon.training/perks) | dungeon.training/perks | https://dungeon.training/perks",
        "dungeon.training/a_(b)! | dungeon.training/a_(b) | https://dungeon.training/a_(b)",
        "[dungeon.training/perks] | dungeon.training/perks | https://dungeon.training/perks",
        "dungeon.training/update?v=2#top, ok | dungeon.training/update?v=2#top | https://dungeon.training/update?v=2#top",
        "photos.dungeon.training/x | photos.dungeon.training/x | https://photos.dungeon.training/x",
        "brennan.games/dungeontrain | brennan.games/dungeontrain | https://brennan.games/dungeontrain",
        "https://www.brennanhatton.com | https://www.brennanhatton.com | https://www.brennanhatton.com",
        "see https://modrinth.com/mod/dungeon-train/versions. | https://modrinth.com/mod/dungeon-train/versions | https://modrinth.com/mod/dungeon-train/versions",
        "modrinth.com/modpack/bEFyz3ji | modrinth.com/modpack/bEFyz3ji | https://modrinth.com/modpack/bEFyz3ji",
        "www.curseforge.com/minecraft/mc-mods/keep-trim/files | www.curseforge.com/minecraft/mc-mods/keep-trim/files | https://www.curseforge.com/minecraft/mc-mods/keep-trim/files",
        "https://www.curseforge.com/minecraft/modpacks/dungeon-train | https://www.curseforge.com/minecraft/modpacks/dungeon-train | https://www.curseforge.com/minecraft/modpacks/dungeon-train",
        "https://www.curseforge.com/projects/1556213 | https://www.curseforge.com/projects/1556213 | https://www.curseforge.com/projects/1556213",
        "去dungeon.training看 | dungeon.training | https://dungeon.training"})
    void links(String text, String shown, String url) {
        List<ChatLinks.Span> spans = ChatLinks.find(text);
        assertEquals(1, spans.size());
        assertEquals(shown, text.substring(spans.get(0).start(), spans.get(0).end()));
        assertEquals(url, spans.get(0).url());
    }

    @ParameterizedTest
    @DisplayName("look-alikes, other sites and broken addresses stay plain")
    @ValueSource(strings = {
        "dungeon.training.evil.com", "https://dungeon.training.evil.com/perks", "notdungeon.training",
        "my-dungeon.training", "https://dungeon.training@evil.com", "https://dungeon.training:pw@evil.com",
        "dungeon.training:8080/x", "evil.com/dungeon.training", "https://evil.com/?u=dungeon.training",
        "me@dungeon.training", "dungeon.training-free.com", "dungeon-training",
        "dungeon.trainings", "dungeon training", "https://example.com", "dungeon.training/%zz", "",
        "brennan.games.evil.com", "notbrennan.games", "brennanhatton.community", "modrinth.com", "curseforge.com",
        "https://modrinth.com/mod/sodium", "https://modrinth.com/user/dungeon-train", "modrinth.com/mod/dungeon-train-fake",
        "modrinth.com/mod/dungeon-train/../sodium", "modrinth.com/mod/dungeon-train/%2e%2e/sodium", "modrinth.com/mod//dungeon-train",
        "cdn.modrinth.com/mod/dungeon-train", "https://modrinth.com.evil.com/mod/dungeon-train",
        "https://www.curseforge.com/minecraft/mc-mods/sodium", "https://www.curseforge.com/minecraft/modpacks/keep-trim",
        "https://www.curseforge.com/projects/394468"})
    void staysPlain(String text) {
        assertEquals(List.of(), ChatLinks.find(text));
    }

    @Test
    @DisplayName("two in one line, in order; null has none")
    void several() {
        assertEquals(List.of("https://dungeon.training/a", "https://dungeon.training/b"),
            ChatLinks.find("dungeon.training/a or dungeon.training/b?").stream().map(ChatLinks.Span::url).toList());
        assertEquals(List.of(), ChatLinks.find(null));
    }

    @Test
    @DisplayName("every setting in the list links by its path in words; a tab alone works")
    void settings() throws IOException {
        JsonObject mod = JsonParser.parseString(Files.readString(
            RepoPaths.resources().resolve("assets/dungeontrain/options_catalog.json"))).getAsJsonObject()
            .getAsJsonArray("mods").get(0).getAsJsonObject();
        for (ClientOptionsTab tab : ClientOptionsTab.values()) {
            if (tab == ClientOptionsTab.SEARCH) continue; // no settings of its own to link to
            JsonObject named = mod.getAsJsonArray("tabs").get(tab.ordinal()).getAsJsonObject();
            String path = SettingsPath.PREFIX + named.get("name").getAsString();
            assertLinks(path, new SettingsPath.Target(tab, null));
            List<ClientOptionsTab.Row> rows = SettingsPath.settings(tab);
            for (int i = 0; i < rows.size(); i++) {
                String name = named.getAsJsonArray("settings").get(i).getAsJsonObject().get("name").getAsString();
                assertLinks(path + " / " + name, new SettingsPath.Target(tab, rows.get(i)));
            }
        }
    }

    private static void assertLinks(String path, SettingsPath.Target target) {
        assertEquals(List.of(new ChatLinks.Span(4, 4 + path.length(), null, target)), ChatLinks.find("try " + path + ", ok"));
    }

    @Test
    @DisplayName("a setting this build doesn't know links its tab; an unknown tab or part of a word links nothing")
    void unknownSettings() {
        ChatLinks.Span tab = ChatLinks.find("Options / Dungeon Train / General / Not A Setting").get(0);
        assertEquals(new SettingsPath.Target(ClientOptionsTab.GENERAL, null), tab.setting());
        for (String text : List.of("Options / Dungeon Train / Nope", "Options / Dungeon Train / Generalist", "Options / Dungeon Train / ", "Options / Dungeon Train")) {
            assertEquals(List.of(), ChatLinks.find(text), text);
        }
    }

    @Test
    @DisplayName("a setting and an address in one line both link, in order")
    void both() {
        List<ChatLinks.Span> spans = ChatLinks.find("Options / Dungeon Train / General, see dungeon.training/faq");
        assertEquals(2, spans.size());
        assertNull(spans.get(0).url());
        assertEquals("https://dungeon.training/faq", spans.get(1).url());
    }

    @Test
    @DisplayName("/socials labels link to their own accounts, beside our addresses, never overlapping")
    void socials() {
        String text = "Bluesky@dungeon.training · TikTok@dungeontrain on dungeon.training";
        List<ChatLinks.Span> spans = ChatLinks.find(text);
        assertEquals(3, spans.size());
        assertEquals("https://bsky.app/profile/dungeon.training", spans.get(0).url());
        assertEquals("Bluesky@dungeon.training", text.substring(spans.get(0).start(), spans.get(0).end()));
        assertEquals("https://www.tiktok.com/@dungeontrain", spans.get(1).url());
        assertEquals("https://dungeon.training", spans.get(2).url());
    }

    @Test
    @DisplayName("a look-alike social label stays plain")
    void socialLookAlike() {
        assertEquals(List.of(), ChatLinks.find("TikTok@evil and tiktok@dungeontrain"));
    }
}
