package games.brennan.dungeontrain.narrative;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.GlobalNarrativeProgress;
import games.brennan.dungeontrain.advancement.GlobalPlayerStats;
import games.brennan.dungeontrain.advancement.GlobalRandomBookProgress;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.editor.EditorPlotScope;
import games.brennan.dungeontrain.event.AchievementEvents;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.PoliticalFilterMirror;
import games.brennan.dungeontrain.event.SharedBookGate;
import games.brennan.dungeontrain.event.ReadingLanguagesMirror;
import games.brennan.dungeontrain.event.SharedBookReadMirror;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Detects when a player opens a narrative-tagged book and advances the
 * player's progression.
 *
 * <p>Two trigger surfaces:
 * <ul>
 *   <li><b>Lectern right-click</b> — vanilla lectern interaction. The
 *       lectern's {@link LecternBlockEntity} holds the book ItemStack; we
 *       read the tag off it. Fires on every right-click while the lectern
 *       has a book — including page-flips — but {@link NarrativeProgress}
 *       is set-based so repeats no-op.</li>
 *   <li><b>Held book right-click</b> — player right-clicks a written book in
 *       hand. {@code RightClickItem} is server-side; the client opens the
 *       book screen locally on its own.</li>
 * </ul>
 *
 * <p>Both pathways funnel through {@link #recordRead} which dedupes against
 * {@link NarrativeProgressData} (the per-overworld store).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class NarrativeBookEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    private NarrativeBookEvents() {}

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof LecternBlock)) return;
        if (!state.getValue(LecternBlock.HAS_BOOK)) return;

        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof LecternBlockEntity lectern)) return;
        ItemStack book = lectern.getBook();
        if (book.isEmpty()) return;

        Optional<NarrativeBookTag.NarrativeIdentity> id = NarrativeBookTag.read(book);
        if (id.isEmpty()) return;

        recordRead(player, id.get());
        // Lectern (block) read — count it toward the death-screen books tally.
        // The held-book path (onRightClickItem) is intentionally excluded here:
        // it is already counted by RunStatsEvents.onBookRead.
        countLecternBookForRun(player, id.get());
    }

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getLevel().isClientSide) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;
        Optional<NarrativeBookTag.NarrativeIdentity> id = NarrativeBookTag.read(stack);
        if (id.isEmpty()) return;
        recordRead(player, id.get());
    }

    /**
     * Increments the player's cumulative random-book read counter on every
     * held-right-click of a random-book item. Re-reads count — the counter
     * is event-driven, not deduped against the per-world seen set. Drives
     * the "Taking Notes" milestone via
     * {@link AchievementEvents#notifyRandomBooksRead}.
     *
     * <p>Only held-item right-clicks fire this; lectern right-clicks are
     * intentionally excluded because the lectern event fires on every
     * page-turn and would inflate the count.</p>
     */
    @SubscribeEvent
    public static void onRightClickRandomBookItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getLevel().isClientSide) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;
        if (RandomBookTag.read(stack).isEmpty()) return;
        BookReadMarkerTag.markOpened(stack);
        if (RunIntegrity.isOffRecord(player)) return; // global book-read stat frozen for cheated runs
        long newTotal = GlobalPlayerStats.addRandomBooksRead(player.getUUID(), 1L);
        AchievementEvents.notifyRandomBooksRead(player, newTotal);
    }

    /**
     * Increments the player's cumulative starting-book read counter on every
     * held-right-click of a starting-book item. Re-reads count. Drives the
     * "The Same But Different" milestone via
     * {@link AchievementEvents#notifyStartingBooksRead}.
     *
     * <p>Filter is {@link StartingBookTag#isStartingBook}; no overlap with
     * {@link #onRightClickRandomBookItem} because
     * {@link StartingBookFactory} never stamps {@link RandomBookTag}.</p>
     */
    @SubscribeEvent
    public static void onRightClickStartingBookItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getLevel().isClientSide) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;
        if (!StartingBookTag.isStartingBook(stack)) return;
        BookReadMarkerTag.markOpened(stack);
        if (RunIntegrity.isOffRecord(player)) return; // global book-read stat frozen for cheated runs
        long newTotal = GlobalPlayerStats.addStartingBooksRead(player.getUUID(), 1L);
        AchievementEvents.notifyStartingBooksRead(player, newTotal);
    }

    /**
     * Fires the "read a stranger's book" advancement the first time a player holds-right-clicks a
     * book discovered from the community shared-book pool (chest loot credited to a real player —
     * see {@link SharedBookFoundTag}). One-shot marker via the generic
     * {@link ModAdvancementTriggers#GAMEPLAY_ACTION} trigger; vanilla advancement award is
     * idempotent, so repeat re-reads are harmless.
     *
     * <p>Held-right-click only, mirroring {@link #onRightClickRandomBookItem} /
     * {@link #onRightClickStartingBookItem} — a found book placed on a lectern is not covered, the
     * same scope cut already made for those two tags. Also stamps {@link BookReadMarkerTag} (same
     * as those two handlers) so the "burned without reading" milestone in
     * {@code StartingBookEvents} doesn't wrongly flag a book the player actually read before it
     * burned — see {@link BurnableBookTag}.</p>
     */
    @SubscribeEvent
    public static void onRightClickFoundSharedBookItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getLevel().isClientSide) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;
        if (!SharedBookFoundTag.isFound(stack)) return;
        BookReadMarkerTag.markOpened(stack);
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "read_shared_book");

        // Record the community-book read world-scoped + monotonic (by relay pool id) so the shared-book
        // loot taper knows how much of the community pool this world has seen. Same held-right-click
        // scope as the advancement above — lectern reads of a found book stay uncounted, mirroring the
        // random/starting-book cut. No-op when the stack lacks a pool id (older discovered book).
        SharedBookReadTag.readId(stack).ifPresent(id -> {
            ServerLevel overworld = overworldOf(player);
            if (overworld == null) return;
            NarrativeProgressData data = NarrativeProgressData.get(overworld);
            if (data.markSharedBookEverRead(id)) {
                LOGGER.info("[DungeonTrain] SharedBook: world marked community book id {} read (by {})",
                    id, player.getName().getString());
            }
            // The PER-PLAYER read record is no longer world-scoped: it lives in the player's GLOBAL
            // client-side history (dungeontrain-client.toml, recorded on read-close in BookReadClientEvents)
            // and is mirrored to the server via SharedBookReadSyncPacket, so "read once = read everywhere"
            // survives a brand-new world. The relay's &uuid= pool personalisation is the primary source; the
            // client mirror is the fallback. Only the world-scoped loot taper above stays here.
        });
    }

    private static void recordRead(ServerPlayer player, NarrativeBookTag.NarrativeIdentity id) {
        ServerLevel overworld = overworldOf(player);
        if (overworld == null) return;
        NarrativeProgressData data = NarrativeProgressData.get(overworld);
        boolean letterNewly = data.markRead(id.storyBasename(), id.letterIndex());
        // Variant tracking is separate from letter-completion: a player can
        // re-read the same letter at a different lectern and reveal a fresh
        // variant. Pre-variant-stamp books decode with VARIANT_UNKNOWN — skip
        // the mark for them so the achievement never credits an unknown.
        boolean variantNewly = false;
        if (id.variantIndex() >= 0) {
            variantNewly = data.markStoryVariantSeen(id.storyBasename(), id.letterIndex(), id.variantIndex());
        }
        // Global, cross-world shared read-record. Per-world `data` above still
        // drives lectern selection; this store is what the story advancements
        // read, so "read every story" accumulates across worlds instead of
        // resetting each new world. Frozen for cheated runs — per-world `data`
        // above still records, so lectern selection is unaffected.
        if (!RunIntegrity.isOffRecord(player)) {
            GlobalNarrativeProgress.markRead(id.storyBasename(), id.letterIndex());
            if (id.variantIndex() >= 0) {
                GlobalNarrativeProgress.markVariantSeen(id.storyBasename(), id.letterIndex(), id.variantIndex());
            }
        }
        if (letterNewly) {
            LOGGER.info("[DungeonTrain] Narrative: world marked {} letter {} read (by {})",
                id.storyBasename(), id.letterIndex(), player.getName().getString());
        }
        if (variantNewly) {
            LOGGER.info("[DungeonTrain] Narrative: world marked {} letter {} variant {} seen (by {})",
                id.storyBasename(), id.letterIndex(), id.variantIndex(), player.getName().getString());
        }
        if (letterNewly || variantNewly) {
            games.brennan.dungeontrain.event.AchievementEvents.notifyStoryProgress(player);
        }
    }

    /**
     * Count a narrative letter read at a lectern toward the player's per-run
     * death-screen "books read" tally. Deduped via {@link PlayerRunState}'s
     * per-run {@code narrativeLetters} set so page-turns / re-opens of the same
     * letter count once, and the count resets each life.
     *
     * <p>Only the lectern (block-interaction) paths call this —
     * {@link #onRightClickBlock} and
     * {@link games.brennan.dungeontrain.narrative.block.NarrativeLecternBlock#useWithoutItem}.
     * Held-book reads are deliberately excluded: they already increment the
     * tally via {@code RunStatsEvents.onBookRead}, so counting them here would
     * double-count.</p>
     */
    public static void countLecternBookForRun(ServerPlayer player, NarrativeBookTag.NarrativeIdentity id) {
        String key = id.storyBasename() + "#" + id.letterIndex();
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        if (run.recordNarrativeRead(key)) {
            run.incrementBooksRead(games.brennan.dungeontrain.nap.NapGateData.step(player));
            games.brennan.dungeontrain.archivebot.archive.ArchiveReadRecorder.onLetterRead(player, id);
        }
    }

    /**
     * Count a served PLAYER narrative letter read at a lectern toward the per-run "books read" tally — the
     * discovery-half sibling of {@link #countLecternBookForRun}. Uses a {@code pnarr:seriesId#letterIndex}
     * dedup key, disjoint from mod-story keys, so a player letter and a mod letter that happen to share an
     * index never collide. Called only from the lectern lock path
     * ({@link games.brennan.dungeontrain.narrative.block.NarrativeLecternBlock#useWithoutItem}).
     */
    public static void countPlayerSeriesLetterForRun(ServerPlayer player,
                                                     PlayerNarrativeBookTag.PlayerNarrativeIdentity pid) {
        String key = "pnarr:" + pid.seriesId() + "#" + pid.letterIndex();
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        if (run.recordNarrativeRead(key)) {
            run.incrementBooksRead(games.brennan.dungeontrain.nap.NapGateData.step(player));
        }
    }

    /**
     * Pre-mutate random-book stacks the moment they reach a held hand slot,
     * so by the time the player right-clicks to open, the client already has
     * the corrected stack synced. Mutating later (inside
     * {@code RightClickItem}) is too late — the client opens
     * {@code BookViewScreen} locally from its stale stack before the server's
     * mutation reaches it.
     *
     * <p>Also stamps the "held" marker on discovered community books
     * ({@link SharedBookFoundTag}) — no content-swap needed for those, just the
     * held gate that unlocks the burn-after-reading flow (see
     * {@link BurnableBookTag}) — and on editor-authored lore books
     * ({@link EditorAuthoredBookTag}), which additionally require the holder to be
     * OUTSIDE every editor plot: that suppression is what lets an author write,
     * proof-read and re-shelve their own book while building without igniting it.</p>
     *
     * <p>Logic (world-scoped, random-book branch):
     * <ul>
     *   <li>Stack must be a {@link RandomBookTag}-stamped vanilla written book.</li>
     *   <li>If the world has not yet seen this {@code (basename, variantIndex)},
     *       mark it seen and leave the stack content as-is.</li>
     *   <li>If the world HAS seen it, ask {@link RandomBookFactory#pickUnseenForWorld}
     *       for an alternative tuple and swap the stack's content. The
     *       picker resets the world's tracking automatically when every
     *       loaded variant has been seen (silent cycle).</li>
     *   <li>After any content resolution, stamp the
     *       {@link RandomBookTag#NBT_HELD} "has been held" marker so the
     *       burn flow (see {@link games.brennan.dungeontrain.narrative.BurnableBookTag})
     *       can fire on subsequent drops. Random books that have never
     *       been in a player's inventory stay non-burnable, so chest / pot
     *       drops don't ignite on the floor.</li>
     * </ul>
     *
     * <p>A hand slot is only the IMMEDIATE path. Most books never touch one on the way in —
     * shift-clicking out of a chest, taking from a chiseled bookshelf and walking over a dropped book
     * all go through {@code Inventory#add} — so {@link #onPlayerTick}'s sweep arms every book in the
     * inventory too. "Held" therefore means "has been in a player's inventory".</p>
     */
    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        EquipmentSlot slot = event.getSlot();
        if (slot != EquipmentSlot.MAINHAND && slot != EquipmentSlot.OFFHAND) return;
        ItemStack stack = event.getTo();
        if (stack.isEmpty()) return;
        armHeld(player, stack, true);
    }

    /**
     * Resolve and arm one book now in {@code player}'s inventory — the body of
     * {@link #onEquipmentChange}, shared with the inventory sweep in {@link #onPlayerTick}.
     *
     * @param inHand true on the equip path. Only then does a discovered community book greet its
     *               author ({@link FamiliarBookGreeter#maybeGreet} asks the relay), so the
     *               once-a-second sweep never sends a request per book.
     */
    private static void armHeld(ServerPlayer player, ItemStack stack, boolean inHand) {

        // Pending community-book placeholder — resolve it PER-PLAYER now that a hand is holding it, then
        // fall through to the shared-found branch for the same held-marker + author greeting a natively
        // discovered book gets. This is the IMMEDIATE path; the throttled inventory sweep in
        // {@link #onPlayerTick} is the safety net for every other way a book can be acquired.
        // On FAILURE (relay cold / window refresh pending / pool empty) don't bail: the player is still
        // holding a real, readable built-in book, so fall through and let the random-book branch below
        // give it the normal seen-tracking + held marker — it must burn like any random book. The sweep
        // keeps retrying the upgrade; a later successful resolve swaps identity to shared-found anyway.
        // (Previously an unresolved placeholder returned here unmarked and could never burn.)
        if (PlayerBookPendingTag.isPending(stack)) {
            resolvePending(player, stack);
        }

        // Pending LEADERBOARD book — same idea, different content: the board it is about is chosen from
        // the stamped seed, and its closing line is this player's own rank. Nothing to fall through to
        // on failure, because the placeholder already IS a real random book; it keeps its marker and
        // the sweep retries once a board has been fetched.
        if (LeaderboardBookPendingTag.isPending(stack)) {
            resolveLeaderboardPending(player, stack);
        }

        // A resolved board — from the branch above, from an earlier sweep, or off a Stat Room shelf —
        // arms its burn here. It cannot ride the random-book branch below the way an unresolved
        // placeholder does: resolution clears that identity, held marker and all.
        if (LeaderboardBookTag.is(stack)) {
            if (!LeaderboardBookTag.isHeld(stack)) {
                LeaderboardBookTag.markHeld(stack);
                LOGGER.info("[DungeonTrain] Leaderboard: marked board book held (by {}) — will burn after reading",
                    player.getName().getString());
            }
            return;
        }

        // Editor-authored lore books: arm the burn only once the book is held OUTSIDE an editor plot,
        // i.e. by a player who found it in a chest on the live train. Inside a plot this is a no-op,
        // so the author keeps working with an inert book (see EditorAuthoredBookTag).
        if (EditorAuthoredBookTag.isAuthored(stack)) {
            if (!EditorAuthoredBookTag.isHeld(stack) && !EditorPlotScope.isInsideAnyPlot(player)) {
                EditorAuthoredBookTag.markHeld(stack);
                LOGGER.info("[DungeonTrain] EditorAuthoredBook: marked authored book held (by {}) — will burn after reading",
                    player.getName().getString());
            }
            return;
        }

        // Discovered community books: no content-swap needed (unlike random books below) — just
        // stamp the "held" marker so the burn-after-reading flow (BurnableBookTag) can fire on a
        // later close/drop, without igniting a book still sitting in an unopened chest.
        if (SharedBookFoundTag.isFound(stack)) {
            if (!SharedBookFoundTag.isHeld(stack)) {
                SharedBookFoundTag.markHeld(stack);
                LOGGER.info("[DungeonTrain] SharedBookFound: marked discovered book held (by {}) — will burn after reading",
                    player.getName().getString());
            }
            // If the holder authored this community book, greet them with how it's doing in the wild.
            if (inHand) FamiliarBookGreeter.maybeGreet(player, stack);
            return;
        }

        Optional<RandomBookTag.RandomBookIdentity> idOpt = RandomBookTag.read(stack);
        if (idOpt.isEmpty()) return;
        if (RandomBookTag.isHeld(stack)) return; // content already locked on a prior hold

        ServerLevel overworld = overworldOf(player);
        if (overworld == null) return;
        NarrativeProgressData data = NarrativeProgressData.get(overworld);

        RandomBookTag.RandomBookIdentity id = idOpt.get();
        UUID uuid = player.getUUID();
        boolean worldSeen = data.hasSeenRandomBook(id.basename(), id.variantIndex());
        boolean playerSeen = GlobalRandomBookProgress.hasSeen(uuid, id.basename(), id.variantIndex());
        if (!worldSeen && !playerSeen) {
            // First time the world and this player have seen this exact tuple — mark and let
            // the read flow proceed unchanged.
            markRandomBookHeld(player, data, id.basename(), id.variantIndex());
            LOGGER.info("[DungeonTrain] RandomBook: world marked {} variant {} seen (by {})",
                id.basename(), id.variantIndex(), player.getName().getString());
            games.brennan.dungeontrain.event.AchievementEvents.notifyStoryProgress(player);
            RandomBookTag.markHeld(stack);
            return;
        }

        // Seen before, by this world or by this player in any world — swap to a pick neither has seen.
        // When the player has seen every one, a book the world hasn't seen stays as it is; one the world
        // has seen swaps to a world-unseen pick, and that picker resets the world's tracking itself once
        // every variant is seen, so it always returns something when the pool is non-empty.
        long seed = overworld.getGameTime() ^ uuid.getLeastSignificantBits();
        Optional<RandomBookFactory.PickedBook> alt = RandomBookFactory.pickUnseenForPlayer(
            data, (basename, variant) -> GlobalRandomBookProgress.hasSeen(uuid, basename, variant), seed);
        if (alt.isEmpty() && !worldSeen) {
            markRandomBookHeld(player, data, id.basename(), id.variantIndex());
            LOGGER.info("[DungeonTrain] RandomBook: world marked {} variant {} seen (by {}, read before)",
                id.basename(), id.variantIndex(), player.getName().getString());
            games.brennan.dungeontrain.event.AchievementEvents.notifyStoryProgress(player);
            RandomBookTag.markHeld(stack);
            return;
        }
        if (alt.isEmpty()) alt = RandomBookFactory.pickUnseenForWorld(data, seed);
        if (alt.isPresent()) {
            RandomBookFactory.replaceStackContent(stack, alt.get());
            markRandomBookHeld(player, data, alt.get().book().basename(), alt.get().variantIndex());
            LOGGER.info("[DungeonTrain] RandomBook: swapped seen {} v{} -> {} v{} (held by {})",
                id.basename(), id.variantIndex(),
                alt.get().book().basename(), alt.get().variantIndex(),
                player.getName().getString());
            games.brennan.dungeontrain.event.AchievementEvents.notifyStoryProgress(player);
        }
        // Stamp held even when the pool is empty and we left the stack as-is
        // — the player still held it; subsequent drops should burn.
        RandomBookTag.markHeld(stack);
    }

    /**
     * Mark a random-book variant seen for the world and, for a clean run, in the player's lifetime record
     * ({@link GlobalRandomBookProgress}) that "Faulthurst's Favourite" reads across worlds.
     */
    private static void markRandomBookHeld(ServerPlayer player, NarrativeProgressData data,
                                           String basename, int variantIndex) {
        data.markRandomBookSeen(basename, variantIndex);
        data.markRandomBookVariantEverRead(basename, variantIndex); // monotonic — feeds shared-book loot chance
        if (!RunIntegrity.isOffRecord(player)) {
            GlobalRandomBookProgress.add(player.getUUID(), basename, variantIndex);
        }
    }

    /**
     * How often (in ticks) {@link #onPlayerTick} sweeps a player's inventory for unresolved community-book
     * placeholders. 20 ticks = once per second: fast enough that a book is a real player book by the time
     * anyone reads it, cheap enough to be invisible (a written-book item check over ~37 slots).
     */
    private static final int PENDING_SWEEP_INTERVAL_TICKS = 20;

    /**
     * Safety net for the pending-placeholder resolution.
     *
     * <p>{@link #onEquipmentChange} only fires for the MAINHAND / OFFHAND slots, but that is NOT how
     * players usually acquire these books: taking one out of a chiseled bookshelf hands it to
     * {@code Inventory#add} (never a hand slot), and the same is true of shift-clicking out of a chest,
     * hopper transfers, and item pickups. Those books would otherwise sit unresolved and be SEEN as
     * built-in mod books — which is exactly the slot's contract being broken, since
     * {@code ContainerContentsRoller} bakes a built-in book as the placeholder.</p>
     *
     * <p>So sweep the whole inventory on a throttled tick and resolve anything still pending. Cheap by
     * construction: the written-book item test rejects every non-book slot before any NBT is touched.</p>
     */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % PENDING_SWEEP_INTERVAL_TICKS != 0) return;
        // Cheap pre-checks before walking 37 slots. The two kinds of pending book have DIFFERENT
        // preconditions — community books need the shared pool warm, leaderboard books need a board —
        // so a cold shared pool must not skip the walk entirely the way it used to.
        boolean shared = SharedBookGate.canDiscover() && !SharedBookPool.isEmpty();
        boolean boards = !LeaderboardPool.populated().isEmpty();
        // No early return on !shared && !boards any more: a Faulthurst stat book has no pool to be
        // warm — the run it reports on is always there — so its refresh must run on every sweep.
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || !stack.is(Items.WRITTEN_BOOK)) continue; // item check first — no NBT cost
            if (shared && PlayerBookPendingTag.isPending(stack)) {
                resolvePending(player, stack);
            } else if (boards && LeaderboardBookPendingTag.isPending(stack)) {
                resolveLeaderboardPending(player, stack);
            } else if (RunStatBookTag.is(stack)) {
                // Keeps the number current until the book is opened; a no-op once it is, and a no-op
                // whenever the count has not moved (RunStatBookFactory.refresh compares the RENDERED
                // value, so a steady book costs a comparison and never touches the stack).
                RunStatBookFactory.refresh(stack, player);
            }
            // Arm the burn on every book that arrived without passing through a hand, so "held" means
            // "has been in a player's inventory" — what Nothing But Books and the drop-burn both rely
            // on. Already-armed and always-burnable books skip it, so a settled inventory costs one
            // predicate per book.
            if (!BurnableBookTag.isBurnable(stack)) {
                armHeld(player, stack, false);
                if (RunStatBookTag.is(stack)) RunStatBookTag.markHeld(stack);
            }
        }
    }

    /**
     * Turn a pending placeholder into the leaderboard book its stamped seed names, for this reader.
     *
     * <p>Returns {@code false} — leaving the marker for a later retry — when no board has been fetched
     * yet. That is the ordinary case for the first such book a world produces: the pool only starts
     * asking once one exists, so the first find may well arrive before the first board does. The
     * player is holding a perfectly good random book in the meantime.</p>
     *
     * <p>The identity markers of the random book it was standing in for are cleared: it is not that
     * book any more, and leaving {@code dt_random_book*} behind would have the read-tracking credit a
     * narrative variant nobody read.</p>
     */
    private static boolean resolveLeaderboardPending(ServerPlayer player, ItemStack stack) {
        Optional<ItemStack> built = LeaderboardBookFactory.roll(
                LeaderboardBookPendingTag.seed(stack, 0L), player.getUUID());
        if (built.isEmpty()) return false;
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT,
                built.get().get(DataComponents.WRITTEN_BOOK_CONTENT));
        RandomBookTag.clearIdentity(stack);
        LeaderboardBookPendingTag.clear(stack);
        // Only the page content is copied off the built stack, so its identity has to be stamped here
        // too — and without it this book would be the one book in the game that cannot burn, since
        // clearIdentity above has just taken the random book's held marker with it.
        LeaderboardBookTag.stamp(stack);
        // Resolved while already in a hand (the equipment-change path, or the sweep catching a held
        // book): no further equipment change will fire to arm the burn, so arm it now. Mirrors
        // applyResolvedBook.
        if (stack == player.getMainHandItem() || stack == player.getOffhandItem()) {
            LeaderboardBookTag.markHeld(stack);
        }
        LOGGER.debug("[DungeonTrain] Leaderboard: resolved a board book for {}", player.getName().getString());
        return true;
    }

    /**
     * Turn a pending placeholder into a real community book chosen for {@code player} by
     * {@link SharedBookSelector}, mutating {@code stack} in place. Returns {@code false} (leaving the
     * marker for a later retry) when discovery is off or the relay pool is empty/unreachable — the only
     * cases where keeping the built-in fallback is correct.
     */
    /**
     * Minimum gap between exhausted-window pool refreshes fired from {@link #resolvePending}. Long
     * enough that a completed nothing-new refresh stops blocking resolution (the selector relaxes to
     * a repeat instead), short enough that a genuinely fresh relay tier is picked up promptly.
     */
    private static final long EXHAUSTED_REFRESH_RETRY_MS = 10_000;

    /** Last time an exhausted-window refresh was fired (server thread only). */
    private static long lastExhaustedRefreshMs = 0;

    /**
     * Claim the right to fire an exhausted-window refresh, at most once per
     * {@link #EXHAUSTED_REFRESH_RETRY_MS}. Returns whether the caller may fetch.
     *
     * <p>BOTH exhausted-window refreshes go through this — the pre-select one that decides whether to
     * defer, and the post-serve prefetch. The prefetch used to be ungated, so once a player's window
     * was exhausted it fired a relay request on essentially every book pickup (only
     * {@link SharedBookPool#refreshAsync}'s in-flight flag held it back), every one of them returning
     * nothing new. That is not an edge case for the players it hits hardest: the snapshot is
     * language-scoped, so a non-English player draws from a much smaller set and lives in the
     * exhausted state.</p>
     *
     * <p>The budget is deliberately GLOBAL rather than per player: the pool snapshot is world-shared,
     * so two players exhausting it want the same single fetch, not one each.</p>
     *
     * <p>Package-private and clock-injected so the throttle can be tested without a server.</p>
     */
    static boolean claimRefreshSlot(long now) {
        if (now - lastExhaustedRefreshMs <= EXHAUSTED_REFRESH_RETRY_MS) return false;
        lastExhaustedRefreshMs = now;
        return true;
    }

    /**
     * Last fetch per {@link FallbackBookPool} family, each on its own budget so neither the main window
     * nor another language's window competes with it.
     */
    private static final java.util.Map<String, Long> LAST_FALLBACK_REFRESH_MS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** {@link #claimRefreshSlot}'s twin for one {@link FallbackBookPool} family, same interval. */
    static boolean claimFallbackRefreshSlot(String family, long now) {
        if (family == null) return false;
        boolean[] claimed = {false};
        LAST_FALLBACK_REFRESH_MS.compute(family, (f, last) -> {
            if (last != null && now - last <= EXHAUSTED_REFRESH_RETRY_MS) return last;
            claimed[0] = true;
            return now;
        });
        return claimed[0];
    }


    /**
     * The {@link FallbackBookPool} window of each of this player's reading languages that the host's
     * window doesn't cover, fetching the next page of any with nothing left for them. {@code null} when
     * the pickup should wait for a fresh page of a used-up window that is already on its way. Languages the relay has no
     * books in are skipped — it would answer with English.
     */
    private static List<List<SharedBookPool.PoolBook>> readingWindows(ServerPlayer player,
            SharedBookSelector.PlayerContext ctx, boolean kidSafeFetch, long now) {
        BookLanguages.refreshIfStale(kidSafeFetch, now);
        String hostFamily = LanguageFamily.of(WorldLanguage.hostLocale(player.getServer()));
        List<List<SharedBookPool.PoolBook>> windows = new java.util.ArrayList<>();
        for (String family : ctx.readingFamilies().keySet()) {
            if (family.equals(hostFamily) || BookLanguages.knownEmpty(family)) continue;
            List<SharedBookPool.PoolBook> window = FallbackBookPool.snapshot(family);
            // Nothing left for them in this language — fetch its next page and wait for it (as the main
            // window does), or every pickup until it lands would go to the other languages. A fetch that
            // brought new books may be repeated at once (a burst of pickups can use a page up within
            // seconds); once one brings nothing, the per-family throttle lets pickups through instead.
            if (SharedBookSelector.needsFamilyFetch(window, family, ctx)) {
                if (FallbackBookPool.isInFlight(family)) return null;
                if (claimFallbackRefreshSlot(family, now) || FallbackBookPool.lastFetchWasProductive(family)) {
                    FallbackBookPool.refreshAsync(family,
                            WorldLanguage.hostUuidConsented(player.getServer()), kidSafeFetch);
                    if (FallbackBookPool.isInFlight(family)) return null;
                }
            }
            windows.add(window);
        }
        return windows;
    }

    private static boolean resolvePending(ServerPlayer player, ItemStack stack) {
        if (!SharedBookGate.canDiscover()) return false;
        ServerLevel ow = overworldOf(player);
        if (ow == null) return false;
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        java.util.UUID uuid = player.getUUID();

        if (SharedBookPool.isEmpty()) return false;

        // Window exhausted for this player? Pull the relay's next weight tier BEFORE selecting, and if
        // that fetch is in flight, defer rather than resolving — otherwise the selector can only relax
        // and re-serve a book they just had, which is precisely the repeat we are trying to avoid. The
        // 1s inventory sweep retries, so the book resolves a moment later out of the FRESH window.
        // A failed/unreachable fetch clears the in-flight flag, so this can never wedge: the next sweep
        // falls through and serves a repeat rather than leaving a built-in book forever.
        if (windowExhaustedFor(run)) {
            // Defer only while a fresh window is genuinely on its way. Refresh at most once per
            // EXHAUSTED_REFRESH_RETRY_MS: when a COMPLETED refresh brought nothing new (a small or
            // fully-served pool — the relay has no fresh tier to give), fall through so the selector
            // can relax to a repeat. Previously this re-fired a fetch and deferred on EVERY sweep,
            // wedging pending placeholders forever as unburnable built-in books once the whole pool
            // had been served (observed against a 3-book test pool).
            if (SharedBookPool.isRefreshInFlight()) return false;
            if (claimRefreshSlot(System.currentTimeMillis())) {
                SharedBookPool.refreshAsync(WorldLanguage.hostLocale(player.getServer()),
                        WorldLanguage.hostUuidConsented(player.getServer()),
                        WorldLanguage.hostFetchesKidSafeBooks(player.getServer()));
                if (SharedBookPool.isRefreshInFlight()) return false;
            }
            // Recent refresh already completed with nothing new — fall through; selector relaxes.
        }
        SharedBookSelector.PlayerContext ctx = new SharedBookSelector.PlayerContext(
            // THIS holder's locale, not the world/host language: the pool is host-scoped at fetch time,
            // but which of those books count as "my language" is per-player.
            WorldInfoReporter.clientLanguage(player),
            // GLOBAL read history: the client's cross-world read set, login-synced into the per-player
            // server mirror (SharedBookReadMirror). Replaces the retired per-world NarrativeProgressData
            // set, so a book read in another world still reads as "read" here. This is the fallback for
            // unread-first; the relay's &uuid= pool personalisation is the primary global signal.
            id -> SharedBookReadMirror.has(player, id),
            run::wasServed,
            id -> { Integer c = run.servedCarriage(id); return c == null ? 0 : c; },
            run.travelledCarriageIndex(),
            DungeonTrainConfig.getSharedBookRepeatCarriages(),
            // THIS holder's mode, not the host's — the snapshot is world-shared, so a child on an
            // adult's server is filtered down to kid-safe books right here, at the moment of pickup.
            ContentModeMirror.isKid(player),
            // THIS holder's political-filter answer, for the same reason as the locale above: the pool
            // is shared, the preference is not.
            PoliticalFilterMirror.isEnabled(player),
            // Books THIS holder wrote. The sign-book mixin submits the player's name as the author,
            // and names are unique, so a name match is authorship. A renamed player's old books just
            // read as somebody else's — the behaviour before this existed.
            SharedBookSelector.isOwnBy(player.getName().getString()),
            // Every language THIS holder reads, with its weight (just the game language unless they
            // added more in Options) — each pick's language is rolled by weight.
            ReadingLanguagesMirror.families(player));
        // Fallback-language mix: once only this player's own books are left unread in their language
        // (and they are a real share of it), the selector mixes in another language — English, or for
        // an English player the biggest other one. Both the language list and that language's window
        // are fetched lazily, only when a pickup actually needs them.
        boolean kidSafeFetch = WorldLanguage.hostFetchesKidSafeBooks(player.getServer());
        long now = System.currentTimeMillis();
        // Extra reading languages: every one the host's window doesn't cover gets its own window. A
        // pickup waits (the 1s sweep retries) while a still-empty one is on its way, so a newly added
        // language gets its share from the first book rather than after a few.
        List<SharedBookPool.PoolBook> pool = SharedBookPool.snapshot();
        if (ctx.readingFamilies().size() > 1) {
            List<List<SharedBookPool.PoolBook>> windows = readingWindows(player, ctx, kidSafeFetch, now);
            if (windows == null) return false;
            pool = SharedBookSelector.withWindows(pool, windows);
        }
        String fallbackFamily = BookLanguages.fallbackFamilyFor(ctx.readingFamilies().keySet());
        if (fallbackFamily == null) BookLanguages.refreshIfStale(kidSafeFetch, now);
        List<SharedBookPool.PoolBook> fallback = FallbackBookPool.snapshot(fallbackFamily);
        if (SharedBookSelector.needsFallbackFetch(pool, fallbackFamily, fallback, ctx)
                && claimFallbackRefreshSlot(fallbackFamily, now)) {
            FallbackBookPool.refreshAsync(fallbackFamily,
                    WorldLanguage.hostUuidConsented(player.getServer()), kidSafeFetch);
        }
        long seed = seedFor(ow, uuid, stack);
        // Favourite Author: a share of books come from the authors this player follows, while any are unread.
        Optional<SharedBookPool.PoolBook> chosen =
            games.brennan.dungeontrain.perks.effects.archivist.follow.FavouriteAuthorBooks.pick(player, ctx, seed);
        // Book replies: sometimes the next reply in a chain this player has been reading.
        if (chosen.isEmpty()) chosen = games.brennan.dungeontrain.narrative.reply.ReplyLoot.pick(uuid, ctx, seed);
        if (chosen.isEmpty()) chosen = SharedBookSelector.select(pool, fallbackFamily, fallback, ctx, seed);
        // Defensive only. The selector relaxes its per-life dedup on exhaustion, so it yields a book
        // whenever the pool has one — the built-in placeholder therefore survives ONLY when the relay is
        // unreachable / has no approved books, never merely because this player has already seen everything.
        if (chosen.isEmpty()) return false;
        applyResolvedBook(player, stack, chosen.get(), run);

        // Serving that book may have just drained the window — pull the next tier now so the NEXT pickup
        // already has fresh content waiting (the pre-select guard above then has nothing to wait for).
        // Throttled on the SAME budget as that guard: ungated, this fired once per pickup for as long
        // as the window stayed exhausted. See claimRefreshSlot.
        if (windowExhaustedFor(run) && claimRefreshSlot(System.currentTimeMillis())) {
            SharedBookPool.refreshAsync(WorldLanguage.hostLocale(player.getServer()),
                    WorldLanguage.hostUuidConsented(player.getServer()),
                    WorldLanguage.hostFetchesKidSafeBooks(player.getServer()));
        }
        return true;
    }

    /**
     * Turn a resolved placeholder into the community book {@code book}, and record that it was served.
     *
     * <p>Shared by both resolution paths — the ordinary mixed pool and an author-locked portal room —
     * so a locked book carries exactly the same identity, burn and read-tracking markers an ordinary
     * one does. Anything only one path did would show up later as a book that cannot burn, or one the
     * author-stats line never recognises.</p>
     */
    private static void applyResolvedBook(ServerPlayer player, ItemStack stack,
                                          SharedBookPool.PoolBook book, PlayerRunState run) {
        ItemStack shared = SharedBookPool.buildStack(book);
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, shared.get(DataComponents.WRITTEN_BOOK_CONTENT));
        RandomBookTag.clearIdentity(stack);   // drop stale dt_random_book* keys (incl. any held marker)
        PlayerBookPendingTag.clear(stack);    // resolved — no longer pending
        SharedBookFoundTag.stamp(stack);      // it's now a discovered player book
        SharedBookReadTag.stampId(stack, book.id());
        games.brennan.dungeontrain.narrative.reply.ReplyBooks.stampIfReply(stack, book.id());
        games.brennan.dungeontrain.narrative.reply.ReplyMail.noteObtained(player, book.id());
        // If this stack is being resolved while ALREADY in a hand slot (equipment-change path, or the
        // sweep catching a held book), no further equipment change will fire to stamp the shared-found
        // held marker — stamp it now so the burn-after-reading flow works on this very hold.
        if (stack == player.getMainHandItem() || stack == player.getOffhandItem()) {
            SharedBookFoundTag.markHeld(stack);
        }
        run.markServed(book.id(), run.travelledCarriageIndex()); // per-life dedup + far-behind escape
        // Favourite Author: counted for this life's finds, and the writer offered to the Follow box.
        games.brennan.dungeontrain.perks.effects.archivist.follow.FollowService.recordFound(
            player, book.authorToken(), book.author());
        LOGGER.info("[DungeonTrain] PlayerBook: resolved pending placeholder to community book {} (for {})",
            book.id(), player.getName().getString());
    }

    /**
     * The selection seed for one pickup.
     *
     * <p>Varies per stack as well as per tick: a sweep resolving several placeholders in the SAME tick
     * would otherwise feed the selector an identical seed and hand out the same book for each.</p>
     */
    private static long seedFor(ServerLevel ow, java.util.UUID uuid, ItemStack stack) {
        return ow.getGameTime() ^ uuid.getLeastSignificantBits()
            ^ (System.identityHashCode(stack) * 0x9E3779B9L);
    }

    /** True when {@code run} has been served every book in the current pool window — nothing new is left to offer. */
    private static boolean windowExhaustedFor(PlayerRunState run) {
        for (SharedBookPool.PoolBook b : SharedBookPool.snapshot()) {
            if (!run.wasServed(b.id())) return false;
        }
        return true;
    }

    private static ServerLevel overworldOf(Player player) {
        MinecraftServer server = player.getServer();
        if (server == null) return null;
        return server.overworld();
    }
}
