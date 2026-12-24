package games.brennan.dungeontrain.archivebot.archive;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerkBalances;
import games.brennan.dungeonperks.perks.PerkPoints;
import games.brennan.dungeonperks.perks.PerkSpend;
import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeontrain.backup.PlayerBackupEvents;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.Optional;

/**
 * The server side of the Reset perks program: what a hand-over counts for, and the reset itself. Free Play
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
            ArchiveResetPrice.booksFor(used), price.lines(used), RunIntegrity.isOffRecord(player));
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
     * How many of {@code held}, a stack of plain Cosmic Apples, a bot takes from {@code player}: what the price
     * still wants, or one when it unlocks the program. 0 when the bot has no use for them.
     */
    static int applesTaken(ArchiveRecord record, boolean offRecord, int used, int held) {
        if (offRecord || held <= 0) return 0;
        boolean open = record.programs().contains(ArchiveProgram.RESET_PERKS);
        boolean ready = ArchiveLadder.state(ArchiveProgram.RESET_PERKS, record.programs()) == ArchiveLadder.State.READY;
        if (!open && !ready) return 0;
        int wanted = record.reset().applesWanted(used);
        return Math.min(held, open ? wanted : Math.max(1, wanted));
    }

    /** {@link #applesTaken} for {@code player} now. */
    static int applesTaken(ServerPlayer player, ArchiveRecord record, ItemStack held) {
        return applesTaken(record, RunIntegrity.isOffRecord(player), used(player), held.getCount());
    }

    /** Cosmic Apples {@code player} still owes for a reset they can pay for; 0 when there is no such reset. */
    public static int applesOwed(ServerPlayer player) {
        ArchiveRecord record = ArchiveStore.read(player.getUUID());
        return counts(player, record) ? record.reset().applesWanted(used(player)) : 0;
    }

    /**
     * Lock every perk and give the points back, if the whole price is paid. Active points spent this life go
     * back to the balance first, since clearing the perks would lose them.
     *
     * <p>On a carriage this costs the rest of the life: Dungeon Perks unlocks only after death, and a new life
     * empties the active balance, so the perks stay locked until then and those active points are never spent.
     * Intended (Brennan, 2026-12-24); the confirm text says so.
     *
     * @return true when the perks were reset
     */
    static boolean reset(ServerPlayer player) {
        ArchiveRecord record = ArchiveStore.read(player.getUUID());
        int used = used(player);
        if (!counts(player, record) || !record.reset().paid(used)) return false;
        PerkPoints.refundAll(player);
        Perks.clearAll(player);
        if (used(player) > 0) {
            LOGGER.warn("[DungeonTrain] Archive: perk reset for {} left {} point(s) used; the price is kept",
                player.getScoreboardName(), used(player));
            return false;
        }
        ArchiveStore.save(player.getUUID(), record.withResetPrice(record.reset().withReset()));
        PerkBalances.sync(player);
        PlayerBackupEvents.progressChanged(player);
        LOGGER.info("[DungeonTrain] Archive: {} reset their perks, {} Advancement Point(s) back",
            player.getScoreboardName(), used);
        return true;
    }
}
