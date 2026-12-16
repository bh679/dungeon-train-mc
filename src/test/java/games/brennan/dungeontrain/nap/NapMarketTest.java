package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.data.InstallKey;
import games.brennan.dungeontrain.market.MarketHandOver;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The market record a nap carries survives every way a nap travels. */
class NapMarketTest {

    private static final String SLOT = NapSlot.key(false, Difficulty.HARD);
    private static final MarketHandOver MARKET = new MarketHandOver("ab".repeat(16), 12, false, false, 4);
    private final UUID player = UUID.randomUUID();
    private final NapSnapshot nap = NapTestFiles.napAt("World 1796281000000", 1_000L).withMarket(MARKET);
    @TempDir Path root;

    @BeforeEach
    void setUp() {
        InstallKey.useDirectoryForTests(root);
    }

    @AfterEach
    void tearDown() {
        InstallKey.resetForTests();
    }

    @Test
    void savedAndBound() throws IOException {
        NapStore store = new NapStore(root);
        store.save(player, SLOT, nap);
        NapSnapshot bound = store.bind(player, SLOT, store.load(player, SLOT).orElseThrow(), "World 1796281368024");
        assertEquals(MARKET, bound.market());
        assertEquals(MARKET, store.load(player, SLOT).orElseThrow().market());
    }

    @Test
    void everyCopyOfANapKeepsIt() {
        assertEquals(MARKET, nap.asFreePlay().withX(5).withPIdx(3).withPlace(null).boundTo("World 1796281368024").market());
    }

    @Test
    void restoredFromItsBackup() throws IOException {
        NapStore store = new NapStore(root);
        store.save(player, SLOT, nap);
        byte[] file = Files.readAllBytes(store.fileFor(player, SLOT));
        NapStore other = new NapStore(Files.createDirectories(root.resolve("other")));
        for (boolean freePlay : new boolean[] {false, true}) {
            NapRestore.Outcome o = NapRestore.prepare(other, player, SLOT, nap.napId(), freePlay, file, NapRestore.sha256(file), l -> false);
            assertEquals(MARKET, o.prepared().nap().market());
        }
    }

    @Test
    void whatTheWokenWorldGoesOnFrom() {
        assertEquals(Optional.of(new MarketHandOver.Carried(player, MARKET)), NapWake.carriedMarket(player, nap, false));
        assertTrue(NapWake.carriedMarket(player, nap, true).orElseThrow().market().closed(), "changed outside the game");
        NapSnapshot older = NapTestFiles.napAt("World 1796281000000", 1_000L);
        assertFalse(NapWake.carriedMarket(player, older, false).isPresent());
        assertTrue(NapWake.carriedMarket(player, older, true).orElseThrow().market().closed());
        assertFalse(NapSnapshot.fromTag(older.toTag()).toTag().contains("market"));
    }
}
