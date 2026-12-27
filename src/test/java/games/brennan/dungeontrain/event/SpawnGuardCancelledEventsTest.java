package games.brennan.dungeontrain.event;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which spawn guards still run when another mod has cancelled {@code FinalizeSpawnEvent}.
 *
 * <p>Cancelling that event only skips vanilla's finishing step: the mob still spawns. Piglin Proliferation
 * does it for about half its zombified piglins and the odd strider. The guards that keep mobs out of a
 * place must see those; the Nether stretch rule and the monster cap must not, or the stretch would lose
 * the piglins and striders it has always had.</p>
 */
class SpawnGuardCancelledEventsTest {

    private static boolean receivesCancelled(Class<?> guard) throws NoSuchMethodException {
        return guard.getDeclaredMethod("onFinalizeSpawn", FinalizeSpawnEvent.class)
                .getAnnotation(SubscribeEvent.class).receiveCanceled();
    }

    @Test
    void placeGuardsSeeCancelledSpawns() throws NoSuchMethodException {
        assertTrue(receivesCancelled(TrainSpawnGuard.class));
        assertTrue(receivesCancelled(BasementSpawnGuard.class));
        assertTrue(receivesCancelled(PortalRoomSpawnGuard.class));
        assertTrue(receivesCancelled(BandMobSpawnEvents.class));
    }

    @Test
    void netherStretchRuleAndMonsterCapDoNot() throws NoSuchMethodException {
        assertFalse(receivesCancelled(NetherMobSpawner.class));
        assertFalse(receivesCancelled(AmbientDensityGuard.class));
    }
}
