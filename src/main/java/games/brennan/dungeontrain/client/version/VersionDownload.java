package games.brennan.dungeontrain.client.version;

import games.brennan.dungeontrain.client.version.LauncherDetector.Source;

/**
 * Where to get one exact Dungeon Train version, for the player who has to match a host. Pure.
 *
 * <p>Modrinth and GitHub both have a page per version number. CurseForge addresses files by an id
 * nobody here knows, so it gets the file list, newest first.</p>
 */
public final class VersionDownload {

    static final String MODRINTH = "https://modrinth.com/mod/dungeon-train/version/";
    static final String CURSEFORGE = "https://www.curseforge.com/minecraft/mc-mods/dungeon-train/files/all";
    static final String GITHUB = "https://github.com/bh679/dungeon-train-mc/releases/tag/v";

    private VersionDownload() {}

    public static String url(Source source, String version) {
        return switch (source) {
            case MODRINTH -> MODRINTH + "v" + version;
            case CURSEFORGE -> CURSEFORGE;
            case GITHUB -> GITHUB + version;
        };
    }
}
