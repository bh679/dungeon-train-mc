package games.brennan.dungeontrain.editor;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Saving a blank document: the clear must survive a reload. With variants in a lower tier (another
 * package, or the bundled resource) an empty user-tier file is what hides them; with nothing beneath,
 * no file is left at all.
 */
final class VariantSidecarStoreBlankSaveTest {

    private static final String BUNDLED = "/data/dungeontrain/whole/room/basiccave1.variants.json";
    private static final String BUNDLED_BLANK = "/data/dungeontrain/contents/default.variants.json";
    private static final String NOT_BUNDLED = "/nowhere";
    private static final BlockPos CELL = new BlockPos(1, 1, 1);

    @TempDir
    Path temp;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void clearStore() {
        VariantSidecarStore.clearCache();
    }

    /** An address whose tiers are temp folders: the user's own, one lower package, then {@code bundled}. */
    record TieredAddress(Path root, String bundled) implements VariantAddress {
        @Override public String cacheKey() { return "blanktest:room"; }
        @Override public String userSubdir() { return "blanktest"; }
        @Override public String fileName() { return "room" + EXT; }
        @Override public Path userPath() { return root.resolve("user").resolve(fileName()); }
        Path packagePath() { return root.resolve("package").resolve(fileName()); }
        @Override public Path findUserFile() {
            if (Files.isRegularFile(userPath())) return userPath();
            return Files.isRegularFile(packagePath()) ? packagePath() : null;
        }
        @Override public String bundledResource() { return bundled; }
        @Override public Path sourcePath() {
            return root.resolve("src/main/resources/data/dungeontrain").resolve(fileName());
        }
        Path classpathTwin() {
            return root.resolve("build/resources/main/data/dungeontrain").resolve(fileName());
        }
    }

    private TieredAddress address(String bundled) {
        return new TieredAddress(temp, bundled);
    }

    private static List<VariantState> states() {
        return List.of(VariantState.of(Blocks.STONE.defaultBlockState()),
            VariantState.of(Blocks.COBBLESTONE.defaultBlockState()));
    }

    private static String withOneCell() {
        VariantDoc doc = VariantDoc.fromJsonText("", MirrorDefaults.NONE, "fixture", null);
        doc.put(CELL, states());
        return doc.toJsonText();
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    /** What {@code PortalRoomEditor.clearEverything} does to a room's sidecar. */
    private static void clearAndSave(VariantAddress address) throws IOException {
        VariantDoc doc = VariantSidecarStore.loadFor(address, null);
        for (CarriageVariantBlocks.Entry entry : doc.entries()) doc.remove(entry.localPos());
        VariantSidecarStore.save(address, doc);
    }

    private static int sizeAfterReload(VariantAddress address) {
        VariantSidecarStore.clearCache();
        return VariantSidecarStore.loadFor(address, null).size();
    }

    @Test
    @DisplayName("a cleared bundled sidecar stays cleared after the cache is dropped")
    void clearedBundledStaysCleared() throws IOException {
        TieredAddress address = address(BUNDLED);
        assertTrue(sizeAfterReload(address) > 0, "fixture: the bundled room has variants");

        clearAndSave(address);

        assertEquals(0, sizeAfterReload(address));
        assertTrue(Files.isRegularFile(address.userPath()), "an empty file hides the bundled one");
    }

    @Test
    @DisplayName("a cleared sidecar stays cleared when another package still holds variants")
    void clearedPackageStaysCleared() throws IOException {
        TieredAddress address = address(NOT_BUNDLED);
        write(address.packagePath(), withOneCell());
        assertEquals(1, sizeAfterReload(address));

        clearAndSave(address);

        assertEquals(0, sizeAfterReload(address));
        assertTrue(Files.isRegularFile(address.packagePath()), "the other package is not touched");
    }

    @Test
    @DisplayName("a lower tier that will not parse is hidden too, and does not fail the save")
    void unreadableLowerTierIsHidden() throws IOException {
        TieredAddress address = address(NOT_BUNDLED);
        write(address.userPath(), withOneCell());
        write(address.packagePath(), "{\"variants\": {");

        clearAndSave(address);

        assertEquals(0, sizeAfterReload(address));
    }

    @Test
    @DisplayName("nothing beneath, or only a blank bundled file: no user file is left")
    void blankWithNothingBeneathLeavesNoFile() throws IOException {
        for (String bundled : List.of(NOT_BUNDLED, BUNDLED_BLANK)) {
            TieredAddress address = address(bundled);
            assertEquals(0, sizeAfterReload(address), "fixture: no variants beneath");
            clearAndSave(address);
            assertFalse(Files.exists(address.userPath()), bundled);

            write(address.userPath(), withOneCell());
            VariantSidecarStore.clearCache();
            clearAndSave(address);
            assertFalse(Files.exists(address.userPath()), bundled);
        }
    }

    @Test
    @DisplayName("deleting the cleared sidecar brings the bundled one back")
    void deleteReturnsToBundled() throws IOException {
        TieredAddress address = address(BUNDLED);
        clearAndSave(address);

        assertTrue(VariantSidecarStore.delete(address));

        assertTrue(sizeAfterReload(address) > 0);
    }

    @Test
    @DisplayName("a variant added after a clear is saved, and is the only one")
    void addAfterClear() throws IOException {
        TieredAddress address = address(BUNDLED);
        clearAndSave(address);
        VariantDoc doc = VariantSidecarStore.loadFor(address, null);
        doc.put(CELL, states());
        VariantSidecarStore.save(address, doc);

        assertEquals(1, sizeAfterReload(address));
    }

    @Test
    @DisplayName("a blank source save deletes the source file and its exploded classpath copy")
    void blankSourceSaveDeletesBothCopies() throws IOException {
        TieredAddress address = address(NOT_BUNDLED);
        write(address.sourcePath(), withOneCell());
        write(address.classpathTwin(), withOneCell());

        VariantSidecarStore.saveToSource(address, VariantSidecarStore.loadFor(address, null));

        assertFalse(Files.exists(address.sourcePath()));
        assertFalse(Files.exists(address.classpathTwin()));
    }
}
