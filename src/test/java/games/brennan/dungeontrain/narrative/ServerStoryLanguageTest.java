package games.brennan.dungeontrain.narrative;

import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.config.MultiplayerServerConfig;
import games.brennan.dungeontrain.config.ServerPoliticalFilter;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A dedicated server's story language and political filter must not depend on who is online, or in what order. */
final class ServerStoryLanguageTest {

    @Test
    @DisplayName("The first player's language is kept: nobody who comes first in the list later replaces it")
    void firstPlayerIsKept() {
        ServerStoryLanguageData data = new ServerStoryLanguageData();
        assertEquals("", data.language());
        assertFalse(data.remember(""), "an unknown language is not an answer");
        assertTrue(data.remember("zh_cn"));
        assertFalse(data.remember("de_de"), "the first player died and another now heads the list");
        assertEquals("zh_cn", ServerStoryLanguage.resolve("", data.language()));
        assertTrue(ServerStoryLanguage.filters(ServerPoliticalFilter.AUTO, data.language()));
    }

    @Test
    @DisplayName("The kept language survives a restart")
    void survivesRestart() {
        ServerStoryLanguageData data = new ServerStoryLanguageData();
        data.remember("fr_fr");
        ServerStoryLanguageData loaded = ServerStoryLanguageData.load(data.save(new CompoundTag(), null));
        assertEquals("fr_fr", loaded.language());
        assertFalse(loaded.remember("de_de"));
        assertEquals("", ServerStoryLanguageData.load(new CompoundTag()).language());
    }

    @Test
    @DisplayName("The owner's setting beats the kept language")
    void settingWins() {
        assertEquals("ja_jp", ServerStoryLanguage.resolve("ja_jp", "zh_cn"));
        assertEquals("zh_cn", ServerStoryLanguage.resolve(" zh-CN ", "de_de"), "case, dashes and spaces are forgiven");
        assertEquals("en_us", ServerStoryLanguage.resolve("en_gb", "de_de"));
        assertEquals("en_us", ServerStoryLanguage.resolve("en", "de_de"));
    }

    @Test
    @DisplayName("An unknown setting counts as unset")
    void unknownFallsBack() {
        for (String bad : new String[] {"german", "de_dd", "xx_yy", "../../etc", "", "   ", null}) {
            assertEquals("fr_fr", ServerStoryLanguage.resolve(bad, "fr_fr"), String.valueOf(bad));
        }
        assertEquals("", ServerStoryLanguage.resolve("german", ""), "nobody has joined yet");
        assertEquals("", ServerStoryLanguage.resolve("", null));
    }

    @Test
    @DisplayName("ON and OFF hold in every language; AUTO is on for Chinese only")
    void filter() {
        for (String lang : new String[] {"zh_cn", "zh_tw", "en_us", "de_de", ""}) {
            assertTrue(ServerStoryLanguage.filters(ServerPoliticalFilter.ON, lang));
            assertFalse(ServerStoryLanguage.filters(ServerPoliticalFilter.OFF, lang));
            assertEquals(lang.startsWith("zh"), ServerStoryLanguage.filters(ServerPoliticalFilter.AUTO, lang), lang);
        }
    }

    @Test
    @DisplayName("Left alone, a server has no language set and filters by language")
    void defaults() {
        assertEquals("", MultiplayerServerConfig.storyLanguage());
        assertEquals(ServerPoliticalFilter.AUTO, MultiplayerServerConfig.politicalFilter());
    }

    @Test
    @DisplayName("The accepted languages are English plus every language the stories ship in")
    void languagesMatchShippedStories() throws IOException {
        Path root = RepoPaths.resources().resolve("data/dungeontrain/narrative_localizations");
        Set<String> shipped;
        try (Stream<Path> dirs = Files.list(root)) {
            shipped = dirs.filter(Files::isDirectory).map(p -> p.getFileName().toString())
                .collect(Collectors.toCollection(TreeSet::new));
        }
        shipped.add(ServerStoryLanguage.ENGLISH);
        assertEquals(shipped, new TreeSet<>(ServerStoryLanguage.LANGUAGES));
    }
}
