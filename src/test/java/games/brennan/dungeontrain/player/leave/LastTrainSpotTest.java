package games.brennan.dungeontrain.player.leave;

import com.mojang.serialization.JsonOps;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LastTrainSpotTest {

    private static final UUID TRAIN = UUID.fromString("00000000-0000-0000-0000-00000000000c");

    @Test
    void theDefaultIsNoSpot() {
        assertFalse(LastTrainSpot.NONE.isReal());
    }

    @Test
    void aSpotRemembersItsTrainCarriageAndDimension() {
        LastTrainSpot spot = LastTrainSpot.of(TRAIN, -17, Level.NETHER);
        assertTrue(spot.isReal());
        assertEquals(-17, spot.carriage());
        assertEquals(Level.NETHER, spot.levelKey());
    }

    @Test
    void aSpotSurvivesTheCodec() {
        LastTrainSpot spot = LastTrainSpot.of(TRAIN, 42, Level.OVERWORLD);
        var json = LastTrainSpot.CODEC.encodeStart(JsonOps.INSTANCE, spot).getOrThrow();
        assertEquals(spot, LastTrainSpot.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
    }

    @Test
    void aDimensionThatDoesNotParseHasNoLevel() {
        assertNull(new LastTrainSpot(TRAIN, 1, "not a dimension!").levelKey());
        assertFalse(new LastTrainSpot(TRAIN, 1, "").isReal());
    }
}
