package games.brennan.dungeontrain.compat;

import dev.leo.sableplayerragdoll.mob.api.MobRagdollStartEvent;
import net.neoforged.bus.api.ICancellableEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mobs never leave a ragdoll corpse: DT cancels every Sable: Ragdolls mob launch. */
class RagdollMobCorpseBlockerTest {

    @Test
    void mobRagdollStartIsCancellable() {
        // If a Ragdolls bump makes this event non-cancellable, cancelling would throw and corpses return.
        assertInstanceOf(ICancellableEvent.class, new MobRagdollStartEvent(null, null));
    }

    @Test
    void everyMobRagdollStartIsCancelled() {
        MobRagdollStartEvent event = new MobRagdollStartEvent(null, null);
        RagdollMobCorpseBlocker.onMobRagdollStart(event);
        assertTrue(event.isCanceled());
    }
}
