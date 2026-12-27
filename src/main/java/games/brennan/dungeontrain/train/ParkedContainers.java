package games.brennan.dungeontrain.train;

import net.minecraft.core.BlockPos;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Storage blocks of one drifting build whose contents a player changed without it being uploaded yet
 * (taking, swapping, rearranging), each mapped to the contents signature from BEFORE the first such change.
 * Kept locally until {@link #release} runs, so a visit costs few relay deltas however many containers were
 * opened. Shared by carriages (keyed by plot position) and rooms (keyed by room-local offset).
 */
public final class ParkedContainers {

    private final Map<BlockPos, Long> parked = new ConcurrentHashMap<>();

    public boolean isEmpty() { return parked.isEmpty(); }

    /**
     * Flag a storage cell as changed locally. The FIRST signature wins, so the baseline stays the contents
     * before this build's edits however many times the container is reopened.
     */
    public void park(BlockPos pos, long sigBefore) {
        parked.putIfAbsent(pos.immutable(), sigBefore);
    }

    /** Forget a cell: its current contents are being uploaded right now. */
    public void unpark(BlockPos pos) {
        parked.remove(pos);
    }

    public void clear() {
        parked.clear();
    }

    /**
     * Hand every parked cell whose live contents really differ from its baseline to {@code enqueue}, and
     * forget them. One emptied and refilled nets to nothing. {@code live} returns null when the container
     * cannot be read (unloaded, broken): such a cell is dropped rather than uploaded as whatever now stands
     * there (breaking a container is a block change of its own).
     *
     * <p>On a build already on the relay this always releases: taking items out must drain the relay copy,
     * or the next world to lease it is handed the same loot again. A fresh build is different, as sending
     * anything publishes it to the pool, so it releases only once it was block-edited this session; until
     * then everything stays parked, so a later edit still sends it.</p>
     *
     * @return how many cells were handed on
     */
    public int release(boolean onRelay, boolean blockEdited,
                       Function<BlockPos, StorageContents.Snapshot> live, Consumer<BlockPos> enqueue) {
        if (parked.isEmpty()) return 0;
        if (!onRelay && !blockEdited) return 0;
        int queued = 0;
        for (Map.Entry<BlockPos, Long> e : Map.copyOf(parked).entrySet()) {
            parked.remove(e.getKey());
            StorageContents.Snapshot snap = live.apply(e.getKey());
            if (snap == null || snap.sig() == e.getValue()) continue;
            enqueue.accept(e.getKey());
            queued++;
        }
        return queued;
    }
}
