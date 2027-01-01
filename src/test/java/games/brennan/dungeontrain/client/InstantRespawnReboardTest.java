package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.InstantRespawnReboard.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the gate in {@link InstantRespawnReboard#decide} — the decision that turns
 * vanilla's Immediate Respawn game rule into a fresh Dungeon Train world.
 *
 * <p>Each {@code VANILLA} case here is a way the reboard could fire when it must
 * not: off the client thread (the packet handler runs twice per death), for another
 * player's death on a LAN world, while the narrative death screen is about to take
 * the run end itself, on a remote server where no world can be created, or a second
 * time for a death already being reboarded.</p>
 *
 * <p>The {@code DEATH_SCREEN} cases pin the other exception: the player abandoned
 * the run from the pause menu, so the recap opens instead of a new world.</p>
 *
 * <p>The {@code TRIBUTE_ROOM} cases pin that everyone who has a tribute room goes straight to it, whether
 * or not the world is theirs; the cases above them are the worlds with no room.</p>
 */
final class InstantRespawnReboardTest {

    /** A world with no tribute rooms: clientThread, localPlayerDied, showDeathScreen, singleplayer, launchScheduled, abandonRequested. */
    private static Outcome decide(boolean clientThread, boolean localPlayerDied,
                                  boolean showDeathScreen, boolean singleplayer,
                                  boolean launchScheduled, boolean abandonRequested) {
        return InstantRespawnReboard.decide(clientThread, localPlayerDied, showDeathScreen,
                singleplayer, launchScheduled, abandonRequested, false, false, false);
    }

    /** Immediate respawn is on and a tribute room comes after this death. */
    private static Outcome withRoom(boolean ownsWorld, boolean losesAll) {
        return InstantRespawnReboard.decide(true, true, false, ownsWorld, false, false, false, true, losesAll);
    }

    @Test
    @DisplayName("singleplayer, or a host alone: straight to the tribute room, not the death screen or a new world")
    void ownWorldGoesToTheRoom() {
        assertEquals(Outcome.TRIBUTE_ROOM, withRoom(true, true));
    }

    @Test
    @DisplayName("Free Play, where a new run takes nothing: the tribute room too")
    void freePlayGoesToTheRoom() {
        assertEquals(Outcome.TRIBUTE_ROOM, withRoom(true, false));
    }

    @Test
    @DisplayName("host with guests on: the tribute room")
    void hostWithGuestsGoesToTheRoom() {
        assertEquals(Outcome.TRIBUTE_ROOM, withRoom(false, true));
    }

    @Test
    @DisplayName("LAN guest or dedicated server player, who cannot tell what they lose: the tribute room")
    void guestAndServerPlayerGoToTheRoom() {
        assertEquals(Outcome.TRIBUTE_ROOM, withRoom(false, false));
    }

    @Test
    @DisplayName("a room never takes a death that is not ours to take: wrong thread, someone else's, rule off")
    void roomKeepsTheOtherGuards() {
        assertEquals(Outcome.VANILLA, InstantRespawnReboard.decide(false, true, false, true, false, false, false, true, true));
        assertEquals(Outcome.VANILLA, InstantRespawnReboard.decide(true, false, false, true, false, false, false, true, true));
        assertEquals(Outcome.VANILLA, InstantRespawnReboard.decide(true, true, true, true, false, false, false, true, true));
    }

    @Test
    @DisplayName("an abandoned run shows the death screen even where a room follows")
    void abandonComesBeforeTheRoom() {
        assertEquals(Outcome.DEATH_SCREEN, InstantRespawnReboard.decide(true, true, false, true, false, true, false, true, true));
    }

    @Test
    @DisplayName("no room (hardcore) and a new run takes everything: the death screen asks first")
    void losingEverythingWithNoRoomShowsTheDeathScreen() {
        assertEquals(Outcome.DEATH_SCREEN, InstantRespawnReboard.decide(true, true, false, true, false, false, false, false, true));
    }

    @Test
    @DisplayName("a room follows only on a Dungeon Train world with perks on, never in hardcore or a build world")
    void whereRoomsAre() {
        assertTrue(InstantRespawnReboard.roomFollowsDeath(true, true, false, false));
        assertFalse(InstantRespawnReboard.roomFollowsDeath(false, true, false, false));
        assertFalse(InstantRespawnReboard.roomFollowsDeath(true, false, false, false));
        assertFalse(InstantRespawnReboard.roomFollowsDeath(true, true, true, false));
        assertFalse(InstantRespawnReboard.roomFollowsDeath(true, true, false, true));
    }

    @Test
    @DisplayName("immediate respawn + own death + singleplayer + first pass → new world")
    void firesOnImmediateRespawnDeath() {
        assertEquals(Outcome.NEW_WORLD, decide(true, true, false, true, false, false));
    }

    @Test
    @DisplayName("netty-thread pass declines; the client-thread re-dispatch acts")
    void declinesOffClientThread() {
        assertEquals(Outcome.VANILLA, decide(false, true, false, true, false, false));
    }

    @Test
    @DisplayName("another player's death on a LAN world is ignored")
    void ignoresOtherPlayersDeaths() {
        assertEquals(Outcome.VANILLA, decide(true, false, false, true, false, false));
    }

    @Test
    @DisplayName("rule off (death screen coming) leaves the narrative screen in charge")
    void leavesNormalDeathsToTheDeathScreen() {
        assertEquals(Outcome.VANILLA, decide(true, true, true, true, false, false));
    }

    @Test
    @DisplayName("remote server keeps vanilla immediate respawn — no world to create")
    void doesNotFireOnRemoteServers() {
        assertEquals(Outcome.VANILLA, decide(true, true, false, false, false, false));
    }

    @Test
    @DisplayName("a reboard already queued is never queued twice")
    void doesNotDoubleFire() {
        assertEquals(Outcome.VANILLA, decide(true, true, false, true, true, false));
    }

    @Test
    @DisplayName("abandoned run + immediate respawn → the death screen, not a new world")
    void abandonShowsTheDeathScreen() {
        assertEquals(Outcome.DEATH_SCREEN, decide(true, true, false, true, false, true));
    }

    @Test
    @DisplayName("abandon never reboards automatically, even on the very first pass")
    void abandonNeverStartsAWorldItself() {
        // Same inputs as firesOnImmediateRespawnDeath apart from the abandon flag.
        assertEquals(Outcome.DEATH_SCREEN, decide(true, true, false, true, false, true));
        assertEquals(Outcome.NEW_WORLD, decide(true, true, false, true, false, false));
    }

    @Test
    @DisplayName("abandon with the rule off is left to vanilla — it opens the screen itself")
    void abandonWithRuleOffIsVanilla() {
        assertEquals(Outcome.VANILLA, decide(true, true, true, true, false, true));
    }

    @Test
    @DisplayName("an expired or never-set abandon flag still reboards")
    void staleAbandonDoesNotBlockTheReboard() {
        assertEquals(Outcome.NEW_WORLD, decide(true, true, false, true, false, false));
    }

    /** Set to New world, where a tribute room would otherwise follow. */
    private static Outcome newWorld(boolean ownsWorld, boolean launchScheduled, boolean roomFollows, boolean losesAll) {
        return InstantRespawnReboard.decide(true, true, false, ownsWorld, launchScheduled, false, true, roomFollows, losesAll);
    }

    @Test
    @DisplayName("New world, alone: the next world at once, no room")
    void newWorldSkipsTheRoom() {
        assertEquals(Outcome.NEW_WORLD, newWorld(true, false, true, true));
        assertEquals(Outcome.NEW_WORLD, newWorld(true, false, true, false));
    }

    @Test
    @DisplayName("New world in hardcore: not asked before losing everything, the setting already said so")
    void newWorldNeverAsks() {
        assertEquals(Outcome.NEW_WORLD, newWorld(true, false, false, true));
    }

    @Test
    @DisplayName("New world on a shared world: a plain respawn for host, guest and server player")
    void newWorldOnASharedWorldRespawns() {
        assertEquals(Outcome.RESPAWN, newWorld(false, false, true, true));
        assertEquals(Outcome.RESPAWN, newWorld(false, false, true, false));
    }

    @Test
    @DisplayName("New world never starts two worlds for one death")
    void newWorldOnlyOnce() {
        assertEquals(Outcome.VANILLA, newWorld(true, true, true, true));
    }

    @Test
    @DisplayName("New world keeps the other guards: wrong thread, someone else's death, rule off, abandoned run")
    void newWorldKeepsTheGuards() {
        assertEquals(Outcome.VANILLA, InstantRespawnReboard.decide(false, true, false, true, false, false, true, true, true));
        assertEquals(Outcome.VANILLA, InstantRespawnReboard.decide(true, false, false, true, false, false, true, true, true));
        assertEquals(Outcome.VANILLA, InstantRespawnReboard.decide(true, true, true, true, false, false, true, true, true));
        assertEquals(Outcome.DEATH_SCREEN, InstantRespawnReboard.decide(true, true, false, true, false, true, true, true, true));
    }
}
