package games.brennan.dungeontrain.tribute;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Whether this server's world has any tribute to pay, per room key: a cell that rolls a tribute vault as
 * one of several vaults places it only in one that does ({@code ContainerContentsPlacement}), and stamps a
 * plain trial vault otherwise. A room built around a tribute vault places it either way.
 *
 * <p>Read from every saved Tribute Chest the first time it is asked after a server starts, then switched
 * on by the first deposit, and never switched back while the server runs: a carriage's vault type
 * does not flip back and forth as players empty and fill their chests.</p>
 */
public final class TributeWorldFlag {

    private static final Map<String, Boolean> ON = new ConcurrentHashMap<>();

    private TributeWorldFlag() {}

    public static boolean isOn(String key) {
        return ON.computeIfAbsent(key, TributeChestStore.DEFAULT::anyHasItems);
    }

    static void latch(String key) {
        ON.put(key, true);
    }

    static void clear() {
        ON.clear();
    }
}
