package games.brennan.dungeontrain.client.constellation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConstellationCarpetSinkTest {

    @Test
    void sinksOntoAShortBlockBelow() {
        assertEquals(15.0 / 16, ConstellationCarpetSink.sinkFor(1.0 / 16), 1e-9, "onto a carpet");
        assertEquals(0.5, ConstellationCarpetSink.sinkFor(0.5), 1e-9, "onto a slab");
    }

    @Test
    void staysOnAFullBlockOrNothing() {
        assertEquals(0, ConstellationCarpetSink.sinkFor(1.0), 1e-9);
        assertEquals(0, ConstellationCarpetSink.sinkFor(0), 1e-9);
    }
}
