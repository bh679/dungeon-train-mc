package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.advancement.ProgressBackup;
import games.brennan.dungeontrain.backup.PlayerProgressSnapshot;
import games.brennan.dungeontrain.net.relay.InventoryRestoreClient.Outcome;
import games.brennan.dungeonperks.perks.PerkProfiles;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/**
 * The progress half of a restore ({@link InventoryRestore}): advancements, half-finished collections and
 * perk unlocks, in every profile the backup holds. It only adds: an advancement the player already has
 * stays as it is, and a perk keeps the higher of its two levels. Server thread.
 */
final class ProgressRestore {

    private static final Logger LOGGER = LogUtils.getLogger();

    private ProgressRestore() {}

    /** Add {@code progress} to {@code player}; {@code outcome} with the counts, or with a reason when it failed. */
    static Outcome apply(ServerPlayer player, PlayerProgressSnapshot progress, Outcome outcome) {
        try {
            int advancements = ProgressBackup.restore(player, progress.advancements());
            // After the advancements: their points pay for the unlocks, and the recount covers both.
            int perks = PerkProfiles.restoreUnlocks(player, progress.perks());
            return outcome.withProgress(advancements, perks);
        } catch (RuntimeException e) {
            // The items are already back; say what didn't make it rather than lose the whole answer.
            LOGGER.error("[DungeonTrain] Progress restore for {} failed", player.getName().getString(), e);
            return outcome.withReason("progress_failed");
        }
    }
}
