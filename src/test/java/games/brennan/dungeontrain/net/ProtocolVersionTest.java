package games.brennan.dungeontrain.net;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link DungeonTrainNet#PROTOCOL_VERSION} is worked out by the build from the packet code
 * ({@code scripts/net/protocol-version.py}), never typed. This pins that the registrar really
 * hands NeoForge the generated value, and that the value has the hash's shape — a blank or a
 * left-over number would let every build join every other.
 */
final class ProtocolVersionTest {

    @Test
    @DisplayName("the registrar's version is the one the build generated")
    void registrarUsesGeneratedValue() {
        assertEquals(GeneratedProtocolVersion.VALUE, DungeonTrainNet.PROTOCOL_VERSION);
    }

    @Test
    @DisplayName("the generated version is a 12-character hash")
    void generatedValueIsAHash() {
        assertTrue(GeneratedProtocolVersion.VALUE.matches("[0-9a-f]{12}"),
            "unexpected protocol version: " + GeneratedProtocolVersion.VALUE);
    }
}
