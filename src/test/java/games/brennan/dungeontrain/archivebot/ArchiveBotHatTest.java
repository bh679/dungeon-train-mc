package games.brennan.dungeontrain.archivebot;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class ArchiveBotHatTest {

    private static final int ROLLS = 200_000;

    @Test
    void oneBotInTwentyWearsAHatSplitEvenly() {
        Map<ArchiveBotHat, Integer> counts = new EnumMap<>(ArchiveBotHat.class);
        for (int seed = 0; seed < ROLLS; seed++) {
            counts.merge(ArchiveBotHat.roll(RandomSource.create(seed * 0x9E3779B97F4A7C15L)), 1, Integer::sum);
        }
        int hatted = ROLLS - counts.getOrDefault(ArchiveBotHat.NONE, 0);
        assertEquals(100.0 / ArchiveBotHat.ONE_IN, 100.0 * hatted / ROLLS, 0.3, "share of bots with a hat");
        int kinds = ArchiveBotHat.values().length - 1;
        for (ArchiveBotHat hat : ArchiveBotHat.values()) {
            if (hat == ArchiveBotHat.NONE) continue;
            assertEquals(100.0 / kinds, 100.0 * counts.getOrDefault(hat, 0) / hatted, 1.5, hat + " share of hats");
        }
    }

    /** The roll as bots really get it: seeded from random (version 4) UUIDs. */
    @Test
    void uuidSeededRollsKeepTheRateAndSplit() {
        Random uuids = new Random(7L);
        Map<ArchiveBotHat, Integer> counts = new EnumMap<>(ArchiveBotHat.class);
        for (int i = 0; i < ROLLS; i++) {
            UUID id = new UUID((uuids.nextLong() & ~0xF000L) | 0x4000L, (uuids.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L);
            counts.merge(ArchiveBotHat.rollFor(id), 1, Integer::sum);
        }
        int hatted = ROLLS - counts.getOrDefault(ArchiveBotHat.NONE, 0);
        assertEquals(100.0 / ArchiveBotHat.ONE_IN, 100.0 * hatted / ROLLS, 0.3, "share of bots with a hat");
        int kinds = ArchiveBotHat.values().length - 1;
        for (ArchiveBotHat hat : ArchiveBotHat.values()) {
            if (hat == ArchiveBotHat.NONE) continue;
            assertEquals(100.0 / kinds, 100.0 * counts.getOrDefault(hat, 0) / hatted, 1.5, hat + " share of hats");
        }
    }

    @Test
    void sameSeedSameHat() {
        for (long seed = 0; seed < 500; seed++) {
            assertSame(ArchiveBotHat.roll(RandomSource.create(seed)), ArchiveBotHat.roll(RandomSource.create(seed)));
        }
    }

    @Test
    void idsAndBytesRoundTrip() {
        for (ArchiveBotHat hat : ArchiveBotHat.values()) {
            assertSame(hat, ArchiveBotHat.byId(hat.id()));
            assertSame(hat, ArchiveBotHat.byByte(hat.byteId()));
            assertEquals(hat.ordinal(), hat.byteId(), "bytes follow declaration order, append only");
        }
        assertSame(ArchiveBotHat.NONE, ArchiveBotHat.byId("sombrero"));
        assertSame(ArchiveBotHat.NONE, ArchiveBotHat.byId(""));
        assertSame(ArchiveBotHat.NONE, ArchiveBotHat.byByte((byte) 99));
        assertSame(ArchiveBotHat.NONE, ArchiveBotHat.byByte((byte) -1));
    }
}
