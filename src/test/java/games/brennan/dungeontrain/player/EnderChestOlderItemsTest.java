package games.brennan.dungeontrain.player;

import games.brennan.dungeontrain.player.EnderChestOlderItems.Entry;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The note of older Ender Chest items, and the copies taken before a wipe. */
class EnderChestOlderItemsTest {

    private static HolderLookup.Provider registries;

    @TempDir
    Path dir;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    @Test
    @DisplayName("Each slot has its own entry, and one slot's change leaves the others")
    void perSlot() {
        Path chest = dir.resolve("player.dat");
        assertTrue(EnderChestOlderItems.read(chest, "survival", registries).isEmpty());
        ItemStack diamonds = new ItemStack(Items.DIAMOND, 5);
        EnderChestOlderItems.write(chest, "survival", new Entry(false, List.of(diamonds, ItemStack.EMPTY)), registries);
        EnderChestOlderItems.write(chest, "survival/hard", Entry.RELEASED, registries);

        Entry survival = EnderChestOlderItems.read(chest, "survival", registries).orElseThrow();
        assertFalse(survival.released());
        assertTrue(ItemStack.listMatches(List.of(diamonds), survival.items()));
        assertTrue(EnderChestOlderItems.read(chest, "survival/hard", registries).orElseThrow().released());
        assertTrue(EnderChestOlderItems.read(chest, "other", registries).isEmpty());
    }

    @Test
    @DisplayName("A broken file reads as no entry, which keeps the chest")
    void broken() throws IOException {
        Path chest = dir.resolve("player.dat");
        Files.writeString(EnderChestOlderItems.beside(chest), "not nbt");
        assertTrue(EnderChestOlderItems.read(chest, "survival", registries).isEmpty());
    }

    @Test
    @DisplayName("The first copy of a slot stays for good, the rest are the latest few")
    void copies() throws IOException {
        EnderChestWipeCopies copies = new EnderChestWipeCopies(dir);
        UUID player = UUID.randomUUID();
        for (int i = 0; i < EnderChestWipeCopies.RECENT + 5; i++) {
            ListTag chest = new ListTag();
            CompoundTag item = new CompoundTag();
            item.putInt("n", i);
            chest.add(item);
            assertTrue(copies.keep(player, "survival", () -> chest, 1000));
        }
        assertTrue(copies.keep(player, "survival/hard", ListTag::new, 1000));
        Path folder = dir.resolve(player.toString());
        CompoundTag first = NbtIo.readCompressed(folder.resolve("first-survival.dat"), NbtAccounter.unlimitedHeap());
        assertEquals(0, first.getList("survival", 10).getCompound(0).getInt("n"));
        try (Stream<Path> files = Files.list(folder)) {
            assertEquals(EnderChestWipeCopies.RECENT + 2, files.count());
        }
    }

    @Test
    @DisplayName("A copy that can't be written says so")
    void copyFails() throws IOException {
        Path file = Files.writeString(dir.resolve("file"), "in the way");
        assertFalse(new EnderChestWipeCopies(file).keep(UUID.randomUUID(), "survival", ListTag::new, 1));
    }

    @Test
    @DisplayName("Forgetting one slot leaves every other entry")
    void forgetOne() {
        Path chest = dir.resolve("player.dat");
        assertTrue(EnderChestOlderItems.forget(chest, "survival|perktest"), "nothing there yet");
        EnderChestOlderItems.write(chest, "survival", Entry.RELEASED, registries);
        EnderChestOlderItems.write(chest, "survival|perktest", Entry.RELEASED, registries);
        assertTrue(EnderChestOlderItems.forget(chest, "survival|perktest"));
        assertTrue(EnderChestOlderItems.read(chest, "survival|perktest", registries).isEmpty());
        assertTrue(EnderChestOlderItems.read(chest, "survival", registries).orElseThrow().released());
    }

    @Test
    @DisplayName("The played-before flag sits beside the chests' entries and leaves them alone")
    void playedBeforeFlag() {
        Path chest = dir.resolve("player.dat");
        assertTrue(EnderChestOlderItems.playedBefore(chest).isEmpty(), "never decided");
        assertFalse(EnderChestOlderItems.hasAnyEntry(chest));
        assertTrue(EnderChestOlderItems.markPlayedBefore(chest, false));
        assertFalse(EnderChestOlderItems.hasAnyEntry(chest), "the flag is not a chest");
        EnderChestOlderItems.write(chest, "survival", Entry.RELEASED, registries);
        assertTrue(EnderChestOlderItems.hasAnyEntry(chest));
        assertEquals(java.util.Optional.of(false), EnderChestOlderItems.playedBefore(chest), "writing a chest keeps the flag");
        assertTrue(EnderChestOlderItems.markPlayedBefore(chest, true));
        assertEquals(java.util.Optional.of(true), EnderChestOlderItems.playedBefore(chest));
        assertTrue(EnderChestOlderItems.read(chest, "survival", registries).orElseThrow().released(), "and the flag keeps the chest");
        assertTrue(EnderChestOlderItems.forget(chest, "survival"));
        assertEquals(java.util.Optional.of(true), EnderChestOlderItems.playedBefore(chest), "forgetting a chest keeps the flag");
    }

    @Test
    @DisplayName("A write that fails changes nothing that is read afterwards")
    void failedWriteIsNotRemembered() throws IOException {
        Path chest = dir.resolve("player.dat");
        assertTrue(EnderChestOlderItems.markPlayedBefore(chest, true));
        Files.createDirectory(dir.resolve(EnderChestOlderItems.beside(chest).getFileName() + ".tmp"));
        assertFalse(EnderChestOlderItems.markPlayedBefore(chest, false));
        assertFalse(EnderChestOlderItems.write(chest, "survival", Entry.RELEASED, registries));
        assertFalse(EnderChestOlderItems.forget(chest, EnderChestOlderItems.PLAYED_BEFORE));
        assertEquals(java.util.Optional.of(true), EnderChestOlderItems.playedBefore(chest));
        assertTrue(EnderChestOlderItems.read(chest, "survival", registries).isEmpty());
    }
}
