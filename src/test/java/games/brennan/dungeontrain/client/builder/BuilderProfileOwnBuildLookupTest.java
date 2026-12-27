package games.brennan.dungeontrain.client.builder;

import games.brennan.dungeontrain.builder.relay.BuilderNoteEdits;
import games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds;
import games.brennan.dungeontrain.builder.relay.BuilderRelayKinds;
import games.brennan.dungeontrain.editor.EditorCategory;
import games.brennan.dungeontrain.editor.EditorRoster;
import games.brennan.dungeontrain.editor.PlotCategory;
import games.brennan.dungeontrain.editor.relay.EditorRelayWrite;
import games.brennan.dungeontrain.net.BuilderProfilePacket;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A later editor world finds the player's own uploads by what they are filed under: the world itself
 * recorded nothing about them, and Submit for Review was greyed on every build from an earlier session.
 */
class BuilderProfileOwnBuildLookupTest {

    private static final String DASHED = "3b6eb292-8fe2-433e-9975-8f754a3966f2";
    private static final String BARE = "3b6eb2928fe2433e99758f754a3966f2";

    private static BuilderProfilePacket.Entry build(int id, String kind, String subKind, String name) {
        return new BuilderProfilePacket.Entry(id, kind, subKind, name, false, "", "none", "", 0,
                false, BARE, "Builder", false);
    }

    private static List<String> contentsKeys(String name) {
        return EditorRoster.relayKeysFor(EditorCategory.CONTENTS.id(), "", name, name);
    }

    @Test
    void findsAnUploadThisWorldNeverMade() {
        List<BuilderProfilePacket.Entry> mine = List.of(
                build(10, BuilderRelayKinds.CONTENTS, "", "lounge"),
                build(11, BuilderRelayKinds.CONTENTS, "", "bar"));
        assertEquals(11, BuilderProfileState.newestFiledUnder(mine, contentsKeys("bar")).relayId());
    }

    @Test
    void nothingUploadedUnderThatNameStaysUnfound() {
        List<BuilderProfilePacket.Entry> mine = List.of(build(10, BuilderRelayKinds.CONTENTS, "", "lounge"));
        assertNull(BuilderProfileState.newestFiledUnder(mine, contentsKeys("kitchen")));
        assertNull(BuilderProfileState.newestFiledUnder(List.of(), contentsKeys("lounge")));
        assertNull(BuilderProfileState.newestFiledUnder(null, contentsKeys("lounge")));
    }

    @Test
    void severalCopiesOfOneNameGiveTheNewest() {
        List<BuilderProfilePacket.Entry> mine = List.of(
                build(67911, BuilderRelayKinds.CONTENTS, "", "parkciv"),
                build(67952, BuilderRelayKinds.CONTENTS, "", "parkciv"),
                build(67943, BuilderRelayKinds.CONTENTS, "", "parkciv"));
        assertEquals(67952, BuilderProfileState.newestFiledUnder(mine, contentsKeys("parkciv")).relayId());
    }

    @Test
    void sameNameUnderAnotherKindIsNotThisTemplate() {
        List<BuilderProfilePacket.Entry> mine = List.of(build(5, BuilderRelayKinds.CARRIAGE, "", "room"));
        assertNull(BuilderProfileState.newestFiledUnder(mine, contentsKeys("room")));
    }

    @Test
    void wholeRoomIsFoundUnderItsOwnSubKindBeforeAShellOfTheSameName() {
        List<BuilderProfilePacket.Entry> mine = List.of(
                build(90, BuilderRelayKinds.CARRIAGE, "", "hall"),
                build(40, BuilderRelayKinds.CARRIAGE, EditorRelayWrite.WHOLE_ROOM_SUBKIND, "hall"));
        List<String> keys = EditorRoster.relayKeysFor(PlotCategory.WHOLE.id(), "", "hall", "hall");
        assertEquals(40, BuilderProfileState.newestFiledUnder(mine, keys).relayId());
        assertEquals(BuilderRelayBuilds.keyOf(BuilderRelayKinds.CARRIAGE, EditorRelayWrite.WHOLE_ROOM_SUBKIND, "hall"),
                keys.get(0));
    }

    @Test
    void theRelaysBareOwnerIdIsTheSamePlayerAsTheGamesDashedOne() {
        assertTrue(BuilderNoteEdits.sameOwner(DASHED, BARE));
        assertFalse(DASHED.equals(BARE));
        assertFalse(BuilderNoteEdits.sameOwner(DASHED, ""));
    }
}
