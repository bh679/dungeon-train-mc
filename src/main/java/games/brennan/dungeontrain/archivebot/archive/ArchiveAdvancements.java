package games.brennan.dungeontrain.archivebot.archive;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.Collection;
import java.util.List;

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

    /**
     * How many books printed from My Reads earn each print advancement ({@code dungeon_train/archive_printed},
     * {@code _5}, {@code _20}), fired by {@link #printActionId}. Every print is a copy of a book on the
     * player's read list, so these are "print a book you have read".
     */
    public static final List<Integer> PRINT_THRESHOLDS = List.of(1, 5, 20);

    /** Prefix of the print action ids: {@code archive_printed_<threshold>}. */
    public static final String PRINT_ACTION_PREFIX = "archive_printed_";

    public static String printActionId(int threshold) {
        return PRINT_ACTION_PREFIX + threshold;
    }

    /** The thresholds {@code printed} books have reached, smallest first. */
    public static List<Integer> reachedThresholds(int printed) {
        return PRINT_THRESHOLDS.stream().filter(t -> printed >= t).toList();
    }

    /**
     * Fire the print advancement of every threshold {@code printed} has reached. Called after each print and
     * on every bot open, so counts from before these advancements existed (or merged from the relay) catch
     * up. Vanilla dedupes the repeats. No-throw.
     */
    public static void grantPrints(ServerPlayer player, int printed) {
        try {
            for (int t : reachedThresholds(printed)) {
                ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, printActionId(t));
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Archive: print advancement grant failed: {}", e.toString());
        }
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
