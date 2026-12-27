package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class JavaImageWarmupTest {

    @Test
    @DisplayName("the warm-up writes and reads back its one-frame GIF, twice over")
    void warmReadsItsGif() throws IOException {
        assertEquals(1, JavaImageWarmup.warm());
        assertEquals(1, JavaImageWarmup.warm());
    }
}
