package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.data.InstallKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The time on the train towards the next pot apple, and the apples waiting for a pot, go with the nap
 * ({@code trainperks.TimedPotAppleCarry}; what the woken world does with them is in
 * {@code TimedPotAppleStateTest}).
 */
class NapPotAppleTest {

    private static final String SLOT = NapSlot.key(false, Difficulty.HARD);
    private final UUID player = UUID.randomUUID();
    @TempDir Path root;

    @BeforeEach
    void setUp() {
        InstallKey.useDirectoryForTests(root);
    }

    @AfterEach
    void tearDown() {
        InstallKey.resetForTests();
    }

    private static CompoundTag nineteenMinutesInOneOwed() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Ticks", 19 * 60 * 20);
        tag.putInt("Owed", 1);
        tag.putInt("Given", 4);
        return tag;
    }

    @Test
    void theClockAndApplesOwedComeThroughTheNapFile() throws IOException {
        NapStore naps = new NapStore(root);
        naps.save(player, SLOT, NapTestFiles.napAt("World 1796281000000", 1_000L).withPotApple(nineteenMinutesInOneOwed()));
        assertEquals(nineteenMinutesInOneOwed(), naps.load(player, SLOT).orElseThrow().potApple());
    }

    @Test
    void theyStayThroughEveryOtherChangeToTheNap() {
        NapSnapshot nap = NapTestFiles.napAt("World 1796281000000", 1_000L).withPotApple(nineteenMinutesInOneOwed());
        NapSnapshot changed = nap.withX(40).withPlace(null).withPIdx(7).withMarket(null)
            .withEchoLife(new CompoundTag()).boundTo("World 2").asFreePlay().forTest();
        assertEquals(nineteenMinutesInOneOwed(), changed.potApple());
    }

    @Test
    void aNapSavedBeforeThisCarriesNothing() {
        NapSnapshot old = NapTestFiles.napAt("World 1796281000000", 1_000L);
        assertTrue(old.potApple().isEmpty());
        assertTrue(NapSnapshot.fromTag(old.toTag()).potApple().isEmpty());
        assertTrue(!old.toTag().contains("potApple"), "nothing written when there is nothing to carry");
    }
}
