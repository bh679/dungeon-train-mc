package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.player.DifficultyPartition;
import games.brennan.dungeontrain.portal.tribute.TributeRoomKeys;
import games.brennan.dungeontrain.portal.tribute.TributeRoomStore;
import games.brennan.dungeonperks.perks.PerksGate;
import net.minecraft.client.Minecraft;
import net.minecraft.world.Difficulty;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * Whether the title screen offers the way straight into the tribute room. Only to a player who has a room
 * saved for the kind of run they would start next, so nobody's first visit begins at the menu, and never
 * while New World reads Reboard: a run that is waiting comes first. Client-only.
 */
final class TributeRoomMenuAccess {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TributeRoomMenuAccess() {}

    /** The rule itself. Pure. */
    static boolean shows(boolean perksOn, boolean hasRoom, boolean reboardWaiting) {
        return perksOn && hasRoom && !reboardWaiting;
    }

    /** The room a run started now would show ({@link TributeRoomKeys}): Free Play's, else its difficulty's. Pure. */
    static String nextRoomKey(boolean freePlay, Difficulty difficulty) {
        return freePlay ? TributeRoomKeys.FREE_PLAY : DifficultyPartition.keyFor(difficulty);
    }

    /**
     * The answer for the title screen as it is now. Reads config files and at most one room file, so it is
     * asked once per visit to the screen, not per frame.
     *
     * @param reboardWaiting New World reads Reboard
     */
    static boolean look(boolean reboardWaiting) {
        try {
            if (reboardWaiting || !PerksGate.isOnClient()) return false;
            UUID player = Minecraft.getInstance().getUser().getProfileId();
            if (player == null) return false;
            String key = nextRoomKey(NextRunNap.nextRunFreePlay(), ClientDisplayConfig.getNewRunDifficulty());
            return shows(true, TributeRoomStore.hasRoom(player, key), false);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not work out whether to offer the tribute room; leaving it off.", e);
            return false;
        }
    }
}
