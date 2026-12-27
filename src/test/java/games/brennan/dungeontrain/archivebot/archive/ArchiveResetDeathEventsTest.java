package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontotems.TotemTriggerEvents;
import games.brennan.dungeontrain.cheat.ProtectionHolds;
import games.brennan.dungeontrain.event.TributeRoomEvents;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * A booked perk reset is carried out by the last listener of the death event, which a cancelled death never
 * reaches. That is only safe while everything that saves a player cancels earlier in the line. These tests
 * hold both halves: what our listener hears, and where each known save stands.
 */
class ArchiveResetDeathEventsTest {

    /** A death that counts how often a listener asked who died: our listener asks exactly once when it runs. */
    private static final class Death extends LivingDeathEvent {
        private int asked;

        Death() {
            super(null, null);
        }

        @Override
        public LivingEntity getEntity() {
            asked++;
            return null;
        }
    }

    private static IEventBus busWithOurListener() {
        IEventBus bus = BusBuilder.builder().build();
        bus.register(ArchiveResetDeathEvents.class);
        return bus;
    }

    private static SubscribeEvent onDeath(Class<?> owner, String method) throws NoSuchMethodException {
        return owner.getDeclaredMethod(method, LivingDeathEvent.class).getAnnotation(SubscribeEvent.class);
    }

    @Test
    void aRealDeathReachesTheListener() {
        Death death = busWithOurListener().post(new Death());
        assertEquals(1, death.asked);
    }

    @Test
    void aDeathCancelledFirstInLineNeverDoes() {
        IEventBus bus = busWithOurListener();
        bus.addListener(EventPriority.HIGHEST, false, LivingDeathEvent.class, e -> e.setCanceled(true));
        assertEquals(0, bus.post(new Death()).asked, "a totem save is not a death");
    }

    @Test
    void aDeathCancelledAnywhereAheadNeverDoes() {
        for (EventPriority ahead : new EventPriority[] {EventPriority.HIGH, EventPriority.NORMAL, EventPriority.LOW}) {
            IEventBus bus = busWithOurListener();
            bus.addListener(ahead, false, LivingDeathEvent.class, e -> e.setCanceled(true));
            assertEquals(0, bus.post(new Death()).asked, "cancelled at " + ahead);
        }
    }

    /**
     * The one case the order cannot cover: a save that cancels last in line, registered after ours. The
     * listener has already run by then. Nothing in the pack does this; the tests below keep it that way for
     * the saves we know of.
     */
    @Test
    void aSaveAtTheEndOfTheLineWouldComeTooLate() {
        IEventBus bus = busWithOurListener();
        bus.addListener(EventPriority.LOWEST, false, LivingDeathEvent.class, e -> e.setCanceled(true));
        assertEquals(1, bus.post(new Death()).asked);
    }

    @Test
    void dungeonTotemsSaveFirstInLine() throws NoSuchMethodException {
        assertEquals(EventPriority.HIGHEST, onDeath(TotemTriggerEvents.class, "onDeath").priority(),
            "if Dungeon Totems moves its save, a booked reset must wait until the player is known to be dead");
    }

    @Test
    void theTributeRoomVisitSavesFirstInLine() throws NoSuchMethodException {
        assertEquals(EventPriority.HIGHEST, onDeath(TributeRoomEvents.class, "onLivingDeath").priority());
    }

    @Test
    void theResetAndTheRescueHoldListenLastAndOnlyToRealDeaths() throws NoSuchMethodException {
        for (SubscribeEvent listener : new SubscribeEvent[] {
            onDeath(ArchiveResetDeathEvents.class, "onDeath"), onDeath(ProtectionHolds.class, "onDeath")}) {
            assertEquals(EventPriority.LOWEST, listener.priority());
            assertFalse(listener.receiveCanceled());
        }
    }
}
