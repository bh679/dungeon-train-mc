package games.brennan.dungeontrain.perks;

import games.brennan.dungeonperks.perks.PerkStats;
import games.brennan.dungeonperks.perks.PerkStats.Num;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Perk chips read Dungeon Train's numbers (its train perks, its effects) through the host. The stat rules are
 * tested in Dungeon Perks.
 */
class PerkStatsTest {

    private static double at(String perk, String stat, int points) {
        PerkStats.Stat s = PerkStats.of(perk).stream().filter(x -> x.id().equals(stat)).findFirst().orElseThrow();
        return ((Num) s.valueAt(points)).value();
    }

    @Test
    @DisplayName("chips read the effect code's own numbers")
    void chipsMatchEffects() {
        assertEquals(1.0, at("vote-weight", "vote_weight", 0), 1e-9);
        assertEquals(3.0, at("vote-weight", "vote_weight", 2), 1e-9);
        assertEquals(100.0, at("cooking-time", "eat_time", 0), 1e-9);
        assertEquals(80.0, at("cooking-time", "eat_time", 1), 1e-9);
        assertEquals(100.0, at("cook-time", "cook_time", 0), 1e-9);
        assertEquals(80.0, at("cook-time", "cook_time", 1), 1e-9);
        assertEquals(1.0, at("pet-health", "pet_health", 1), 1e-9);
        assertEquals(1.0, at("restock-villager", "restocks", 1), 1e-9);
        assertEquals(1.0, at("good-gifter", "gift_strength", 0), 1e-9);
    }

    @Test
    @DisplayName("Tank, Speedster and Builder chips read their effects' numbers")
    void lastFourClassChips() {
        assertEquals(2.0, at("armour", "armour", 1), 1e-9);
        assertEquals(5.0, at("hunger", "stack", 1), 1e-9);
        assertEquals(10.0, at("hunger", "stack", 2), 1e-9);
        assertEquals(60.0, at("healing", "heals_every", 1), 1e-9);
        assertEquals(5.0, at("healing", "heals_every", 10), 1e-9);
        assertEquals(1.0, at("healing", "heals_every", 20), 1e-9);
        assertEquals(2.0, at("healing", "heals", 30), 1e-9);
        assertEquals(0.9, at("healing", "every", 30), 0.05);
        assertEquals(27.9, at("totem", "cooldown", 1), 1e-9);
        assertEquals(1.2, at("haste", "mining", 1), 1e-9);
        assertEquals(5.0, at("sprint-speed", "sprint_speed", 1), 1e-9);
        assertEquals(0.1, at("sprint-jump", "jump_distance", 1), 1e-9);
        assertEquals(-19.0, at("wind-resistance", "wind_push", 2), 1e-9);
        assertEquals(4.0, at("veinminer", "blocks_at_once", 1), 1e-9);
        assertEquals(31.0, at("veinminer", "blocks_at_once", 10), 1e-9);
        assertEquals(35.0, at("drift-gift-repaid", "repaid", 1), 1e-9);
        assertEquals(40.0, at("drift-gift-repaid", "repaid", 2), 1e-9);
        assertEquals(11.8, at("drift-chance", "drift_groups", 1), 1e-9);
        assertEquals(13.564, at("drift-chance", "drift_groups", 2), 1e-9);
    }
}
