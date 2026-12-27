package games.brennan.dungeontrain.player;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The saved recipe book only grows. The cached methods need FML's game dir, so these drive the file layer. */
final class GlobalRecipesKnownTest {

    private static final ResourceLocation TORCH = ResourceLocation.parse("minecraft:torch");
    private static final ResourceLocation CHEST = ResourceLocation.parse("minecraft:chest");
    private static final ResourceLocation REMOVED = ResourceLocation.parse("gone_mod:gadget");

    @Test
    @DisplayName("save then read gives every recipe back, even one no mod provides")
    void roundTrip(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("stats").resolve("p-recipes.json");
        GlobalRecipesKnown.save(file, Set.of(TORCH, REMOVED));
        assertEquals(Set.of(TORCH, REMOVED), GlobalRecipesKnown.read(file));
    }

    @Test
    @DisplayName("an older snapshot written late never drops a recipe already saved")
    void neverShrinks(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("p-recipes.json");
        GlobalRecipesKnown.save(file, Set.of(TORCH, CHEST));
        GlobalRecipesKnown.save(file, Set.of(REMOVED));
        assertEquals(Set.of(TORCH, CHEST, REMOVED), GlobalRecipesKnown.read(file));
    }

    @Test
    @DisplayName("no file reads as empty")
    void missingIsEmpty(@TempDir Path dir) throws IOException {
        assertEquals(Set.of(), GlobalRecipesKnown.read(dir.resolve("absent.json")));
    }

    @Test
    @DisplayName("a file that doesn't parse is kept aside, not written over")
    void unreadableKeptAside(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("p-recipes.json");
        Files.writeString(file, "{ not json");
        assertNull(GlobalRecipesKnown.read(file));

        GlobalRecipesKnown.save(file, Set.of(TORCH));

        assertEquals(Set.of(TORCH), GlobalRecipesKnown.read(file));
        try (var files = Files.list(dir)) {
            assertEquals(1, files.filter(p -> p.getFileName().toString().contains(".unreadable-")).count());
        }
    }

    @Test
    @DisplayName("after a profile reset the old recipes don't come back with the next save")
    void deleteStartsAgain(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("p-recipes.json");
        UUID uuid = UUID.randomUUID();
        GlobalRecipesKnown.save(file, Set.of(TORCH));

        assertTrue(GlobalRecipesKnown.delete(uuid, file));
        assertFalse(GlobalRecipesKnown.delete(uuid, file));

        GlobalRecipesKnown.save(file, Set.of(CHEST));
        assertEquals(Set.of(CHEST), GlobalRecipesKnown.read(file));
    }
}
