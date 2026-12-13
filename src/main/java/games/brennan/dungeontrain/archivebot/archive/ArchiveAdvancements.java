package games.brennan.dungeontrain.archivebot.archive;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.Collection;

/**
 * One Enchiridion advancement per Archive Bot program ({@code dungeon_train/archive_<program id>}), earned
 * by the {@code gameplay_action} {@link #actionId}. Granted when a program unlocks, and again for every
 * unlocked program each time the player opens an Archive Bot, so unlocks from before the advancements
 * existed (or merged from the relay) catch up. Vanilla dedupes the repeats.
 */
public final class ArchiveAdvancements {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Prefix of the action ids: {@code archive_unlock_<program id>}. */
    public static final String ACTION_PREFIX = "archive_unlock_";

    private ArchiveAdvancements() {}

    public static String actionId(ArchiveProgram program) {
        return ACTION_PREFIX + program.id();
    }

    /** Fire the advancement of each program in {@code programs}. No-throw. */
    public static void grant(ServerPlayer player, Collection<ArchiveProgram> programs) {
        try {
            for (ArchiveProgram p : programs) {
                ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, actionId(p));
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Archive: unlock advancement grant failed: {}", e.toString());
        }
    }
}
