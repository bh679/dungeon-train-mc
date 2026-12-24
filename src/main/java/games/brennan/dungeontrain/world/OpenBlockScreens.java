package games.brennan.dungeontrain.world;

import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Which block each player's open screen belongs to, for {@link WorldStorageSave}.
 *
 * <p>A screen can change its block with no click to mark it, so the block of an open screen has to be looked
 * at again by every save. Looked at, not written: it is due only when its chunk holds something that is not
 * on disk yet. Before, the last block a player had ever clicked was written again by every save while any
 * screen of theirs was open, a wait of several milliseconds each for a chunk with nothing new in it.</p>
 *
 * <p>A screen is tied to a block when it opens right after the click on it, and only until it closes. When in
 * doubt a block is written once more, never left out: left out, an item ends up in two places.</p>
 *
 * <p>Server thread only.</p>
 */
final class OpenBlockScreens {

    /** A screen opens within the click that asked for it; one tick of slack for a block that answers late. */
    static final int PROMPT_TICKS = 1;

    private record Click(GlobalPos pos, int tick) {}

    private record Tie(GlobalPos pos, AbstractContainerMenu menu) {}

    /** The last storage block each player clicked that no screen has answered for yet. */
    private final Map<UUID, Click> clicks = new HashMap<>();
    /** The block each player's open screen belongs to. */
    private final Map<UUID, Tie> ties = new HashMap<>();
    /** Tied blocks with a chunk write queued since {@link #waited}: clean to look at, maybe not on disk yet. */
    private final Set<GlobalPos> queued = new HashSet<>();

    boolean isEmpty() {
        return ties.isEmpty();
    }

    void clicked(UUID player, GlobalPos pos, int tick) {
        clicks.put(player, new Click(pos, tick));
    }

    /**
     * A screen opened for {@code player}. It belongs to the block they clicked just now, unless it
     * {@code keepsItemsElsewhere} (a kept chest: its block holds nothing). A screen that opens later was not
     * asked for by that click; the click then waits for {@link #closed}.
     */
    void opened(UUID player, AbstractContainerMenu menu, int tick, boolean keepsItemsElsewhere) {
        Click click = clicks.get(player);
        if (click == null || tick - click.tick() > PROMPT_TICKS) return;
        clicks.remove(player);
        if (!keepsItemsElsewhere) ties.put(player, new Tie(click.pos(), menu));
    }

    /**
     * {@code player}'s screen closed, or they left: the blocks to write once more. That is the block the
     * screen belonged to, and a clicked block no screen was tied to (it may have had one all the same).
     * Both are forgotten.
     */
    Set<GlobalPos> closed(UUID player) {
        Set<GlobalPos> out = new HashSet<>();
        Tie tie = ties.remove(player);
        if (tie != null) out.add(tie.pos());
        Click click = clicks.remove(player);
        if (click != null) out.add(click.pos());
        return out;
    }

    /**
     * The tied blocks the save running now has to write: those whose chunk {@code changed} since it was
     * written, or had a write queued by the game since this class last waited for the disk. {@code showing}
     * answers the screen a player has open now; a tie whose screen went without a word is due once and dropped.
     */
    Set<GlobalPos> due(Function<UUID, AbstractContainerMenu> showing, Predicate<GlobalPos> changed) {
        Set<GlobalPos> out = new HashSet<>();
        for (Iterator<Map.Entry<UUID, Tie>> it = ties.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Tie> entry = it.next();
            Tie tie = entry.getValue();
            if (showing.apply(entry.getKey()) != tie.menu()) {
                out.add(tie.pos());
                it.remove();
            } else if (queued.contains(tie.pos()) || changed.test(tie.pos())) {
                out.add(tie.pos());
            }
        }
        return out;
    }

    /** The game queued a write of {@code chunk}: a tied block in it is not on disk until someone waits. */
    void chunkQueued(ResourceKey<Level> dimension, ChunkPos chunk) {
        for (Tie tie : ties.values()) {
            GlobalPos pos = tie.pos();
            if (pos.dimension() == dimension && WorldStorageSave.chunksOf(List.of(pos.pos())).contains(chunk)) queued.add(pos);
        }
    }

    /** {@code written} are on disk: every write queued for them has been waited for. */
    void waited(Set<GlobalPos> written) {
        queued.removeAll(written);
    }

    /** The block {@code player}'s open screen belongs to, or null. */
    @Nullable
    GlobalPos tiedTo(UUID player) {
        Tie tie = ties.get(player);
        return tie == null ? null : tie.pos();
    }

    void clear() {
        clicks.clear();
        ties.clear();
        queued.clear();
    }
}
