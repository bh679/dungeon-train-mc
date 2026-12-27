package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.train.TrainStaticContentsCarrier.Carried;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a decoration riding the train is forgotten, and when it must not be. */
class TrainStaticContentsCarrierTest {

    private final Object entity = new Object();
    private final Carried<Object> carried = new Carried<>(new Vector3d(1, 2, 3), entity);

    @Test
    void staysCarriedWhileItsChunkSleeps() {
        // Players moved away: a leave event with no removal reason, and no join event on waking.
        assertFalse(TrainStaticContentsCarrier.endsCarry(carried, entity, null));
    }

    @ParameterizedTest
    @EnumSource(Entity.RemovalReason.class)
    void isForgottenOnceRemoved(Entity.RemovalReason reason) {
        assertTrue(TrainStaticContentsCarrier.endsCarry(carried, entity, reason));
    }

    @Test
    void anOldCopyLeavingDoesNotDetachTheOneLoadedSince() {
        Object oldCopy = new Object();
        assertFalse(TrainStaticContentsCarrier.endsCarry(carried, oldCopy, Entity.RemovalReason.UNLOADED_TO_CHUNK));
    }
}
