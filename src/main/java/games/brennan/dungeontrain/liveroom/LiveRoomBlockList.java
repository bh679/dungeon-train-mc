package games.brennan.dungeontrain.liveroom;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;

/**
 * One number for every block a world knows. Block changes cross between two worlds as names
 * ({@code minecraft:oak_stairs[facing=north]}), so both must know the same blocks with the same
 * properties and values, or a name from one means nothing in the other. Two worlds with the same
 * number can read each other's names.
 *
 * <p>Plain Java: the caller reads the game's block registry and hands in one {@link #line} per block.</p>
 */
public final class LiveRoomBlockList {

    private LiveRoomBlockList() {}

    /**
     * One block as text: its name, then each property with its values, properties in name order and
     * values in the order given (the game's own, which is fixed for a block).
     *
     * @param name       the block's registry name, {@code minecraft:oak_stairs}
     * @param properties property name to its value names
     */
    public static String line(String name, Map<String, List<String>> properties) {
        StringBuilder out = new StringBuilder(name).append('[');
        boolean first = true;
        for (Map.Entry<String, List<String>> property : new TreeMap<>(properties).entrySet()) {
            if (!first) out.append(';');
            first = false;
            out.append(property.getKey()).append('=').append(String.join(",", property.getValue()));
        }
        return out.append(']').toString();
    }

    /** The number for these blocks. The order they are handed in does not matter. */
    public static int hash(Collection<String> lines) {
        List<String> sorted = new ArrayList<>(lines);
        Collections.sort(sorted);
        CRC32 sum = new CRC32();
        for (String line : sorted) {
            sum.update(line.getBytes(StandardCharsets.UTF_8));
            sum.update('\n');
        }
        return (int) sum.getValue();
    }
}
