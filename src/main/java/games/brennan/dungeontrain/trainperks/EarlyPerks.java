package games.brennan.dungeontrain.trainperks;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Players on this computer who have perks in their live runs before the launch: an approved perks tester who
 * held Shift on New World ({@code client.DevQuickWorldHandler}). From that run on, every world of theirs has
 * perks as if they had launched ({@link PerksLaunch}), so a nap, "Board anew" and a reopened world keep them.
 * Kept on disk and never taken back: the relay's "not yet" doesn't count for them.
 *
 * <p>Free of client-only imports: the server side of an integrated game reads it.</p>
 */
public final class EarlyPerks {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String FILE_NAME = "dungeontrain-early-perks.json";
    private static final String PLAYERS = "players";

    /** Null until the file has been read. */
    private static Set<UUID> players;
    /** The save folder of the world being made to start perks early; null for none. */
    private static String armedWorld;
    /** Who plays on this client, for the menus, where no server runs. */
    private static UUID localPlayer;

    private EarlyPerks() {}

    /** The new world saved as {@code levelId} starts its owner's perks; null when the next world doesn't. */
    public static synchronized void arm(String levelId) {
        armedWorld = levelId;
    }

    public static synchronized void setLocalPlayer(UUID player) {
        localPlayer = player;
    }

    /** Can perks start early at all? Not while a dev build is told to keep them off. */
    public static boolean allowed() {
        return !Boolean.FALSE.equals(PerksLiveAnswer.devOverride());
    }

    /** Does the player of this client have perks early? */
    static synchronized boolean isLocalPlayerIn() {
        return localPlayer != null && allowed() && load(defaultFile()).contains(localPlayer);
    }

    /**
     * World {@code levelId} of {@code owner} is starting: does it have perks early? Starts them for the owner
     * when it is the world they were armed for. A dedicated server has no owner, so never.
     */
    static boolean onWorldStart(String levelId, UUID owner) {
        return onWorldStart(levelId, owner, defaultFile());
    }

    static synchronized boolean onWorldStart(String levelId, UUID owner, Path file) {
        boolean starts = armedWorld != null && armedWorld.equals(levelId);
        armedWorld = null;
        if (owner == null || !allowed()) return false;
        Set<UUID> known = load(file);
        if (known.contains(owner)) return true;
        if (!starts) return false;
        players = Stream.concat(known.stream(), Stream.of(owner)).collect(Collectors.toUnmodifiableSet());
        save(players, file);
        LOGGER.info("[DungeonTrain] perks start early for {}", owner);
        return true;
    }

    private static Set<UUID> load(Path file) {
        if (players == null) players = read(file);
        return players;
    }

    /** Nobody when the file is missing or damaged. */
    private static Set<UUID> read(Path file) {
        if (file == null || !Files.exists(file)) return Set.of();
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            Set<UUID> ids = new HashSet<>();
            for (JsonElement id : root.getAsJsonArray(PLAYERS)) ids.add(UUID.fromString(id.getAsString()));
            return Set.copyOf(ids);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] could not read {}: {}", file, e.toString());
            return Set.of();
        }
    }

    private static void save(Set<UUID> ids, Path file) {
        if (file == null) return;
        try {
            JsonArray list = new JsonArray();
            ids.stream().map(UUID::toString).sorted().forEach(list::add);
            JsonObject root = new JsonObject();
            root.add(PLAYERS, list);
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, root.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] could not write {}: {}", file, e.toString());
        }
    }

    private static Path defaultFile() {
        try {
            return FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
        } catch (Throwable t) {
            return null; // a unit test: no game folder
        }
    }

    /** Unit tests only: forget everything, so the file is read again. */
    static synchronized void resetForTests() {
        players = null;
        armedWorld = null;
        localPlayer = null;
    }
}
