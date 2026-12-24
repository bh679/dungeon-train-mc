package games.brennan.dungeontrain.narrative;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.SharedBookGate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;

/**
 * Gives a chiseled bookshelf its real books as soon as it loads, so what a player reads off the shelf
 * (Jade's label, say) is the book they take.
 *
 * <p>Everywhere else a community book is chosen when it reaches a player's inventory, because the
 * choice is per player. A shelf shows each book's title before anyone takes it, so here the choice is
 * made early, for the nearest player, and only <em>shown</em>: the stack stays pending and gains a
 * {@link ShelfPickTag}. Taking it makes it found ({@link PendingBookPicker#resolvePending}). The mod's
 * own books, which are swapped at take when the player has seen them, get that swap early too
 * ({@link ShelfRandomBooks}).</p>
 *
 * <h3>When</h3>
 * <ul>
 *   <li><b>Contents loaded</b> ({@link #onContentsLoaded}, from the shelf's {@code loadAdditional}): a
 *       shelf read from disk when its chunk loads — a train carriage or a dimensional tile coming
 *       back — or stamped from a template. Every pending book is picked, including ones an earlier
 *       load already picked, so a shelf that unloads and returns offers new books.</li>
 *   <li><b>Filled in place</b> ({@link #onFilled}, from {@code ChiseledBookshelfSync}): only books not
 *       yet picked, so nothing changes under a player's eyes.</li>
 * </ul>
 * <p>Nothing is written when a shelf unloads. The saved books keep their mark and are picked again
 * by the next load.</p>
 *
 * <p>The work happens on the next server tick rather than in the load itself: a loading shelf may not
 * have a level yet, and may be loading off the server thread. A shelf with no player to pick for, or
 * whose pool is not ready, is tried again once a second for a while.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ShelfBookLoader {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How often waiting shelves are tried, and shown books are recounted. */
    static final int PASS_INTERVAL_TICKS = 20;

    /** Passes a shelf may wait for a player, a level or the pool before it is given up on (five minutes). */
    static final int MAX_PASSES = 300;

    /** What a waiting shelf still needs. */
    record Waiting(boolean repick, int passes) {

        /** A new request merged into this one: a re-pick, once asked for, stays asked for. */
        Waiting merge(boolean alsoRepick) {
            return new Waiting(repick || alsoRepick, 0);
        }

        Waiting anotherPass() {
            return new Waiting(repick, passes + 1);
        }
    }

    /** Shelves waiting for their books. Written from any thread, drained on the server thread. */
    private static final Map<ChiseledBookShelfBlockEntity, Waiting> WAITING = new ConcurrentHashMap<>();

    /** Book ids each loaded shelf is showing: held back from other shelves and from pickups. */
    private static final Map<ChiseledBookShelfBlockEntity, Set<Integer>> SHOWN = new ConcurrentHashMap<>();

    private static volatile boolean freshRequests = false;

    private ShelfBookLoader() {}

    /** A shelf's contents were just read from saved data: pick every pending book afresh. */
    public static void onContentsLoaded(ChiseledBookShelfBlockEntity shelf) {
        request(shelf, true);
    }

    /** A shelf was just filled in place: pick the books that have not been picked. */
    public static void onFilled(ChiseledBookShelfBlockEntity shelf) {
        request(shelf, false);
    }

    private static void request(ChiseledBookShelfBlockEntity shelf, boolean repick) {
        // No server in this game (a client on someone else's server): nothing would ever drain the queue.
        if (shelf == null || ServerLifecycleHooks.getCurrentServer() == null) return;
        WAITING.merge(shelf, new Waiting(repick, 0), (old, fresh) -> old.merge(repick));
        freshRequests = true;
    }

    /** Whether community book {@code id} is showing on a loaded shelf. */
    public static boolean isShown(int id) {
        for (Set<Integer> ids : SHOWN.values()) {
            if (ids.contains(id)) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        boolean passDue = server.getTickCount() % PASS_INTERVAL_TICKS == 0;
        if (!freshRequests && !passDue) return;
        freshRequests = false;
        if (passDue) recountShown();
        if (WAITING.isEmpty()) return;
        Iterator<Map.Entry<ChiseledBookShelfBlockEntity, Waiting>> it = WAITING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<ChiseledBookShelfBlockEntity, Waiting> entry = it.next();
            ChiseledBookShelfBlockEntity shelf = entry.getKey();
            Waiting waiting = entry.getValue();
            boolean done;
            try {
                done = fill(server, shelf, waiting.repick());
            } catch (RuntimeException e) {
                // Never let one shelf stop the rest, or the tick.
                LOGGER.warn("[DungeonTrain] ShelfBooks: could not pick books for the shelf at {}: {}",
                        shelf.getBlockPos(), e.toString());
                done = true;
            }
            if (done || waiting.passes() >= MAX_PASSES) {
                it.remove();
            } else if (passDue) {
                entry.setValue(waiting.anotherPass());
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        WAITING.clear();
        SHOWN.clear();
    }

    /**
     * Pick the books of one shelf. Returns whether the shelf is finished with: every pending book has
     * its pick and every built-in book is settled, or the shelf is gone, or it holds neither kind.
     */
    private static boolean fill(MinecraftServer server, ChiseledBookShelfBlockEntity shelf, boolean repick) {
        if (shelf.isRemoved()) return true;
        if (shelf.getLevel() == null) return false;                        // not placed yet, or never will be
        if (!(shelf.getLevel() instanceof ServerLevel level)) return true; // the client's copy
        if (!hasPendingBook(shelf)) return true;
        ServerPlayer player = playerFor(server, level, shelf.getBlockPos());
        if (player == null) return false;

        Set<Integer> showing = new HashSet<>();
        // A shelf that comes back offers new books, not the ones it showed last time.
        Set<Integer> shownLastTime = repick ? shownOn(shelf) : Set.of();
        Set<String> builtIn = new HashSet<>();
        long seed = level.getGameTime() ^ shelf.getBlockPos().asLong();
        boolean changed = false;
        boolean complete = true;
        for (int slot = 0; slot < shelf.getContainerSize(); slot++) {
            ItemStack stack = shelf.getItem(slot);
            if (stack.isEmpty() || !stack.is(Items.WRITTEN_BOOK)) continue;
            if (PlayerBookPendingTag.isPending(stack)) {
                Optional<ShelfPickTag.Pick> current = ShelfPickTag.read(stack);
                if (current.isPresent() && !repick) {
                    showing.add(current.get().id());
                    continue;
                }
                IntPredicate heldBack = id -> showing.contains(id) || shownLastTime.contains(id) || isShown(id);
                Optional<SharedBookPool.PoolBook> chosen = SharedBookGate.canDiscover()
                        ? PendingBookPicker.pick(player, stack, heldBack) : Optional.empty();
                if (chosen.isEmpty()) {
                    if (current.isPresent()) {
                        showing.add(current.get().id()); // keeps the book it shows until a new one can be picked
                    } else if (repick || !ShelfRandomBooks.isSettled(stack)) {
                        // No community book to be had: it stays a built-in stand-in, settled like one.
                        changed |= ShelfRandomBooks.settle(player, stack, builtIn, seed + slot * 0x9E3779B97F4A7C15L);
                    }
                    // With discovery on, a book may still come: keep waiting. Off, there is nothing to wait for.
                    if (SharedBookGate.canDiscover()) complete = false;
                    continue;
                }
                PendingBookPicker.writeContent(stack, chosen.get());
                ShelfPickTag.stamp(stack, ShelfPickTag.Pick.of(chosen.get()));
                ShelfRandomBooks.clear(stack);
                showing.add(chosen.get().id());
                changed = true;
                LOGGER.debug("[DungeonTrain] ShelfBooks: slot {} at {} shows community book {} (re-pick {})",
                        slot, shelf.getBlockPos(), chosen.get().id(), repick);
            } else if (LeaderboardBookPendingTag.isPending(stack)) {
                // The board comes from the stamped seed, so the title is right for everyone. The closing
                // line is this player's rank; the marker stays, and whoever takes the book gets their own.
                Optional<ItemStack> built = LeaderboardBookFactory.roll(
                        LeaderboardBookPendingTag.seed(stack, 0L), player.getUUID());
                if (built.isEmpty()) {
                    complete = false; // no board fetched yet
                    continue;
                }
                WrittenBookContent content = built.get().get(DataComponents.WRITTEN_BOOK_CONTENT);
                if (content != null && !Objects.equals(content, stack.get(DataComponents.WRITTEN_BOOK_CONTENT))) {
                    stack.set(DataComponents.WRITTEN_BOOK_CONTENT, content);
                    changed = true;
                }
            } else if (repick || !ShelfRandomBooks.isSettled(stack)) {
                // One of the mod's own books: swapped now if this player has seen it, not at take.
                changed |= ShelfRandomBooks.settle(player, stack, builtIn, seed + slot * 0x9E3779B97F4A7C15L);
            }
        }
        SHOWN.put(shelf, showing);
        if (changed) {
            shelf.setChanged();
            level.sendBlockUpdated(shelf.getBlockPos(), shelf.getBlockState(), shelf.getBlockState(),
                    Block.UPDATE_CLIENTS);
            LOGGER.debug("[DungeonTrain] ShelfBooks: picked books for the shelf at {} (for {})",
                    shelf.getBlockPos(), player.getName().getString());
        }
        return complete;
    }

    private static boolean hasPendingBook(ChiseledBookShelfBlockEntity shelf) {
        for (int slot = 0; slot < shelf.getContainerSize(); slot++) {
            ItemStack stack = shelf.getItem(slot);
            if (stack.isEmpty() || !stack.is(Items.WRITTEN_BOOK)) continue;
            if (PlayerBookPendingTag.isPending(stack) || LeaderboardBookPendingTag.isPending(stack)) return true;
            if (RandomBookTag.read(stack).isPresent() && !RandomBookTag.isHeld(stack)) return true;
        }
        return false;
    }

    /**
     * The player a shelf's books are picked for: the nearest in its level, however far (a carriage's
     * blocks sit a long way from where the train is seen), else anyone on the server.
     */
    private static ServerPlayer playerFor(MinecraftServer server, ServerLevel level, BlockPos pos) {
        Player nearest = level.getNearestPlayer(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, -1.0,
                candidate -> candidate instanceof ServerPlayer && !(candidate instanceof FakePlayer));
        if (nearest instanceof ServerPlayer player) return player;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!(player instanceof FakePlayer)) return player;
        }
        return null;
    }

    /** Drop unloaded shelves and recount what the rest show, so a taken book stops being held back. */
    private static void recountShown() {
        Iterator<Map.Entry<ChiseledBookShelfBlockEntity, Set<Integer>>> it = SHOWN.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<ChiseledBookShelfBlockEntity, Set<Integer>> entry = it.next();
            ChiseledBookShelfBlockEntity shelf = entry.getKey();
            if (shelf.isRemoved()) {
                it.remove();
                continue;
            }
            Set<Integer> showing = shownOn(shelf);
            if (showing.isEmpty()) it.remove();
            else entry.setValue(showing);
        }
    }

    /** The picked book ids in {@code shelf}'s slots right now. */
    static Set<Integer> shownOn(ChiseledBookShelfBlockEntity shelf) {
        Set<Integer> showing = new HashSet<>();
        for (int slot = 0; slot < shelf.getContainerSize(); slot++) {
            ShelfPickTag.read(shelf.getItem(slot)).ifPresent(pick -> showing.add(pick.id()));
        }
        return showing;
    }
}
