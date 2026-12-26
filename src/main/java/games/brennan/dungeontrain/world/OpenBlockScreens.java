package games.brennan.dungeontrain.world;

import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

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
 * Which blocks each player's open screen belongs to, for {@link WorldStorageSave}.
 *
 * <p>A screen can change its block with no click to mark it, so the block of an open screen has to be looked
 * at again by every save. Looked at, not written: it is due only when its chunk holds something that is not
 * on disk yet. Before, the last block a player had ever clicked was written again by every save while any
 * screen of theirs was open, a wait of several milliseconds each for a chunk with nothing new in it.</p>
 *
 * <p>A screen is tied to the blocks its slots are in and, when they don't tell the whole story
 * ({@link ScreenBlocks}), to the last block the player clicked, however long ago: a screen may open ticks after
 * its click. The tie lasts until the screen closes. When in doubt a block is looked at, never left out: left out,
 * an item ends up in two places.</p>
 *
 * <p>Server thread only.</p>
 */
final class OpenBlockScreens {

    /** @param answered a screen has opened, or closed, since the click */
    private record Click(GlobalPos pos, boolean answered) {}

    private record Tie(Set<GlobalPos> blocks, AbstractContainerMenu menu) {}

    /** The last storage block each player clicked, until they leave. */
    private final Map<UUID, Click> clicks = new HashMap<>();
    /** The blocks each player's open screen belongs to. */
    private final Map<UUID, Tie> ties = new HashMap<>();
    /** Tied blocks with a chunk write queued since {@link #waited}: clean to look at, maybe not on disk yet. */
    private final Set<GlobalPos> queued = new HashSet<>();

    boolean isEmpty() {
        return ties.isEmpty();
    }

    void clicked(UUID player, GlobalPos pos) {
        clicks.put(player, new Click(pos, false));
    }

    /** A screen opened for {@code player} that changes {@code blocks}. */
    void opened(UUID player, AbstractContainerMenu menu, ScreenBlocks blocks) {
        Set<GlobalPos> out = new HashSet<>(blocks.known());
        Click click = clicks.get(player);
        if (click != null) {
            if (blocks.maybeOther()) out.add(click.pos());
            clicks.put(player, new Click(click.pos(), true));
        }
        if (out.isEmpty()) ties.remove(player);
        else ties.put(player, new Tie(Set.copyOf(out), menu));
    }

    /**
     * {@code player}'s screen closed: the blocks to write once more. Those are the blocks it belonged to, and a
     * clicked block no screen was heard to open for (it may have had one all the same). The click itself is
     * remembered: this close may be making room for the very screen it asked for.
     */
    Set<GlobalPos> closed(UUID player) {
        Set<GlobalPos> out = new HashSet<>();
        Tie tie = ties.remove(player);
        if (tie != null) out.addAll(tie.blocks());
        Click click = clicks.get(player);
        if (click != null && !click.answered()) {
            out.add(click.pos());
            clicks.put(player, new Click(click.pos(), true));
        }
        return out;
    }

    /** {@code player} left: the blocks to write once more, as {@link #closed}. Nothing of theirs is kept. */
    Set<GlobalPos> left(UUID player) {
        Set<GlobalPos> out = closed(player);
        clicks.remove(player);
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
                out.addAll(tie.blocks());
                it.remove();
            } else {
                for (GlobalPos pos : tie.blocks()) if (queued.contains(pos) || changed.test(pos)) out.add(pos);
            }
        }
        return out;
    }

    /** The game queued a write of {@code chunk}: a tied block in it is not on disk until someone waits. */
    void chunkQueued(ResourceKey<Level> dimension, ChunkPos chunk) {
        for (Tie tie : ties.values()) {
            for (GlobalPos pos : tie.blocks()) {
                if (pos.dimension() == dimension && WorldStorageSave.chunksOf(List.of(pos.pos())).contains(chunk)) queued.add(pos);
            }
        }
    }

    /** {@code written} are on disk: every write queued for them has been waited for. */
    void waited(Set<GlobalPos> written) {
        queued.removeAll(written);
    }

    /** The blocks {@code player}'s open screen belongs to. */
    Set<GlobalPos> tiedTo(UUID player) {
        Tie tie = ties.get(player);
        return tie == null ? Set.of() : tie.blocks();
    }

    void clear() {
        clicks.clear();
        ties.clear();
        queued.clear();
    }
}
