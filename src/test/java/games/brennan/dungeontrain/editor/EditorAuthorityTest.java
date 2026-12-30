package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.builder.relay.BuilderNoteEdits;
import games.brennan.dungeontrain.builder.relay.BuilderRelayDownload;
import games.brennan.dungeontrain.builder.relay.BuilderRelayInstall;
import games.brennan.dungeontrain.builder.relay.BuilderRelayReload;
import games.brennan.dungeontrain.builder.relay.BuilderReviewEdits;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who may change a shared world's train content, and that every way in asks. */
final class EditorAuthorityTest {

    @Test
    @DisplayName("the host counts with cheats off, an operator counts anywhere, a guest does not")
    void theRule() {
        assertTrue(EditorAuthority.allows(true, false), "single player with cheats off holds no permission level");
        assertTrue(EditorAuthority.allows(false, true));
        assertTrue(EditorAuthority.allows(true, true));
        assertFalse(EditorAuthority.allows(false, false));
    }

    @Test
    @DisplayName("nobody is not somebody")
    void nullIsRefused() {
        assertFalse(EditorAuthority.canManage((ServerPlayer) null));
        assertFalse(EditorAuthority.canManage((CommandSourceStack) null));
        assertFalse(BuilderNoteEdits.isDeveloper(null));
        assertFalse(BuilderReviewEdits.canReview(null, "anyone"));
    }

    @Test
    @DisplayName("a refused load or reload says so at once, before anything is fetched")
    void loadsAreRefusedFirst() {
        BuilderRelayDownload.Result load = BuilderRelayDownload.download(null, null, 1).getNow(null);
        assertEquals(BuilderRelayDownload.Outcome.NOT_ALLOWED, load.outcome());
        BuilderRelayDownload.Result replace = BuilderRelayDownload.download(null, null, 1,
            BuilderRelayInstall.Resolution.REPLACE, "", "", "", false, true, "").getNow(null);
        assertEquals(BuilderRelayDownload.Outcome.NOT_ALLOWED, replace.outcome());
        BuilderRelayDownload.Result reload = BuilderRelayReload.reload(null, null, 1, "x", "", false, 0, true,
            BuilderRelayDownload.PrefabAnswer.UNASKED).getNow(null);
        assertEquals(BuilderRelayDownload.Outcome.NOT_ALLOWED, reload.outcome());
    }

    /** No live server in a unit test, so the handlers that need one are read instead. */
    @ParameterizedTest
    @ValueSource(strings = {
        "net/EditorChangesRequestPacket.java",
        "net/EditorUnsavedRequestPacket.java",
        "net/ManualSpawnRequestPacket.java",
        "event/CustomContentPromptEvents.java",
        "command/CustomContentCommand.java",
        "builder/relay/BuilderRelayUpload.java",
        "builder/relay/BuilderRelayHistory.java",
    })
    @DisplayName("each of the other ways in asks the same question")
    void everyDoorAsks(String file) throws IOException {
        Path source = RepoPaths.resources().resolveSibling("java/games/brennan/dungeontrain").resolve(file);
        assertTrue(Files.readString(source).contains("EditorAuthority.canManage("), file);
    }
}
