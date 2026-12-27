package games.brennan.dungeontrain.data.owner;

import games.brennan.dungeontrain.data.owner.OwnerMark.Verdict;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnerMarkTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    @TempDir Path dir;

    @Test
    void onlyAFolderThatKnowsNeitherIsForeign() {
        OwnerMark mark = OwnerMark.of("pc-a", A);
        assertEquals(Verdict.OWN, OwnerMark.judge(mark, "pc-a", A));
        assertEquals(Verdict.OWN, OwnerMark.judge(mark, "pc-b", A), "same player, new computer");
        assertEquals(Verdict.OWN, OwnerMark.judge(mark, "pc-a", B), "same computer, other account");
        assertEquals(Verdict.FOREIGN, OwnerMark.judge(mark, "pc-b", B));
        assertEquals(Verdict.UNMARKED, OwnerMark.judge(null, "pc-a", A));
    }

    @Test
    void withoutAComputerOnlyThePlayerCounts() {
        OwnerMark mark = OwnerMark.of(null, A);
        assertEquals(Verdict.OWN, OwnerMark.judge(mark, null, A));
        assertEquals(Verdict.FOREIGN, OwnerMark.judge(mark, null, B));
    }

    @Test
    void readsBackWhatItWroteAndNamesNobody() throws IOException {
        Path file = dir.resolve("sub/mark.json");
        OwnerMark mark = OwnerMark.of("pc-a", A).with("pc-b", B);
        mark.write(file);
        assertEquals(mark, OwnerMark.read(file));
        assertFalse(Files.readString(file).contains(A.toString()));
    }

    @Test
    void aMissingOrDamagedMarkIsNoMark() throws IOException {
        assertNull(OwnerMark.read(dir.resolve("none")));
        for (String bad : new String[] {"", "{", "[]", "{}", "{\"players\":3}", "null"}) {
            Path file = Files.writeString(dir.resolve("bad"), bad);
            assertNull(OwnerMark.read(file), bad);
        }
    }

    @Test
    void theNewestSixteenAreKept() {
        OwnerMark mark = OwnerMark.of("pc-0", A);
        for (int i = 1; i <= 20; i++) mark = mark.with("pc-" + i, A);
        assertEquals(OwnerMark.MAX, mark.computers().size());
        assertTrue(mark.computers().contains("pc-20"));
        assertFalse(mark.computers().contains("pc-0"));
    }

    @Test
    void aGuestHasPlayedHereButItIsNotTheirFolder() throws IOException {
        UUID guest = UUID.randomUUID();
        OwnerMark mark = OwnerMark.of("pc-a", A).withGuests(java.util.List.of(guest, A)).with("pc-b", A);
        assertTrue(mark.hasPlayed(A));
        assertTrue(mark.hasPlayed(guest));
        assertFalse(mark.hasPlayed(B));
        assertEquals(1, mark.guests().size(), "the owner is no guest");
        assertEquals(Verdict.FOREIGN, OwnerMark.judge(mark, "pc-g", guest));
        Path file = dir.resolve("mark.json");
        mark.write(file);
        assertEquals(mark, OwnerMark.read(file));
        assertFalse(Files.readString(file).contains(guest.toString()));
    }

    @Test
    void aMarkFromBeforeGuestsSaysSoUntilTheyAreNoted() throws IOException {
        Path file = Files.writeString(dir.resolve("old"), "{\"computers\":[\"pc-a\"],\"players\":[\"" + OwnerMark.scramble(A) + "\"]}");
        OwnerMark old = OwnerMark.read(file);
        assertNull(old.guests());
        assertNull(old.with("pc-b", B).guests());
        assertTrue(old.hasPlayed(A));
        OwnerMark noted = old.withGuests(java.util.List.of(A));
        assertEquals(java.util.Set.of(), noted.guests());
    }

    @Test
    void theComputerKeepsOneIdOutsideTheGame() throws IOException {
        Path game = dir.resolve("game");
        Optional<Path> home = Optional.of(dir.resolve("home"));
        String id = ComputerMark.open(home, game).id();
        assertNotNull(id);
        assertEquals(id, ComputerMark.open(home, game).id());
        Files.writeString(home.get().resolve(ComputerMark.FILE), "{broken");
        assertNotEquals(id, ComputerMark.open(home, game).id());
    }

    @Test
    void aComputerThatCannotKeepAFileHasNoId() throws IOException {
        Path game = dir.resolve("game");
        assertNull(ComputerMark.open(Optional.empty(), game).id());
        assertNull(ComputerMark.open(Optional.of(game.resolve("home")), game).id(), "it would travel with the copy");
        Path blocked = Files.writeString(dir.resolve("a-file"), "x");
        assertNull(ComputerMark.open(Optional.of(blocked), game).id());
    }

    @Test
    void aComputerRemembersItsWebhooksWithoutKeepingThem() throws IOException {
        Path game = dir.resolve("game");
        Optional<Path> home = Optional.of(dir.resolve("home"));
        String url = "https://discord.com/api/webhooks/123456789012345678/abcDEF";
        ComputerMark.open(home, game).rememberWebhooks(java.util.List.of(url));
        assertTrue(ComputerMark.open(home, game).knowsWebhook(url));
        assertFalse(ComputerMark.open(home, game).knowsWebhook(url + "x"));
        assertFalse(Files.readString(home.get().resolve(ComputerMark.FILE)).contains("abcDEF"));
    }
}
