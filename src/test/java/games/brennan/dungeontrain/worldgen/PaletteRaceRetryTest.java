package games.brennan.dungeontrain.worldgen;

import net.minecraft.world.level.chunk.MissingPaletteEntryException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The re-read rule the light engine uses when a read catches a chunk section mid-write. */
final class PaletteRaceRetryTest {

    /** The error as {@code LevelChunk.getBlockState} hands it over: wrapped once. */
    private static RuntimeException wrapped() {
        return new RuntimeException("Getting block state", new MissingPaletteEntryException(14));
    }

    /** A read that hits the half-written section {@code failures} times, then returns "stone". */
    private static Supplier<String> failing(int failures, AtomicInteger calls) {
        return () -> {
            if (calls.incrementAndGet() <= failures) throw wrapped();
            return "stone";
        };
    }

    @Test
    @DisplayName("the first re-read that succeeds is returned")
    void returnsTheFirstGoodReread() {
        AtomicInteger calls = new AtomicInteger();
        long before = PaletteRaceRetry.recoveredCount();
        assertEquals("stone", PaletteRaceRetry.reread(failing(0, calls), wrapped()));
        assertEquals(1, calls.get());
        assertEquals(before + 1, PaletteRaceRetry.recoveredCount());
    }

    @Test
    @DisplayName("re-reads that hit the same error are tried again")
    void keepsTryingThroughRepeatedErrors() {
        AtomicInteger calls = new AtomicInteger();
        assertEquals("stone", PaletteRaceRetry.reread(failing(PaletteRaceRetry.MAX_TRIES - 1, calls), wrapped()));
        assertEquals(PaletteRaceRetry.MAX_TRIES, calls.get());
    }

    @Test
    @DisplayName("after the cap the original error is rethrown")
    void rethrowsTheOriginalAfterTheCap() {
        AtomicInteger calls = new AtomicInteger();
        RuntimeException first = wrapped();
        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> PaletteRaceRetry.reread(failing(Integer.MAX_VALUE, calls), first));
        assertSame(first, thrown);
        assertEquals(PaletteRaceRetry.MAX_TRIES, calls.get());
    }

    @Test
    @DisplayName("an unrelated error is rethrown at once, with no re-read")
    void unrelatedErrorIsNotRetried() {
        AtomicInteger calls = new AtomicInteger();
        IllegalStateException first = new IllegalStateException("something else");
        assertSame(first, assertThrows(IllegalStateException.class,
                () -> PaletteRaceRetry.reread(failing(0, calls), first)));
        assertEquals(0, calls.get());
    }

    @Test
    @DisplayName("an unrelated error from a re-read is thrown as is")
    void unrelatedErrorFromARereadEscapes() {
        IllegalStateException other = new IllegalStateException("something else");
        assertSame(other, assertThrows(IllegalStateException.class,
                () -> PaletteRaceRetry.reread(() -> { throw other; }, wrapped())));
    }

    @Test
    @DisplayName("the error is recognised bare, wrapped, and not when absent")
    void recognisesTheError() {
        assertTrue(PaletteRaceRetry.isHalfWrittenRead(new MissingPaletteEntryException(0)));
        assertTrue(PaletteRaceRetry.isHalfWrittenRead(wrapped()));
        assertFalse(PaletteRaceRetry.isHalfWrittenRead(new RuntimeException("no cause")));
        assertFalse(PaletteRaceRetry.isHalfWrittenRead(null));
    }
}
