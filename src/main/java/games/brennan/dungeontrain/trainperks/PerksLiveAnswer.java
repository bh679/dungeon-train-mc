package games.brennan.dungeontrain.trainperks;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.VersionInfo;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The relay's last answer on whether this version has perks, kept on disk so it holds offline. Only a yes is
 * kept; a no clears it, and no answer at all leaves things as they were. Never answered reads no.
 */
final class PerksLiveAnswer {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String FILE_NAME = "dungeontrain-live-switches.json";
    /** Dev builds only: {@code -Ddungeontrain.perkslive=true|false} answers without the relay. */
    static final String DEV_OVERRIDE_PROPERTY = "dungeontrain.perkslive";

    private static volatile boolean yes;
    private static volatile boolean loaded;

    private PerksLiveAnswer() {}

    static boolean isYes() {
        Boolean forced = devOverride();
        if (forced != null) return forced;
        if (!loaded) load(defaultFile(), VersionInfo.VERSION);
        return yes;
    }

    /** The relay answered for this version. */
    static void accept(boolean live) {
        accept(live, defaultFile(), VersionInfo.VERSION);
    }

    static synchronized void accept(boolean live, Path file, String version) {
        boolean write = !live || !loaded || !yes; // a no always clears the file, which an older jar may not have counted
        yes = live;
        loaded = true;
        if (write) save(live, file, version);
    }

    /** Read the kept answer once. It counts for the version it was given to and newer ones, never an older jar. */
    static synchronized void load(Path file, String version) {
        if (loaded) return;
        loaded = true;
        if (file == null || !Files.exists(file)) return;
        try {
            yes = keptYes(Files.readString(file, StandardCharsets.UTF_8), version);
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] live switches: could not read {}: {}", file, e.toString());
        }
    }

    /** Does the kept file say yes for {@code version}? False for anything unreadable. */
    static boolean keptYes(String json, String version) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) return false;
            JsonObject o = root.getAsJsonObject();
            return o.has("perksSince") && compare(version, o.get("perksSince").getAsString()) >= 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Compare two {@code x.y.z} versions by number. Throws {@link NumberFormatException} on anything else. */
    private static int compare(String a, String b) {
        String[] x = a.split("[-+]")[0].split("\\.");
        String[] y = b.split("[-+]")[0].split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = Integer.compare(i < x.length ? Integer.parseInt(x[i]) : 0, i < y.length ? Integer.parseInt(y[i]) : 0);
            if (d != 0) return d;
        }
        return 0;
    }

    private static void save(boolean live, Path file, String version) {
        if (file == null) return;
        try {
            if (!live) {
                Files.deleteIfExists(file);
                return;
            }
            JsonObject o = new JsonObject();
            o.addProperty("perksSince", version);
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, o.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] live switches: could not write {}: {}", file, e.toString());
        }
    }

    static Boolean devOverride() {
        String v = System.getProperty(DEV_OVERRIDE_PROPERTY);
        if (v == null || v.isBlank() || !DungeonTrain.isDevBuild()) return null;
        return Boolean.parseBoolean(v.trim());
    }

    private static Path defaultFile() {
        try {
            return FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
        } catch (Throwable t) {
            return null; // a unit test: no game folder
        }
    }

    /** Unit tests only: forget everything; {@code answer} null leaves the file to be read again. */
    static synchronized void resetForTests(Boolean answer) {
        yes = answer != null && answer;
        loaded = answer != null;
    }
}
