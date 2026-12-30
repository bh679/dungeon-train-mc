package games.brennan.dungeontrain.archivebot.archive;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.AdvancementProfiles;
import games.brennan.dungeontrain.advancement.GlobalAchievementStore;
import games.brennan.dungeontrain.advancement.StartAgainAdvancement;
import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.event.SharedBookReadMirror;
import games.brennan.dungeontrain.narrative.BookModerationTag;
import games.brennan.dungeontrain.narrative.BookReadMarkerTag;
import games.brennan.dungeontrain.narrative.LeaderboardBookTag;
import games.brennan.dungeontrain.narrative.LeaderboardCategory;
import games.brennan.dungeontrain.narrative.NarrativeBookTag;
import games.brennan.dungeontrain.narrative.PlayerWrittenBookTag;
import games.brennan.dungeontrain.narrative.RandomBookTag;
import games.brennan.dungeontrain.narrative.RunStatBookTag;
import games.brennan.dungeontrain.narrative.SharedBookReadTag;
import games.brennan.dungeontrain.net.ArchiveBoardPacket;
import games.brennan.dungeontrain.net.ArchiveStatePacket;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The server side of the archive screen: what a handed-over book unlocks, sorting it, and sending the
 * screen its data. Unlocks are grow-only and saved to {@link ArchiveStore} and the relay.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ArchiveBotBookEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** A handed-over book waiting for "what is this book for?". */
    private record Pending(String key, String title) {}

    private static final Map<UUID, Pending> PENDING_SORT = new ConcurrentHashMap<>();

    /** Unlocks earned while the screen was closed, shown on the next open. */
    private static final ArchiveCelebrations CELEBRATIONS = new ArchiveCelebrations();

    private ArchiveBotBookEvents() {}

    /** What a handed-over book did: unlocked a program, and/or paid towards a perk reset. */
    public record Received(boolean unlocked, boolean paidReset) {}

    /**
     * Called by the bot after it accepts {@code book} and before it takes it from the hand. No-throw.
     * The screen stays closed: an unlock is shown the next time the player opens it.
     */
    public static Received onBookReceived(ServerPlayer player, ArchiveBotEntity bot, ItemStack book, boolean uploadedAsOwn) {
        try {
            UUID id = player.getUUID();
            ArchiveRecord record = ArchiveStore.read(id);
            Optional<ArchiveProgram> unlocked = ArchiveLadder.unlockFor(kindOf(player, book, uploadedAsOwn).qualifies(),
                record.programs());
            unlocked.ifPresent(p -> unlock(player, p));
            ArchiveRecord now = ArchiveStore.read(id).withRequestReady(player.getRandom());
            if (book.is(net.minecraft.world.item.Items.WRITTEN_BOOK) && now.request().wants(book)) {
                now = now.withHandedIn(1, player.getRandom());
            }
            now = ArchiveResetEvents.ready(player, now);
            boolean paidReset = ArchiveResetEvents.takes(player, now, book) > 0;
            if (paidReset) now = ArchiveResetEvents.withHandedIn(player, now, book, 1);
            ArchiveStore.save(id, now);
            Pending pending = null;
            if (SORTING) {
                pending = new Pending(keyOf(book), titleOf(book));
                PENDING_SORT.put(id, pending);
            }
            String unlockedId = unlocked.map(ArchiveProgram::id).orElse("");
            if (bot.isReader(player)) send(player, bot, unlockedId, pending);
            else CELEBRATIONS.remember(id, unlockedId);
            return new Received(unlocked.isPresent(), paidReset);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Archive: hand-over bookkeeping failed: {}", e.toString());
            return new Received(false, false);
        }
    }

    /**
     * Whether a hand-over asks "what is this book for?". Off for now: the prompt, its answers and the
     * Archive/Board unlocks it feeds wait until book sorting returns.
     */
    static final boolean SORTING = false;

    /**
     * The player answered the sort prompt for {@code bookKey}; {@code purposeId} "" means skip.
     * "other" needs typed words ({@code note}); with none left after cleaning it counts as a skip.
     */
    public static void onSorted(ServerPlayer player, ArchiveBotEntity bot, String bookKey, String purposeId, String note) {
        UUID id = player.getUUID();
        Pending pending = PENDING_SORT.get(id);
        if (pending == null || !pending.key().equals(bookKey)) return;
        PENDING_SORT.remove(id);
        String words = ArchiveNote.clean(note);
        Optional<ArchivePurpose> purpose = ArchivePurpose.byId(purposeId)
            .filter(p -> p != ArchivePurpose.OTHER || !words.isEmpty());
        String justUnlocked = "";
        if (purpose.isPresent() && ArchiveBookKey.isValid(bookKey)) {
            ArchiveRecord before = ArchiveStore.read(id);
            boolean isNew = !before.sorts().containsKey(bookKey);
            ArchiveRecord after = ArchiveStore.save(id, before.withSort(bookKey, purpose.get(), words));
            ArchiveRelayClient.postSort(id, bookKey, purpose.get(), words);
            if (isNew) justUnlocked = unlockBySorting(player, after).map(ArchiveProgram::id).orElse("");
        }
        send(player, bot, justUnlocked, null);
    }

    /**
     * Send the screen its current data, with {@code justUnlocked} (or "") to celebrate. Also backfills My
     * Reads with community books this computer already read, and asks the relay for votes and missing
     * titles; when they arrive the screen gets the data again. Grants the advancement of every unlocked
     * program, so unlocks from before those advancements existed catch up on the next open.
     */
    public static void sendState(ServerPlayer player, ArchiveBotEntity bot, String justUnlocked) {
        ArchiveRecord stored = ArchiveStore.read(player.getUUID());
        ArchiveAdvancements.grant(player, stored.programs());
        ArchiveAdvancements.grantPrints(player, stored.printed());
        send(player, bot, CELEBRATIONS.take(player.getUUID(), justUnlocked), PENDING_SORT.get(player.getUUID()));
        refreshReads(player, bot);
    }

    private static void refreshReads(ServerPlayer player, ArchiveBotEntity bot) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        try {
            ArchiveReadRecorder.backfillShared(player);
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] My Reads backfill failed: {}", e.toString());
        }
        UUID id = player.getUUID();
        ArchiveBookLookup.refresh(id, ArchiveReadsStore.read(id).rows(), texts -> server.execute(() -> {
            ArchiveReads reads = ArchiveReadsStore.read(id);
            for (ArchiveBookLookup.Text t : texts) reads = reads.withText(t.key(), t.title(), t.author());
            ArchiveReadsStore.save(id, reads);
            if (!player.hasDisconnected() && bot.isAlive() && bot.isReader(player)) {
                send(player, bot, "", PENDING_SORT.get(id));
            }
        }));
    }

    /**
     * Whether {@code held} is what this player's print request or perk reset asks for (signed books excepted:
     * they go through the archive and count in {@link #onBookReceived}).
     */
    public static boolean wantsItems(ServerPlayer player, ItemStack held) {
        if (held.is(net.minecraft.world.item.Items.WRITTEN_BOOK)) return false;
        return ArchiveResetEvents.wants(player, held) || ArchiveStore.read(player.getUUID()).withRequestReady(player.getRandom()).request().wants(held);
    }

    /**
     * The player handed {@code held} towards their print request and perk reset. Every item taken counts for
     * both, so it takes up to what the one that needs more still wants. Returns how many were taken (0 when
     * neither asks for it).
     */
    public static int onRequestItems(ServerPlayer player, ArchiveBotEntity bot, ItemStack held) {
        UUID id = player.getUUID();
        if (held.is(net.minecraft.world.item.Items.WRITTEN_BOOK)) return 0;
        ArchiveRecord record = ArchiveResetEvents.ready(player, ArchiveStore.read(id).withRequestReady(player.getRandom()));
        int print = record.request().wants(held) ? Math.min(held.getCount(), record.request().remaining()) : 0;
        int reset = ArchiveResetEvents.takes(player, record, held);
        int take = Math.max(print, reset);
        if (take <= 0) return 0;
        ArchiveRecord next = ArchiveResetEvents.withHandedIn(player, record, held, reset);
        if (print > 0) next = next.withHandedIn(print, player.getRandom());
        held.shrink(take);
        ArchiveStore.save(id, next);
        if (bot.isReader(player)) send(player, bot, "", PENDING_SORT.get(id));
        return take;
    }

    /**
     * The player handed a stack of perk apples to the bot: the first unlocks Reset perks, and all count
     * towards its price, each as the Cosmic Apples it is worth. Returns how many were taken (0 when the bot
     * has no use for them).
     */
    public static int onApples(ServerPlayer player, ArchiveBotEntity bot, ItemStack held) {
        UUID id = player.getUUID();
        ArchiveRecord record = ArchiveStore.read(id);
        int take = ArchiveResetEvents.applesTaken(player, record, held);
        if (take <= 0) return 0;
        int worth = take * ArchiveResetEvents.appleValue(held);
        held.shrink(take);
        boolean unlocks = !record.programs().contains(ArchiveProgram.RESET_PERKS);
        if (unlocks) unlock(player, ArchiveProgram.RESET_PERKS);
        ArchiveRecord now = ArchiveResetEvents.ready(player, ArchiveStore.read(id));
        ArchiveStore.save(id, now.withResetPrice(now.reset().withApples(worth)));
        String unlocked = unlocks ? ArchiveProgram.RESET_PERKS.id() : "";
        if (bot.isReader(player)) send(player, bot, unlocked, PENDING_SORT.get(id));
        else CELEBRATIONS.remember(id, unlocked);
        return take;
    }

    /** The player confirmed a perk reset. The screen is told the result either way: booked once it worked. */
    public static void onReset(ServerPlayer player, ArchiveBotEntity bot) {
        ArchiveResetEvents.book(player);
        send(player, bot, "", PENDING_SORT.get(player.getUUID()));
    }

    /** The player confirmed the reversal of one level of {@code perkId}. The screen is told the result either way. */
    public static void onReverse(ServerPlayer player, ArchiveBotEntity bot, String perkId) {
        ArchiveResetEvents.bookReversal(player, perkId);
        send(player, bot, "", PENDING_SORT.get(player.getUUID()));
    }

    /**
     * The player asked to print {@code key} from My Reads: needs a print point and a book that can be
     * built again. The printed copy goes to their inventory (dropped if full).
     */
    public static void onPrint(ServerPlayer player, ArchiveBotEntity bot, String key) {
        UUID id = player.getUUID();
        ArchiveRecord record = ArchiveStore.read(id);
        if (!record.programs().contains(ArchiveProgram.MY_READS) || record.printPoints() <= 0) return;
        ArchiveRead read = ArchiveReadsStore.read(id).find(key);
        if (read == null || !read.printable()) return;
        Optional<ItemStack> copy = ArchiveBookRebuild.print(read.rebuild());
        if (copy.isEmpty()) return;
        ArchiveRecord printed = record.withPrint();
        ArchiveStore.save(id, printed);
        games.brennan.dungeontrain.market.MarketGive.give(player, copy.get());
        ArchiveAdvancements.grantPrints(player, printed.printed());
        send(player, bot, "", PENDING_SORT.get(id));
    }

    /** Send every row of the leaderboard {@code boardId}; nothing for an unknown board or a locked program. */
    public static void sendBoard(ServerPlayer player, ArchiveBotEntity bot, String boardId) {
        if (!ArchiveStore.read(player.getUUID()).programs().contains(ArchiveProgram.LEADERBOARDS)) return;
        if (!WorldFirsts.itemKey(boardId).isEmpty()) {
            net.minecraft.server.MinecraftServer server = player.getServer();
            java.util.UUID who = player.getUUID();
            int botId = bot.getId();
            // Shown at once from what is cached, then again when a fresh read lands.
            Runnable again = () -> {
                if (server == null) return;
                server.execute(() -> {
                    ServerPlayer online = server.getPlayerList().getPlayer(who);
                    if (online == null) return;
                    WorldFirstsBoards.item(online, boardId, () -> { }).ifPresent(board ->
                        PacketDistributor.sendToPlayer(online, new ArchiveBoardPacket(botId, board)));
                });
            };
            WorldFirstsBoards.item(player, boardId, again).ifPresent(board ->
                PacketDistributor.sendToPlayer(player, new ArchiveBoardPacket(bot.getId(), board)));
            return;
        }
        if (WorldFirsts.isFirstsBoard(boardId)) {
            WorldFirstsBoards.one(player, boardId).ifPresent(board ->
                PacketDistributor.sendToPlayer(player, new ArchiveBoardPacket(bot.getId(), board)));
            return;
        }
        LeaderboardCategory.byId(boardId).ifPresent(category -> PacketDistributor.sendToPlayer(player,
            new ArchiveBoardPacket(bot.getId(), ArchiveStateBuilder.board(player, category, ArchiveState.MAX_BOARD_ROWS))));
    }

    private static void send(ServerPlayer player, ArchiveBotEntity bot, String justUnlocked, Pending pending) {
        ArchiveRecord stored = ArchiveStore.read(player.getUUID());
        ArchiveRecord record = ArchiveResetEvents.ready(player, stored.withRequestReady(player.getRandom()));
        if (record != stored) ArchiveStore.save(player.getUUID(), record);
        ArchiveState state = ArchiveStateBuilder.build(player, record, justUnlocked,
            pending == null ? "" : pending.key(), pending == null ? "" : pending.title());
        PacketDistributor.sendToPlayer(player, new ArchiveStatePacket(bot.getId(), state));
    }

    private static void unlock(ServerPlayer player, ArchiveProgram program) {
        UUID id = player.getUUID();
        ArchiveStore.save(id, ArchiveStore.read(id).withUnlock(program));
        ArchiveRelayClient.postUnlock(id, program);
        ArchiveAdvancements.grant(player, java.util.List.of(program));
    }

    /**
     * The player reset their advancements: uninstall every program, so each can be earned again. Left
     * installed, the next bot open would hand their advancements straight back ({@link #sendState}). A run
     * that is off the record changes nothing saved, so its programs stay.
     */
    public static void onAdvancementsReset(ServerPlayer player) {
        if (RunIntegrity.isOffRecord(player)) return;
        uninstallAll(player, "advancement reset");
    }

    /**
     * Login, after the profile replay: a player who reset their advancements on a version that left the
     * programs installed has them uninstalled now, once. Their profile holding "It's Not That Simple" is
     * the proof of that reset; the count it leaves in the record keeps this from ever running again.
     */
    public static void catchUpOldReset(ServerPlayer player) {
        if (RunIntegrity.isOffRecord(player)) return;
        boolean hasReset = GlobalAchievementStore.read(player.getUUID(), AdvancementProfiles.currentKey(player))
            .contains(StartAgainAdvancement.ID);
        if (ArchiveStore.read(player.getUUID()).missedReset(hasReset)) uninstallAll(player, "earlier advancement reset");
    }

    private static void uninstallAll(ServerPlayer player, String why) {
        UUID id = player.getUUID();
        CELEBRATIONS.forget(id);
        ArchiveRecord before = ArchiveStore.read(id);
        ArchiveStore.save(id, before.withProgramsCleared());
        LOGGER.info("[DungeonTrain] Archive: {} uninstalled {} program(s) for {}",
            why, before.unlocks().size(), player.getScoreboardName());
    }

    /** Archive and Board unlock by sorting, once the program before them is unlocked. */
    private static Optional<ArchiveProgram> unlockBySorting(ServerPlayer player, ArchiveRecord record) {
        Optional<ArchiveProgram> next = ArchiveLadder.unlockFor(
            ArchiveLadder.qualifiedBySorting(record.sortedCount()), record.programs());
        next.ifPresent(p -> unlock(player, p));
        return next;
    }

    static ArchiveBookKind kindOf(ServerPlayer player, ItemStack book, boolean uploadedAsOwn) {
        boolean own = uploadedAsOwn || isOwnBook(book, player.getName().getString());
        OptionalInt sharedId = SharedBookReadTag.readId(book);
        boolean read = BookReadMarkerTag.isOpened(book)
            || (sharedId.isPresent() && SharedBookReadMirror.has(player, sharedId.getAsInt()));
        return new ArchiveBookKind(RunStatBookTag.is(book), LeaderboardBookTag.is(book), own, read, false);
    }

    /**
     * Whether {@code playerName} wrote {@code book}: their name is on it, and they either signed and kept it
     * or it is a shared copy. A shared copy counts by its pool id alone: the relay's "yours" mark only arrives
     * some time after the book is held, or never if that request fails.
     */
    static boolean isOwnBook(ItemStack book, String playerName) {
        WrittenBookContent content = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (!book.is(Items.WRITTEN_BOOK) || content == null || !content.author().equals(playerName)) return false;
        return PlayerWrittenBookTag.isPlayerWritten(book) || SharedBookReadTag.readId(book).isPresent()
            || BookModerationTag.read(book).isOwn();
    }

    static String keyOf(ItemStack book) {
        OptionalInt shared = SharedBookReadTag.readId(book);
        if (shared.isPresent()) return ArchiveBookKey.shared(shared.getAsInt());
        Optional<RandomBookTag.RandomBookIdentity> random = RandomBookTag.read(book);
        if (random.isPresent()) return ArchiveBookKey.random(random.get().basename(), random.get().variantIndex());
        Optional<NarrativeBookTag.NarrativeIdentity> letter = NarrativeBookTag.read(book);
        if (letter.isPresent()) return ArchiveBookKey.letter(letter.get().storyBasename(), letter.get().letterIndex());
        WrittenBookContent content = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
        return content == null ? ArchiveBookKey.titled("", book.getHoverName().getString())
            : ArchiveBookKey.titled(content.author(), content.title().raw());
    }

    private static String titleOf(ItemStack book) {
        WrittenBookContent content = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
        String title = content != null ? content.title().raw() : book.getHoverName().getString();
        return title.length() > 64 ? title.substring(0, 64) : title;
    }

    // ---- login: merge the relay copy, push what only this computer knows -------------------------

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UUID id = player.getUUID();
        ArchiveRelayClient.fetch(id, relay -> server.execute(() -> mergeRelay(id, relay)));
    }

    private static void mergeRelay(UUID id, ArchiveRecord relay) {
        ArchiveRecord local = ArchiveStore.read(id);
        ArchiveStore.save(id, local.union(relay));
        // Read ahead, so the world firsts boards are there the first time a bot is opened.
        if (local.union(relay).programs().contains(ArchiveProgram.LEADERBOARDS)) WorldFirstsPool.refresh();
        for (ArchiveProgram p : local.programs()) {
            if (!relay.unlocks().contains(p.id())) ArchiveRelayClient.postUnlock(id, p);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        PENDING_SORT.remove(id);
        ArchiveStore.evict(id);
        ArchiveReadsStore.evict(id);
        ArchiveBookLookup.forget(id);
    }

    @SubscribeEvent
    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        ArchiveStore.flush();
        ArchiveReadsStore.flush();
    }
}
