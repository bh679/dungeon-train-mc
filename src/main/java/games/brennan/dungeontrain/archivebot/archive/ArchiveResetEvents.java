package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeonperks.perks.item.CosmicAppleItem;
import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerkBalances;
import games.brennan.dungeonperks.perks.PerkPoints;
import games.brennan.dungeonperks.perks.PerkSpend;
import games.brennan.dungeonperks.perks.PerkRegistry;
import games.brennan.dungeonperks.perks.PerkTree;
import games.brennan.dungeonperks.perks.PerkTreeLoader;
import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.backup.PlayerBackupEvents;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The server side of the Reset perks program: what a hand-over counts for, booking the reset, and the reset
 * itself when the player dies. Free Play
 * and Test mode ({@link RunIntegrity#isOffRecord}) can neither pay nor reset: the price is saved outside the
 * world, so items spawned there would pay for a real reset.
 */
public final class ArchiveResetEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    private ArchiveResetEvents() {}

    /** Advancement Points {@code player} has spent on unlocks. */
    private static int used(ServerPlayer player) {
        return PerkSpend.unlockSpent(player);
    }

    /** Whether hand-overs from {@code player} count: the program is unlocked and this run is on the record. */
    private static boolean counts(ServerPlayer player, ArchiveRecord record) {
        return record.programs().contains(ArchiveProgram.RESET_PERKS) && !RunIntegrity.isOffRecord(player);
    }

    /** {@code record} with its list rolled for the points used now; unchanged until the program is unlocked. */
    static ArchiveRecord ready(ServerPlayer player, ArchiveRecord record) {
        if (!counts(player, record)) return record;
        return record.withResetPrice(record.reset().withSlotsFor(used(player), player.getRandom()));
    }

    /** The Reset perks page for {@code player}. */
    static ArchiveState.Reset view(ServerPlayer player, ArchiveRecord record) {
        int used = used(player);
        ArchiveResetPrice price = record.reset();
        int need = ArchiveResetPrice.applesFor(used);
        return new ArchiveState.Reset(used, Math.min(price.apples(), need), need, price.booksDone(used),
            ArchiveResetPrice.booksFor(used), price.lines(used), RunIntegrity.isOffRecord(player), price.booked(),
            price.apples(), price.reversals());
    }

    /** The first line of the list {@code held} fits that still wants some; empty when there is none. */
    static Optional<ArchiveResetItem> lineFor(ServerPlayer player, ArchiveRecord record, ItemStack held) {
        if (!counts(player, record)) return Optional.empty();
        int used = used(player);
        return ArchiveResetBooks.fits(held, player.getName().getString()).stream()
            .filter(item -> record.reset().wanted(item, used) > 0).findFirst();
    }

    /** Whether the list asks for {@code held}. Saves any slots it had to roll, so the hand-over sees the same list. */
    public static boolean wants(ServerPlayer player, ItemStack held) {
        ArchiveRecord record = ArchiveStore.save(player.getUUID(), ready(player, ArchiveStore.read(player.getUUID())));
        return lineFor(player, record, held).isPresent();
    }

    /** How many of {@code held} its line still takes, up to the whole stack. */
    static int takes(ServerPlayer player, ArchiveRecord record, ItemStack held) {
        return lineFor(player, record, held)
            .map(item -> Math.min(held.getCount(), record.reset().wanted(item, used(player)))).orElse(0);
    }

    /** {@code record} with {@code n} of {@code held} counted on its line. */
    static ArchiveRecord withHandedIn(ServerPlayer player, ArchiveRecord record, ItemStack held, int n) {
        return lineFor(player, record, held)
            .map(item -> record.withResetPrice(record.reset().withItem(item, n, used(player)))).orElse(record);
    }

    /**
     * How many of {@code held}, a stack of perk apples each counting as {@code value} Cosmic Apples, a bot
     * takes from {@code player}: just enough to cover what the price still wants, or one when it unlocks the
     * program. The last one may count for more than is owed; the extra stays on the price. 0 when the bot has
     * no use for them.
     */
    static int applesTaken(ArchiveRecord record, boolean offRecord, int used, int held, int value) {
        if (offRecord || held <= 0 || value <= 0) return 0;
        boolean open = record.programs().contains(ArchiveProgram.RESET_PERKS);
        boolean ready = ArchiveLadder.state(ArchiveProgram.RESET_PERKS, record.programs()) == ArchiveLadder.State.READY;
        if (!open && !ready) return 0;
        int wanted = record.reset().applesWanted(used);
        int owed = open ? wanted : Math.max(1, wanted);
        return Math.min(held, (owed + value - 1) / value);
    }

    /** {@link #applesTaken} for {@code player} now. */
    static int applesTaken(ServerPlayer player, ArchiveRecord record, ItemStack held) {
        return applesTaken(record, RunIntegrity.isOffRecord(player), used(player), held.getCount(), appleValue(held));
    }

    /** How many Cosmic Apples one of {@code held} counts as: the points it gives. 0 for anything else. */
    static int appleValue(ItemStack held) {
        return held.getItem() instanceof CosmicAppleItem apple ? Math.max(0, apple.points()) : 0;
    }

    /** Cosmic Apples {@code player} still owes for a reset they can pay for; 0 when there is no such reset. */
    public static int applesOwed(ServerPlayer player) {
        ArchiveRecord record = ArchiveStore.read(player.getUUID());
        return counts(player, record) ? record.reset().applesWanted(used(player)) : 0;
    }

    /**
     * Book a perk reset, if the whole price is paid. The price is spent now; the perks and this life's
     * active points stay as they are until the player dies ({@link #applyBooked}). Resetting on the spot
     * would cost the rest of the life: Dungeon Perks unlocks only after death, and a new life empties the
     * active balance (Brennan, 2026-12-24).
     *
     * @return true when the reset was booked
     */
    static boolean book(ServerPlayer player) {
        if (!canBook(player.isAlive(), TributeRoomVisitSessions.isVisiting(player.getUUID()))) return false;
        int used = used(player);
        Optional<ArchiveRecord> booked =
            bookedRecord(ArchiveStore.read(player.getUUID()), RunIntegrity.isOffRecord(player), used);
        if (booked.isEmpty()) return false;
        ArchiveStore.save(player.getUUID(), booked.get());
        PlayerBackupEvents.progressChanged(player);
        LOGGER.info("[DungeonTrain] Archive: {} booked a perk reset for {} Advancement Point(s)",
            player.getScoreboardName(), used);
        return true;
    }

    /**
     * {@code record} with its reset booked and the price for {@code used} points spent. Empty when it may
     * not be booked: the program is locked, the run is off the record, the price is not paid in full, or
     * one is booked already.
     */
    static Optional<ArchiveRecord> bookedRecord(ArchiveRecord record, boolean offRecord, int used) {
        boolean counts = record.programs().contains(ArchiveProgram.RESET_PERKS) && !offRecord;
        if (!counts || !record.reset().paid(used)) return Optional.empty();
        return Optional.of(record.withResetPrice(record.reset().withBooked(used)));
    }

    /**
     * Whether a reset can be booked now: only by a living player in play. Its price is counted from the
     * perks held at that moment, and the death screen and the room it carries on in are where more are bought.
     */
    static boolean canBook(boolean alive, boolean inDeathRoom) {
        return alive && !inDeathRoom;
    }

    /**
     * Whether a death carries out a booked reset: only on the record, where the perks it paid for live, and
     * only while perks are on. With perks off nothing can be cleared, so the booking waits.
     */
    static boolean resetsOnDeath(boolean booked, boolean offRecord, boolean perksOn) {
        return booked && !offRecord && perksOn;
    }

    /**
     * {@code record} once its booked reset has been carried out. Empty while points are still used: the
     * perks did not all lock, so the booking has to stay for the next death.
     */
    static Optional<ArchiveRecord> afterReset(ArchiveRecord record, int stillUsed) {
        if (stillUsed > 0) return Optional.empty();
        return Optional.of(record.withResetPrice(record.reset().afterDeath()));
    }

    /**
     * The player died: carry out their booked reset, if they have one. Every perk locks and the points come
     * back, in time for the perks menu of the death screen. Active points spent this life go back to the
     * balance first, since clearing the perks would lose track of them.
     *
     * @return true when the perks were reset
     */
    static boolean applyBooked(ServerPlayer player) {
        ArchiveRecord record = ArchiveStore.read(player.getUUID());
        if (!resetsOnDeath(record.reset().booked(), RunIntegrity.isOffRecord(player), PerksGate.isOn())) return false;
        int used = used(player);
        if (record.reset().coversMoreThanPaid(used)) {
            LOGGER.warn("[DungeonTrain] Archive: perk reset for {} was booked for {} Advancement Point(s) but {} are used",
                player.getScoreboardName(), record.reset().bookedFor(), used);
        }
        PerkPoints.refundAll(player);
        Perks.clearAll(player);
        Optional<ArchiveRecord> done = afterReset(record, used(player));
        if (done.isEmpty()) {
            LOGGER.warn("[DungeonTrain] Archive: perk reset for {} left {} point(s) used; it stays booked",
                player.getScoreboardName(), used(player));
            return false;
        }
        ArchiveStore.save(player.getUUID(), done.get());
        PerkBalances.sync(player);
        PlayerBackupEvents.progressChanged(player);
        LOGGER.info("[DungeonTrain] Archive: {} died with a reset booked, {} Advancement Point(s) back",
            player.getScoreboardName(), used);
        return true;
    }

    // ---- one level at a time ----

    /**
     * Book the reversal of one level of {@code perkId}, paid for with a Cosmic Apple already handed in. Like
     * a whole reset it waits for the player's next death ({@link #applyReversals}).
     *
     * @return true when it was booked
     */
    static boolean bookReversal(ServerPlayer player, String perkId) {
        if (!canBook(player.isAlive(), TributeRoomVisitSessions.isVisiting(player.getUUID()))) return false;
        PerkRegistry.bootstrap();
        Optional<ArchiveRecord> booked = reversalRecord(ArchiveStore.read(player.getUUID()),
            RunIntegrity.isOffRecord(player), PerkTreeLoader.get(), Perks.state(player).unlocks(), perkId, PerkRegistry::isBuilt);
        if (booked.isEmpty()) return false;
        ArchiveStore.save(player.getUUID(), booked.get());
        PlayerBackupEvents.progressChanged(player);
        LOGGER.info("[DungeonTrain] Archive: {} booked a reversal of one level of {}", player.getScoreboardName(), perkId);
        return true;
    }

    /**
     * {@code record} with one level of {@code perkId} booked and its apple spent. Empty when it may not be:
     * the program is locked, the run is off the record, no apple is handed in, a whole reset is booked, or
     * the level can't come off once the reversals already booked have ({@link ArchiveReversals}).
     */
    static Optional<ArchiveRecord> reversalRecord(ArchiveRecord record, boolean offRecord, PerkTree tree,
                                                  Map<String, Integer> unlocks, String perkId,
                                                  java.util.function.Predicate<String> built) {
        if (offRecord || !record.programs().contains(ArchiveProgram.RESET_PERKS)) return Optional.empty();
        ArchiveResetPrice price = record.reset();
        if (!price.canPayReversal()) return Optional.empty();
        Map<String, Integer> left = ArchiveReversals.apply(tree, unlocks, price.reversals(), built).levels();
        if (!ArchiveReversals.allowed(tree, left, perkId, built)) return Optional.empty();
        return Optional.of(record.withResetPrice(price.withReversal(perkId)));
    }

    /**
     * The player died: carry out their booked reversals, if they have any. Active points spent this life go
     * back to the balance first, as for a whole reset. A reversal that can't be made any more gives its
     * apple back.
     *
     * @return true when there were any
     */
    static boolean applyReversals(ServerPlayer player) {
        ArchiveRecord record = ArchiveStore.read(player.getUUID());
        List<String> booked = record.reset().reversals();
        if (!resetsOnDeath(!booked.isEmpty(), RunIntegrity.isOffRecord(player), PerksGate.isOn())) return false;
        Map<String, Integer> before = Perks.state(player).unlocks();
        ArchiveReversals.Applied after = ArchiveReversals.apply(PerkTreeLoader.get(), before, booked);
        // Settled first: whatever happens next, the same reversals are never carried out twice.
        ArchiveStore.save(player.getUUID(), record.withResetPrice(record.reset().afterReversals(after.failed())));
        PerkPoints.refundAll(player);
        Set<String> touched = new HashSet<>(booked);
        for (String id : touched) {
            int level = after.levels().getOrDefault(id, 0);
            if (level < before.getOrDefault(id, 0)) Perks.setUnlockLevel(player, id, level);
        }
        PerkBalances.sync(player);
        PlayerBackupEvents.progressChanged(player);
        LOGGER.info("[DungeonTrain] Archive: {} died with {} reversal(s) booked, {} could not be made",
            player.getScoreboardName(), booked.size(), after.failed());
        return true;
    }
}
