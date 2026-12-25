package games.brennan.dungeontrain.chest;

import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Every place in Dungeon Train that touches a player's Ender Chest, counted. A writer that does not go through
 * {@link ChestWrites} has its change put back by {@link ChestGuard}, which would look like items vanishing. So a
 * new use fails here until it has been looked at: wrap it in {@code ChestWrites.write} if it changes the chest
 * (and {@code ChestWrites.checkpoint} to save it), then change the count.
 */
final class ChestAccessSourceScanTest {

    private static final Pattern CHEST = Pattern.compile("getEnderChestInventory\\(|dungeontrain\\$[gs]etEnderChestInventory\\(");
    /** What has EnderChestPersistence write or swap the chest. */
    private static final Pattern STORE = Pattern.compile("EnderChestStore\\.(checkpoint|refreshSlot|swapGameMode|save|flush|flushAll|restore|evict)\\(");
    private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/|//[^\\n]*", Pattern.DOTALL);

    private static final Map<String, Integer> CHEST_USES = new TreeMap<>(Map.ofEntries(
        // The guard itself.
        Map.entry("chest/ChestGuard.java", 4), Map.entry("chest/ChestFileRecord.java", 1),
        // Writers, every one inside ChestWrites.write.
        Map.entry("compat/photo/album/StashPhotos.java", 2), Map.entry("event/LiveHeadpieceLootGate.java", 1),
        Map.entry("hack/HackReach.java", 2), Map.entry("loot/VaultFindStamper.java", 1),
        Map.entry("loot/VaultFindHolders.java", 1),   // read only: looks for a number 1 item, changes nothing
        Map.entry("player/EnderChestExpansion.java", 4), Map.entry("player/EnderChestRestore.java", 1),
        Map.entry("player/LoseAllOnDeath.java", 3), Map.entry("portal/tribute/TributeVisitRestore.java", 2),
        Map.entry("provenance/HackSweep.java", 1), Map.entry("provenance/HackedFlagSweep.java", 1),
        Map.entry("tribute/TributeHopperCapabilities.java", 1),
        Map.entry("item/CosmicAppleEnderChestSweep.java", 1),
        // EnderChestCommit.writeAs holds other contents only while they are written, and puts the same stacks back.
        Map.entry("player/EnderChestCommit.java", 5),
        // Readers.
        Map.entry("backup/PlayerBackupEvents.java", 2),
        Map.entry("event/LiveEyeLootResolver.java", 1), Map.entry("player/FreePlayEnderChestMenu.java", 1),
        Map.entry("portal/tribute/TributeVisitChest.java", 1), Map.entry("tribute/EnderChestTributeHint.java", 1),
        // Only asks whether a screen's slots are the chest's: nothing in it is read or changed.
        Map.entry("world/WorldStorageSave.java", 1),
        // Slots on an open screen, which the guard watches like the chest's own.
        Map.entry("tribute/stash/StashSources.java", 1),
        // The accessor, and a dev command that puts the slot it borrows back before it returns.
        Map.entry("mixin/PlayerEnderChestAccessor.java", 2), Map.entry("command/HackCheckDebug.java", 1)));

    private static final Map<String, Integer> STORE_USES = new TreeMap<>(Map.of(
        "chest/ChestWrites.java", 1, "compat/EnderChestLockBridge.java", 1, "compat/EnderChestResetBridge.java", 1));

    @Test
    @DisplayName("every use of the live chest has been looked at")
    void chestUses() throws IOException {
        assertEquals(CHEST_USES, count(CHEST));
    }

    @Test
    @DisplayName("the chest is written to disk through ChestWrites only")
    void storeUses() throws IOException {
        assertEquals(STORE_USES, count(STORE));
    }

    private static Map<String, Integer> count(Pattern pattern) throws IOException {
        Path root = RepoPaths.root().resolve("src/main/java/games/brennan/dungeontrain");
        Map<String, Integer> out = new TreeMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                Matcher m = pattern.matcher(COMMENT.matcher(Files.readString(file)).replaceAll(""));
                int n = 0;
                while (m.find()) n++;
                if (n > 0) out.put(root.relativize(file).toString().replace('\\', '/'), n);
            }
        }
        return out;
    }
}
