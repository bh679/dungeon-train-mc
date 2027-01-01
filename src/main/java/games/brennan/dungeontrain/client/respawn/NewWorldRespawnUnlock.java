package games.brennan.dungeontrain.client.respawn;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.SeenOnceMarker;
import games.brennan.dungeontrain.player.ImmediateRespawnMode;
import games.brennan.dungeontrain.portal.tribute.TributeRoomStore;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * Skipping the tribute room ({@link ImmediateRespawnMode#NEW_WORLD}) is offered only to a player who has been
 * in theirs: until then they can't know what they would skip. A room of their own saved on this computer counts
 * too, for everyone who visited before visits were remembered.
 */
public final class NewWorldRespawnUnlock {

    private static final Logger LOGGER = LogUtils.getLogger();

    private NewWorldRespawnUnlock() {}

    public static boolean unlocked() {
        if (!SeenOnceMarker.tributeRoom().isFirstEver()) return true;
        UUID self = Minecraft.getInstance().getUser().getProfileId();
        return hasOwnRoom(TributeRoomStore.directory(), TributeRoomStore.dashless(self));
    }

    /** The choices the button goes through, in order. */
    static List<ImmediateRespawnMode> choices(boolean unlocked) {
        return unlocked
            ? List.of(ImmediateRespawnMode.values())
            : List.of(ImmediateRespawnMode.OFF, ImmediateRespawnMode.TRIBUTE_ROOM);
    }

    /** Whether {@code dir} holds a room saved by {@code owner}, under any difficulty. Others' rooms are kept there too. */
    static boolean hasOwnRoom(Path dir, String owner) {
        if (!Files.isDirectory(dir)) return false;
        try (DirectoryStream<Path> rooms = Files.newDirectoryStream(dir, owner + ".*nbt")) {
            return rooms.iterator().hasNext();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't look for a saved tribute room in {}: {}", dir, e.toString());
            return false;
        }
    }
}
