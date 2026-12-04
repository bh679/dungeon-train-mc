package games.brennan.dungeontrain.trader.broker;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The seams between the broker and the consignment trade system, which the UI and backend sessions
 * fill in. Until a handler is registered, or when the gate turns a player away, a broker answers with
 * their "no business" line and has no news for anyone.
 */
public final class ConsignmentScreens {

    private static volatile BiConsumer<ServerPlayer, BrokerEntity> opener;
    private static volatile Predicate<UUID> newsSource = uuid -> false;
    private static volatile Function<UUID, ItemStack> waitingItemSource = uuid -> ItemStack.EMPTY;
    private static volatile Predicate<ServerPlayer> gate = player -> true;

    private ConsignmentScreens() {}

    /** Registers what opening a broker does (the consignment screen). Call once, from mod setup. */
    public static void setOpener(BiConsumer<ServerPlayer, BrokerEntity> handler) {
        opener = Objects.requireNonNull(handler, "handler");
    }

    /** Registers who may open the screen at all (e.g. only players who allow network access). */
    public static void setGate(Predicate<ServerPlayer> allowed) {
        gate = Objects.requireNonNull(allowed, "allowed");
    }

    /**
     * Registers the backend's "does this player have news" query: a sale, offers to decide, or
     * anything waiting to collect.
     */
    public static void setNewsSource(Predicate<UUID> source) {
        newsSource = Objects.requireNonNull(source, "source");
    }

    /**
     * Registers the backend's "what is waiting for this player" query: the item a trader holds up in
     * their crossed arms when that player comes near ({@code BrokerEvents}).
     */
    public static void setWaitingItemSource(Function<UUID, ItemStack> source) {
        waitingItemSource = Objects.requireNonNull(source, "source");
    }

    /** What a trader holds up for {@code player}, or {@link ItemStack#EMPTY}. Never throws. */
    public static ItemStack waitingItemFor(UUID player) {
        try {
            ItemStack stack = waitingItemSource.apply(player);
            return stack == null ? ItemStack.EMPTY : stack;
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * Opens {@code broker}'s consignment screen for {@code player}.
     *
     * @return false when no handler is registered yet, or the gate turns {@code player} away
     */
    public static boolean open(ServerPlayer player, BrokerEntity broker) {
        BiConsumer<ServerPlayer, BrokerEntity> handler = opener;
        if (handler == null || !gate.test(player)) return false;
        // The window itself holds the pack open while it is open (BrokerEntity#addViewer).
        broker.release(); // the window shows what's waiting now; no need to hold it up as well
        handler.accept(player, broker);
        return true;
    }

    /**
     * Call when {@code player} closes the consignment window {@code viewer} on a trader: the pack swings
     * back once no window is left open on them. Safe to call more than once.
     */
    public static void closed(ServerPlayer player, BrokerEntity broker, Object viewer) {
        if (broker != null) broker.removeViewer(viewer);
    }

    /** Whether {@code player} has anything new at the brokers. Never throws. */
    public static boolean hasNewsFor(UUID player) {
        try {
            return newsSource.test(player);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
