package games.brennan.dungeontrain.cheat;

import games.brennan.dungeontrain.cheat.ClientModIntegrity.Verdict;
import games.brennan.dungeontrain.net.ShowFreePlayConfirmPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.GameType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Live / Free Play rules that need no running server. */
class LiveServerTest {

    @AfterEach
    void reset() {
        LiveServer.setModeForTest(null);
        OperatorIntegrity.setDetectedForTest(null);
        SharedWorldFairPlay.setActiveForTest(false);
    }

    @Test
    @DisplayName("Only a dedicated server has a mode, so LAN and singleplayer never kick")
    void dedicatedOnly() {
        assertNull(LiveServer.modeFor(false, ServerPlayMode.LIVE));
        assertNull(LiveServer.modeFor(false, ServerPlayMode.FREE_PLAY));
        assertEquals(ServerPlayMode.LIVE, LiveServer.modeFor(true, ServerPlayMode.LIVE));
        assertFalse(LiveServer.isEnforcing());
        assertFalse(LiveServer.isFreePlayMode());
        assertFalse(LiveServer.refusesFromServer("give @a minecraft:stone"));
    }

    @Test
    @DisplayName("A Live server refuses cheats from the console and keeps the owner's commands")
    void consoleRefusals() {
        LiveServer.setModeForTest(ServerPlayMode.LIVE);
        assertTrue(LiveServer.isEnforcing());
        for (String cheat : List.of("give @a minecraft:stone", "/gamemode creative Ann", "gamerule keepInventory true",
                "execute as @a run give @s stone", "dt perk set a 1")) {
            assertTrue(LiveServer.refusesFromServer(cheat), cheat);
        }
        for (String fine : List.of("say hi", "kick Ann", "ban Ann", "pardon Ann", "whitelist add Ann", "stop",
                "dungeontrain server status", "dt server kicks reset Ann", "dungeontrain debug fair-play")) {
            assertFalse(LiveServer.refusesFromServer(fine), fine);
        }
    }

    @Test
    @DisplayName("A server set to Free Play refuses nothing, and is Free Play for everyone")
    void freePlayMode() {
        LiveServer.setModeForTest(ServerPlayMode.FREE_PLAY);
        assertFalse(LiveServer.isEnforcing());
        assertFalse(LiveServer.refusesFromServer("give @a minecraft:stone"));
        assertTrue(RunIntegrity.isVisiblySessionFreePlay());
        assertEquals("chat.dungeontrain.free_play.cause.server_mode",
            ((TranslatableContents) RunIntegrity.serverCauses().get(0).cause().getContents()).getKey());
    }

    @Test
    @DisplayName("An operator online does not stop a Live server kicking")
    void operatorOnline() {
        SharedWorldFairPlay.setActiveForTest(true);
        LiveServer.setModeForTest(ServerPlayMode.LIVE);
        OperatorIntegrity.setDetectedForTest(List.of("admin"));
        assertTrue(LiveServer.isEnforcing());
    }

    @Test
    @DisplayName("A hardcore server still puts the dead in spectator; Creative is never let through")
    void hardcoreDeath() {
        assertTrue(LiveServer.isHardcoreDeath(true, GameType.SPECTATOR));
        assertFalse(LiveServer.isHardcoreDeath(false, GameType.SPECTATOR));
        assertFalse(LiveServer.isHardcoreDeath(true, GameType.CREATIVE));
    }

    @Test
    @DisplayName("The owner's commands are clean for a player too")
    void ownerCommandsClean() {
        assertFalse(CommandAllowlist.taints("dungeontrain server kicks"));
        assertFalse(CommandAllowlist.taints("dt server status"));
        assertTrue(CommandAllowlist.taints("dt editor"));
    }

    @Test
    @DisplayName("Cheating and cheat mods count towards a ban; everything a fair player can trip over does not")
    void whatCounts() {
        assertTrue(LiveServer.Offence.CHEAT.counts());
        assertTrue(ClientModIntegrity.offenceFor(new Verdict(List.of("xray v1"), List.of("map v1"), List.of())).counts());
        assertFalse(ClientModIntegrity.offenceFor(new Verdict(List.of(), List.of("map v1"), List.of())).counts());
        assertFalse(LiveServer.Offence.NO_MOD_LIST.counts());
        assertFalse(LiveServer.Offence.SCALED_BODY.counts());
    }

    @Test
    @DisplayName("The warning's packet arrives whole, and the ordinary question is not a Live one")
    void packet() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ShowFreePlayConfirmPacket sent = ShowFreePlayConfirmPacket.live("/give", 2, LiveKickRule.NEVER_BAN);
        ShowFreePlayConfirmPacket.STREAM_CODEC.encode(buf, sent);
        assertEquals(sent, ShowFreePlayConfirmPacket.STREAM_CODEC.decode(buf));
        assertEquals(0, buf.readableBytes());
        assertFalse(new ShowFreePlayConfirmPacket("/give").live());
    }
}
