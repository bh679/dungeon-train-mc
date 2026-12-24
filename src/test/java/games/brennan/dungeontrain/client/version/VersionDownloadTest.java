package games.brennan.dungeontrain.client.version;

import games.brennan.dungeontrain.client.version.LauncherDetector.Source;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The "Get v…" button goes to the host's exact version where the site has a page for one. */
final class VersionDownloadTest {

    @Test
    void modrinthHasAPagePerVersionNamedWithTheV() {
        assertEquals("https://modrinth.com/mod/dungeon-train/version/v0.2792.0",
            VersionDownload.url(Source.MODRINTH, "0.2792.0"));
    }

    @Test
    void githubHasAReleasePerTag() {
        assertEquals("https://github.com/bh679/dungeon-train-mc/releases/tag/v0.2792.0",
            VersionDownload.url(Source.GITHUB, "0.2792.0"));
    }

    @Test
    void curseforgeGetsTheFileList() {
        assertEquals("https://www.curseforge.com/minecraft/mc-mods/dungeon-train/files/all",
            VersionDownload.url(Source.CURSEFORGE, "0.2792.0"));
    }
}
