package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.GlobalPlayerStats;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.ReplyUnlockSyncPacket;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * The Reply button exists only for a player who has written a book of their own, in any life.
 *
 * <p>"Written" is whatever counts toward the death screen's books-written tally: a signed community
 * book, a letter, a Death Note or Love Note. Three sources, any one is enough:</p>
 * <ul>
 *   <li>earlier lives: {@link GlobalPlayerStats#totalBooksWritten} (cross-world, added at each death);</li>
 *   <li>this life: the run's {@code booksWrittenCount};</li>
 *   <li>this world's signing advancements, because the run count is in memory only and a relog mid-life
 *       would otherwise lose a book written before it.</li>
 * </ul>
 *
 * <p>The client is told by {@link ReplyUnlockSyncPacket} at login and after each signing;
 * {@link ReplyStart#begin} checks again, so the client's copy is advisory.</p>
 */
public final class ReplyUnlock {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReplyUnlock.class);

    /** DT advancements earned by signing a book that counts as written. */
    static final List<String> SIGNING_ADVANCEMENTS =
        List.of("dungeon_train/signed_shared_book", "dungeon_train/submitted_death_note",
                "dungeon_train/submitted_love_note", "dungeon_train/submitted_duel_note");

    private ReplyUnlock() {}

    /** Pure rule, for tests: any one source is enough. */
    static boolean unlocked(long earlierLivesWritten, int thisLifeWritten, boolean signingAdvancement) {
        return earlierLivesWritten > 0L || thisLifeWritten > 0 || signingAdvancement;
    }

    public static boolean isUnlocked(ServerPlayer player) {
        if (player == null) return false;
        long earlier = GlobalPlayerStats.totalBooksWritten(player.getUUID());
        int thisLife = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).booksWrittenCount();
        // The advancement lookup is the costliest source, so only when the counts say no.
        return unlocked(earlier, thisLife, false) || hasSigningAdvancement(player);
    }

    /** Tell the client whether to show the button. Called at login. */
    public static void sync(ServerPlayer player) {
        if (player == null) return;
        try {
            DungeonTrainNet.sendTo(player, new ReplyUnlockSyncPacket(isUnlocked(player)));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] ReplyUnlock: sync failed for {}: {}", player.getGameProfile().getName(), e.toString());
        }
    }

    /** A book was just written: the button is now there for good. */
    public static void onBookWritten(ServerPlayer player) {
        if (player == null) return;
        try {
            DungeonTrainNet.sendTo(player, new ReplyUnlockSyncPacket(true));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] ReplyUnlock: unlock sync failed: {}", e.toString());
        }
    }

    private static boolean hasSigningAdvancement(ServerPlayer player) {
        var server = player.getServer();
        if (server == null) return false;
        for (String path : SIGNING_ADVANCEMENTS) {
            AdvancementHolder holder = server.getAdvancements()
                .get(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, path));
            if (holder != null && player.getAdvancements().getOrStartProgress(holder).isDone()) return true;
        }
        return false;
    }
}
