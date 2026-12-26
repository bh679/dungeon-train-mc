package games.brennan.dungeontrain.train.memorial;

import games.brennan.dungeontrain.narrative.FlowerTributePool;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageGenerationConfig;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.ContentsFlip;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One memorial standing in a carriage of a train. Everything needed to give the carriage its ordinary contents back
 * travels with it.
 *
 * @param origin  the carriage's low corner in its plot
 * @param before  what stood inside before the memorial, floor included
 * @param owed    who it is waiting for, and the fewest carriages they have been from it
 * @param reached somebody it was for has stepped in: it stays for good
 * @param leaving everybody turned away: ordinary contents go back in as soon as the carriage is loaded and empty
 */
record MemorialRoom(Site site, FlowerTributePool.Book book, ContentsFlip.Flip flip, StructureTemplate before,
                    Map<UUID, Integer> owed, boolean reached, boolean leaving) {

    /** The carriage, with what its contents were rolled from. */
    record Site(UUID train, int carriage, BlockPos origin, CarriageVariant variant, CarriageDims dims,
                CarriageGenerationConfig config, int groupAnchorWorldX, boolean withoutEnemies) {

        int anchor() {
            return Math.floorDiv(carriage, config.groupSize()) * config.groupSize();
        }

        /** Low corner of the floor inside the walls. */
        BlockPos floor() {
            return origin.offset(1, 0, 1);
        }
    }

    MemorialRoom {
        owed = Map.copyOf(owed);
    }

    boolean isFor(FlowerTributePool.Book other) {
        return book.latch().equals(other.latch());
    }

    int distanceTo(int carriage) {
        return Math.abs(site.carriage() - carriage);
    }

    /** {@code player} is owed this one, {@code distance} carriages away at the closest. */
    MemorialRoom awaiting(UUID player, int distance) {
        Map<UUID, Integer> next = new HashMap<>(owed);
        next.merge(player, distance, Math::min);
        return new MemorialRoom(site, book, flip, before, next, reached, leaving);
    }

    MemorialRoom reachedBy(UUID player) {
        return new MemorialRoom(site, book, flip, before, without(player), true, false);
    }

    /** {@code player} turned away; the last to do so sends it off, unless someone has been inside. */
    MemorialRoom leftBy(UUID player) {
        Map<UUID, Integer> next = without(player);
        return new MemorialRoom(site, book, flip, before, next, reached, !reached && next.isEmpty());
    }

    private Map<UUID, Integer> without(UUID player) {
        Map<UUID, Integer> next = new HashMap<>(owed);
        next.remove(player);
        return next;
    }
}
