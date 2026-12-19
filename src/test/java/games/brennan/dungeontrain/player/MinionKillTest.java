package games.brennan.dungeontrain.player;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The first kill by a summoned or converted mob ends a pacifist life: {@link PlayerRunState#harmedNobody}. */
final class MinionKillTest {

    private static final MinionKill KILL = new MinionKill(false,
        Component.literal("Gribble"), Component.translatable("entity.minecraft.creeper"));

    @Test
    @DisplayName("A minion's kill ends the pacifist run without touching the player's own totals")
    void endsPacifism() {
        PlayerRunState state = new PlayerRunState();
        state.advanceTravelled(14);
        assertTrue(state.harmedNobody());
        assertTrue(state.recordMinionKill(KILL));
        assertFalse(state.harmedNobody());
        assertEquals(0, state.pacifistCarriages());
        assertEquals(0.0, state.damageDealt());
        assertEquals(0, state.mobKills());
    }

    @Test
    @DisplayName("Only the first one counts, and none once the player has dealt damage")
    void firstCauseOnly() {
        PlayerRunState state = new PlayerRunState();
        state.recordMinionKill(KILL);
        assertFalse(state.recordMinionKill(new MinionKill(true, Component.literal("B"), Component.literal("C"))));
        assertEquals(KILL, state.minionKill().orElseThrow());

        PlayerRunState fighter = new PlayerRunState();
        fighter.addDamageDealt(1);
        assertFalse(fighter.recordMinionKill(KILL));
        assertTrue(fighter.minionKill().isEmpty());
    }

    @Test
    @DisplayName("A new life is a pacifist's again")
    void resetsOnDeath() {
        PlayerRunState state = new PlayerRunState();
        state.recordMinionKill(KILL);
        state.resetAll();
        assertTrue(state.harmedNobody());
        assertTrue(state.minionKill().isEmpty());
    }

    @Test
    @DisplayName("It survives a save, names still translatable; an unreadable one costs only itself")
    void persists() {
        PlayerRunState state = new PlayerRunState();
        state.advanceTravelled(9);
        state.recordMinionKill(KILL);
        CompoundTag tag = (CompoundTag) PlayerRunState.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow();
        assertEquals(KILL, PlayerRunState.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow().minionKill().orElseThrow());

        tag.putString("minionKill", "garbage");
        PlayerRunState salvaged = PlayerRunState.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
        assertEquals(9, salvaged.travelledCarriageIndex());
        assertTrue(salvaged.minionKill().isEmpty());

        tag.remove("minionKill");
        assertTrue(PlayerRunState.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow().harmedNobody());
    }

    @Test
    @DisplayName("The message says whether the mob was converted or summoned")
    void describes() {
        assertEquals(MinionKill.KEY_CONVERTED, key(KILL));
        assertEquals(MinionKill.KEY_SUMMONED, key(new MinionKill(true, KILL.mob(), KILL.victim())));
    }

    private static String key(MinionKill kill) {
        return ((TranslatableContents) kill.describe().getContents()).getKey();
    }
}
