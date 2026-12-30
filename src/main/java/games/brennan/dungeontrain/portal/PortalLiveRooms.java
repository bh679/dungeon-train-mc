package games.brennan.dungeontrain.portal;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantBlocks;
import games.brennan.dungeontrain.track.variant.TrackVariantStore;
import net.minecraft.core.Vec3i;
import org.slf4j.Logger;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which rooms this world may share with another: marked Live, and fit to be
 * ({@link PortalLiveRoomCheck}).
 *
 * <p>The one question to ask before a room is offered to another world. A room marked Live that is
 * not fit is an ordinary room: it still stamps and plays as one, and the log says once why it was
 * refused.</p>
 */
public final class PortalLiveRooms {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** One answer per room, settings and stamped size: the check reads the whole template. */
    private static final Map<Key, Boolean> ANSWERS = new ConcurrentHashMap<>();

    private record Key(String roomName, String tag, Vec3i stampedSize) {}

    private PortalLiveRooms() {}

    /** Whether a stamped pair's room may be shared with another world. */
    public static boolean isLive(PortalStructure structure) {
        return isLive(structure.roomName(), structure.settings(), structure.roomSize());
    }

    /**
     * Whether this room, stamped at this size, may be shared with another world.
     *
     * @param stampedSize the size this world stamps the room at, which a world with wide carriages
     *                    stretches past the template's own
     */
    public static boolean isLive(String roomName, PortalRoomSettings settings, Vec3i stampedSize) {
        if (!settings.isLive()) return false;
        return ANSWERS.computeIfAbsent(new Key(roomName, settings.toTag(), stampedSize), key -> {
            List<String> problems = problems(roomName, settings, stampedSize);
            if (!problems.isEmpty()) {
                LOGGER.warn("[DungeonTrain] Room {} is marked Live but is not fit to be, so it stays an ordinary room: {}",
                    roomName, String.join("; ", problems));
            }
            return problems.isEmpty();
        });
    }

    /** Why this room cannot be shared, read from its stored template and side file. Empty when it can. */
    public static List<String> problems(String roomName, PortalRoomSettings settings, Vec3i stampedSize) {
        boolean hasVariantCells =
            !TrackVariantBlocks.loadFor(TrackKind.PORTAL_ROOM, roomName, stampedSize).isEmpty();
        return PortalLiveRoomCheck.problems(settings,
            TrackVariantStore.rawTag(TrackKind.PORTAL_ROOM, roomName).orElse(null),
            hasVariantCells, stampedSize);
    }

    /** Forget every answer: a room's template or settings may have been saved since. */
    public static void clearCache() {
        ANSWERS.clear();
    }
}
