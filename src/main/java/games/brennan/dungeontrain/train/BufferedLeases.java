package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.net.relay.SharedCarriageClient.PoolLease;

import java.util.Queue;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Taking a prefetched lease out of a buffer, shared by the carriage, group and room pools.
 *
 * <p>The relay is told which builds this world has already shown when a lease is asked for, but a lease
 * can then wait in its buffer for a long time, and the build can be shown here meanwhile under another
 * lease. So the list is checked again at the moment of use.</p>
 */
final class BufferedLeases {

    private BufferedLeases() {}

    /**
     * The first lease in {@code q} whose build is not in {@code shown}, or null when there is none. Every
     * lease passed over is given to {@code handBack}. {@code q} may be null (no buffer for that key yet).
     */
    static PoolLease pollUnshown(Queue<PoolLease> q, Set<Integer> shown, Consumer<PoolLease> handBack) {
        if (q == null) return null;
        PoolLease l;
        while ((l = q.poll()) != null) {
            if (!shown.contains(l.id())) return l;
            handBack.accept(l);
        }
        return null;
    }
}
