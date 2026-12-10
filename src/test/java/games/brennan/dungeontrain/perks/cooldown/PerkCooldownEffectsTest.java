package games.brennan.dungeontrain.perks.cooldown;

import games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects.Action;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PerkCooldownEffectsTest {

    private static final int ABSENT = -1;

    @Test
    void readyWithoutEffectDoesNothing() {
        assertEquals(Action.NONE, PerkCooldownEffects.decide(ABSENT, 0));
    }

    @Test
    void readyWithEffectRemovesIt() {
        assertEquals(Action.REMOVE, PerkCooldownEffects.decide(15, 0));
        assertEquals(Action.REMOVE, PerkCooldownEffects.decide(0, -5));
    }

    @Test
    void coolingDownWithoutEffectAddsIt() {
        assertEquals(Action.ADD, PerkCooldownEffects.decide(ABSENT, 600));
    }

    @Test
    void effectWithinToleranceIsLeftAlone() {
        assertEquals(Action.NONE, PerkCooldownEffects.decide(600, 600));
        assertEquals(Action.NONE, PerkCooldownEffects.decide(580, 600));
        assertEquals(Action.NONE, PerkCooldownEffects.decide(620, 600));
    }

    @Test
    void effectThatDriftedIsReplaced() {
        assertEquals(Action.REPLACE, PerkCooldownEffects.decide(5000, 600)); // longer: addEffect alone would not shorten it
        assertEquals(Action.REPLACE, PerkCooldownEffects.decide(100, 600));
    }
}
