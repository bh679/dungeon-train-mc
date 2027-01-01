package games.brennan.dungeontrain.player;

import net.minecraft.world.level.GameRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ImmediateRespawnModeTest {

    @ParameterizedTest
    @EnumSource(ImmediateRespawnMode.class)
    @DisplayName("each choice reads back as itself, from any choice before it, and survives the screen's copy and a save")
    void roundTrip(ImmediateRespawnMode mode) {
        for (ImmediateRespawnMode before : ImmediateRespawnMode.values()) {
            ImmediateRespawnMode.register();
            GameRules rules = new GameRules();
            before.applyTo(rules, null);
            mode.applyTo(rules, null);
            assertEquals(mode, ImmediateRespawnMode.of(rules));
            assertEquals(mode, ImmediateRespawnMode.of(rules.copy()));
            assertEquals(mode, ImmediateRespawnMode.of(new GameRules(
                new com.mojang.serialization.Dynamic<>(net.minecraft.nbt.NbtOps.INSTANCE, rules.createTag()))));
        }
    }

    @Test
    @DisplayName("a new world is off; an older world with vanilla's rule on is the tribute room")
    void olderWorlds() {
        assertEquals(ImmediateRespawnMode.OFF, ImmediateRespawnMode.of(new GameRules()));
        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, null);
        assertEquals(ImmediateRespawnMode.TRIBUTE_ROOM, ImmediateRespawnMode.of(rules));
    }

    @Test
    @DisplayName("our rule does nothing while vanilla's is off")
    void ourRuleAlone() {
        assertEquals(ImmediateRespawnMode.OFF, ImmediateRespawnMode.of(false, true));
    }

    @Test
    @DisplayName("vanilla reads only 0 as off, and its own on is never New world")
    void eventValues() {
        assertEquals(0F, ImmediateRespawnMode.OFF.eventValue());
        assertEquals(1F, ImmediateRespawnMode.TRIBUTE_ROOM.eventValue());
        assertTrue(ImmediateRespawnMode.NEW_WORLD.eventValue() != 0F);
        assertTrue(ImmediateRespawnMode.isNewWorld(ImmediateRespawnMode.NEW_WORLD.eventValue()));
        assertFalse(ImmediateRespawnMode.isNewWorld(1F));
        assertFalse(ImmediateRespawnMode.isNewWorld(0F));
    }
}
