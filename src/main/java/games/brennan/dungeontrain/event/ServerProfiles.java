package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.ContentMode;
import games.brennan.dungeontrain.config.MultiplayerServerConfig;
import games.brennan.dungeontrain.net.join.ServerProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * This server's {@link ServerProfile}: what it tells joining players, and the one place the rest of the
 * mod asks "does this machine use the internet" and "is this an Adult or a Kid server".
 *
 * <ul>
 *   <li><b>Dedicated server:</b> the operator's two keys ({@link MultiplayerServerConfig}).</li>
 *   <li><b>Singleplayer or LAN host:</b> the host's own answers, read from their client settings. The
 *       host's stored answer only: an answer they gave for some other server says nothing here.</li>
 * </ul>
 */
public final class ServerProfiles {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String ID_FILE = "dungeontrain_server_id.txt";

    private static final Map<MinecraftServer, String> IDS = new WeakHashMap<>();

    private ServerProfiles() {}

    public static ServerProfile of(MinecraftServer server) {
        return new ServerProfile(serverId(server), internet(server), mode(server));
    }

    /** Whether the machine running this server may use the internet at all. No server: no. */
    public static boolean internet(MinecraftServer server) {
        if (server == null) return false;
        if (server.isDedicatedServer()) return MultiplayerServerConfig.internet();
        return DiscordPresenceClientConfig.isGrantedStored();
    }

    /** The one mode everybody on this server plays in. */
    public static ContentMode mode(MinecraftServer server) {
        if (server != null && !server.isDedicatedServer()) return ClientDisplayConfig.getContentMode();
        return MultiplayerServerConfig.contentMode();
    }

    /**
     * A random id made once and kept with the world, so a player who accepted this server is not asked
     * again, and a different world on the same address is a different server. A world whose file cannot
     * be written gets a new id each start: the player is asked again, nothing worse.
     */
    public static synchronized String serverId(MinecraftServer server) {
        if (server == null) return "";
        return IDS.computeIfAbsent(server, ServerProfiles::loadOrCreateId);
    }

    private static String loadOrCreateId(MinecraftServer server) {
        Path file = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(ID_FILE);
        try {
            if (Files.isRegularFile(file)) {
                String stored = Files.readString(file, StandardCharsets.UTF_8).trim();
                if (isId(stored)) return stored;
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] could not read the server id file, making a new id: {}", e.toString());
        }
        String fresh = UUID.randomUUID().toString();
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, fresh, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] could not save the server id file: {}", e.toString());
        }
        return fresh;
    }

    static boolean isId(String value) {
        if (value == null) return false;
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
