package games.brennan.dungeontrain.trader.broker;

import net.minecraft.server.level.ServerPlayer;

import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * The seams between the broker and the consignment trade system, which the UI and backend sessions
 * fill in. Until a handler is registered, or when the gate turns a player away, a broker answers with
 * their "no business" line and has no news for anyone.
 */
public final class ConsignmentScreens {

    private static volatile BiConsumer<ServerPlayer, BrokerEntity> opener;
    private static volatile Predicate<UUID> newsSource = uuid -> false;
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
     * Opens {@code broker}'s consignment screen for {@code player}.
     *
     * @return false when no handler is registered yet, or the gate turns {@code player} away
     */
    public static boolean open(ServerPlayer player, BrokerEntity broker) {
        BiConsumer<ServerPlayer, BrokerEntity> handler = opener;
        if (handler == null || !gate.test(player)) return false;
        broker.openPack(BrokerEntity.PACK_OPEN_UNTIL_CLOSED);
        handler.accept(player, broker);
        return true;
    }

    /**
     * Call when {@code player} closes a trader's consignment screen: the trader swings their pack back
     * onto their back. Safe to call more than once.
     */
    public static void closed(ServerPlayer player, BrokerEntity broker) {
        if (broker != null && broker.isAlive()) broker.closePack();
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
