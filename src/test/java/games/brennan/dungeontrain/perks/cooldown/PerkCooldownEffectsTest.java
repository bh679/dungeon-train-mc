package games.brennan.dungeontrain.perks.cooldown;

import games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects.Action;
import net.minecraft.world.effect.MobEffectInstance;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects.COOLING;
import static games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects.READY;
import static games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects.decide;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PerkCooldownEffectsTest {

    private static final int INF = MobEffectInstance.INFINITE_DURATION;

    @Test
    void withoutThePerkNothingShows() {
        assertEquals(Action.NONE, decide(false, 0, 0, false, false, 0));
        assertEquals(Action.REMOVE, decide(true, COOLING, 400, false, false, 400));
        assertEquals(Action.REMOVE, decide(true, READY, INF, false, false, 0));
    }

    @Test
    void coolingDownShowsTheTimer() {
        assertEquals(Action.SET_COOLING, decide(false, 0, 0, true, true, 600));
        assertEquals(Action.SET_COOLING, decide(true, READY, INF, true, true, 600)); // a cooldown just started
    }

    @Test
    void timerWithinToleranceIsLeftAlone() {
        assertEquals(Action.NONE, decide(true, COOLING, 600, true, true, 600));
        assertEquals(Action.NONE, decide(true, COOLING, 580, true, true, 600));
        assertEquals(Action.NONE, decide(true, COOLING, 620, true, true, 600));
    }

    @Test
    void timerThatDriftedIsReset() {
        assertEquals(Action.SET_COOLING, decide(true, COOLING, 5000, true, true, 600));
        assertEquals(Action.SET_COOLING, decide(true, COOLING, 100, true, true, 600));
    }

    @Test
    void readyShowsTheColouredEffect() {
        assertEquals(Action.SET_READY, decide(false, 0, 0, true, true, 0));
        assertEquals(Action.SET_READY, decide(true, COOLING, 15, true, true, 0)); // the cooldown just ended
        assertEquals(Action.NONE, decide(true, READY, INF, true, true, 0));
        assertEquals(Action.SET_READY, decide(true, READY, 300, true, true, 0)); // someone gave it a timer
    }

    @Test
    void readyHiddenWhereThePerkCannotFire() {
        assertEquals(Action.NONE, decide(false, 0, 0, true, false, 0));
        assertEquals(Action.REMOVE, decide(true, READY, INF, true, false, 0));
        assertEquals(Action.SET_COOLING, decide(false, 0, 0, true, false, 600)); // a running cooldown still shows
    }
}
