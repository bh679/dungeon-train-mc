package games.brennan.dungeontrain.data.owner;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import games.brennan.dungeontrain.data.owner.CopiedFolderCheck.Outcome;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CopiedFolderCheckTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final String HOOK_A = "https://discord.com/api/webhooks/123456789012345678/aaaaAAAA";
    private static final String HOOK_B = "https://discord.com/api/webhooks/223456789012345678/bbbbBBBB";

    @TempDir Path dir;
    private Path game;
    private Path config;

    @BeforeEach
    void playedByA() throws IOException {
        game = dir.resolve("game");
        config = game.resolve("config");
        write("config/discordpresence-client.toml",
            "[network]\n\tnetworkConsent = \"GRANTED\"\n\tconsentVersion = 3\n[chat]\n\ttagSuggestions = [\"@me\"]\n");
        write("config/dungeontrain-client.toml",
            "[contentMode]\n\tmode = \"KID\"\n\tdevChat = false\n\tpublicPosts = false\n[hud]\n\tscale = 2.5\n");
        write("config/dungeontrain-live-client.toml", "[liveFeed]\n\tstreamingEnabled = false\n\tcaptureFps = 11\n");
        webhooks(HOOK_A);
        write("config/dungeontrain-tribute-webhook-client-1.toml.bak", HOOK_A);
        write("config/discordpresence-threads.json", "{\"" + A + "\":\"1\",\"" + B + "\":\"2\"}");
        write("config/discordpresence-resend-queue.json", "[1]");
        write("config/discordpresence-reincarnation.json", "{\"posted\":[\"k\"],\"queue\":[{\"key\":\"q\"}]}");
        write("dungeontrain/outbox/relay-outbox.json", "[1]");
        write("dungeontrain/outbox/applied.json", "[1]");
        write("dungeontrain/backup-spool/x.json", "x");
        write("dungeontrain/nap-wake-spool/x.json", "x");
        write("dungeontrain/.live-report-key.json", "{}");
        write("dungeontrain/user/build.nbt", "mine");
        lives(A, A);
    }

    @Test
    void aMarkedCopyLosesEverythingThatWasTheOwners() throws IOException {
        check("pc-a", A);
        grant();
        Outcome out = check("pc-b", B);

        assertTrue(out.askAgain());
        assertEquals(-1, out.ownVersion());
        assertFalse(out.answerUnsafe());
        assertEquals("UNSET", toml("discordpresence-client.toml", "network.networkConsent"));
        assertEquals(0, (int) toml("discordpresence-client.toml", "network.consentVersion"));
        assertEquals("ADULT", toml("dungeontrain-client.toml", "contentMode.mode"));
        assertEquals(true, toml("dungeontrain-client.toml", "contentMode.devChat"));
        assertEquals(true, toml("dungeontrain-live-client.toml", "liveFeed.streamingEnabled"));
        assertEquals(List.of(), toml("dungeontrain-tribute-webhook-client.toml", "tributeWebhook.urls"));
        assertFalse(anyFileHolds("aaaaAAAA"), "the link is gone from every file, backups included");
        assertEquals("{\"" + B + "\":\"2\"}", read("config/discordpresence-threads.json"));
        assertFalse(exists("config/discordpresence-resend-queue.json"));
        assertEquals("{\"posted\":[\"k\"],\"queue\":[]}", read("config/discordpresence-reincarnation.json"));
        assertFalse(exists("dungeontrain/outbox/relay-outbox.json"));
        assertFalse(exists("dungeontrain/backup-spool"));
        assertFalse(exists("dungeontrain/nap-wake-spool"));
        assertFalse(exists("dungeontrain/.live-report-key.json"));
        assertEquals(List.of(), livesOf());
        assertTrue(exists("playermob/set-aside/lives.dat"));
    }

    @Test
    void aMarkedCopyKeepsWhatThePackShippedOnPurpose() throws IOException {
        check("pc-a", A);
        check("pc-b", B);
        assertEquals(2.5, toml("dungeontrain-client.toml", "hud.scale"));
        assertEquals(11, (int) toml("dungeontrain-live-client.toml", "liveFeed.captureFps"));
        assertEquals(List.of("@me"), toml("discordpresence-client.toml", "chat.tagSuggestions"));
        assertEquals("mine", read("dungeontrain/user/build.nbt"));
        assertTrue(exists("dungeontrain/outbox/applied.json"));
    }

    @Test
    void theFirstUpdateAsksOnceAndTouchesNothingElseOfThePlayers() throws IOException {
        Outcome out = check("pc-a", A);
        assertTrue(out.askAgain());
        assertEquals(3, out.ownVersion());
        assertEquals("UNSET", toml("discordpresence-client.toml", "network.networkConsent"));
        assertEquals("KID", toml("dungeontrain-client.toml", "contentMode.mode"));
        assertEquals(List.of(HOOK_A), toml("dungeontrain-tribute-webhook-client.toml", "tributeWebhook.urls"));
        assertTrue(exists("config/discordpresence-resend-queue.json"));
        assertTrue(exists("dungeontrain/outbox/relay-outbox.json"));
        assertTrue(exists("dungeontrain/.live-report-key.json"));
        assertEquals(List.of(A, A), livesOf());

        grant();
        assertFalse(check("pc-a", A).askAgain());
        assertEquals("GRANTED", toml("discordpresence-client.toml", "network.networkConsent"));
    }

    @Test
    void anUnmarkedFolderThisPlayerNeverPlayedInIsCleared() throws IOException {
        Outcome out = check("pc-b", B);
        assertTrue(out.askAgain());
        assertEquals(-1, out.ownVersion());
        assertEquals("ADULT", toml("dungeontrain-client.toml", "contentMode.mode"));
        assertEquals(List.of(), toml("dungeontrain-tribute-webhook-client.toml", "tributeWebhook.urls"));
        assertFalse(exists("dungeontrain/outbox/relay-outbox.json"));
        assertEquals(List.of(), livesOf());
    }

    @Test
    void anUnmarkedFolderKeepsOwnDeathsAndSetsOthersAside() throws IOException {
        lives(A, B, A);
        check("pc-b", B);
        assertEquals(List.of(B), livesOf());
        assertEquals("KID", toml("dungeontrain-client.toml", "contentMode.mode"), "B has played here");
        assertEquals(3, lives("playermob/set-aside/lives.dat").size());
    }

    @Test
    void statsAloneShowThePlayerPlayedHere() throws IOException {
        write("dungeontrain/stats/" + B + ".json", "{}");
        check("pc-b", B);
        assertTrue(exists("dungeontrain/outbox/relay-outbox.json"));
        assertEquals("KID", toml("dungeontrain-client.toml", "contentMode.mode"));
    }

    @Test
    void aNewComputerOrANewAccountAloneChangesNothing() throws IOException {
        check("pc-a", A);
        grant();
        assertFalse(check("pc-b", A).askAgain());
        assertFalse(check("pc-a", B).askAgain());
        assertEquals("GRANTED", toml("discordpresence-client.toml", "network.networkConsent"));
        assertEquals(List.of(A, A), livesOf());
        assertFalse(check("pc-c", B).askAgain(), "B was added to the mark");
    }

    @Test
    void aCopyIsClearedOnce() throws IOException {
        check("pc-a", A);
        check("pc-b", B);
        grant();
        assertFalse(check("pc-b", B).askAgain());
        assertEquals("GRANTED", toml("discordpresence-client.toml", "network.networkConsent"));
    }

    @Test
    void aPackUpdateOverTheSettingsAsksAgainButKeepsOwnDeathsAndWebhooks() throws IOException {
        check("pc-a", A);
        String makersMark = read("config/dungeontrain-owner.json");
        Files.delete(config.resolve("dungeontrain-owner.json"));
        Files.delete(game.resolve("playermob/.owner.json"));
        lives(B);
        webhooks(HOOK_B);
        check("pc-b", B);

        grant();
        webhooks(HOOK_A, HOOK_B);
        write("config/dungeontrain-owner.json", makersMark);
        assertTrue(check("pc-b", B).askAgain());
        assertEquals(List.of(HOOK_B), toml("dungeontrain-tribute-webhook-client.toml", "tributeWebhook.urls"));
        assertEquals(List.of(B), livesOf());
    }

    @Test
    void aBrandNewGameIsOnlyMarked() throws IOException {
        game = dir.resolve("new");
        config = game.resolve("config");
        Outcome out = check("pc-b", B);
        assertFalse(out.askAgain());
        assertFalse(out.answerUnsafe());
        assertTrue(exists("config/dungeontrain-owner.json"));
        assertTrue(exists("playermob/.owner.json"));
        assertTrue(exists("dungeontrain/.owner.json"));
    }

    @Test
    void aDamagedAnswerIsNotTrustedAndTriedAgain() throws IOException {
        write("config/discordpresence-client.toml", "[network\nnetworkConsent = GRANTED");
        assertTrue(check("pc-b", B).answerUnsafe());
        assertFalse(exists("config/dungeontrain-owner.json"), "not marked, so the next start tries again");
        grant();
        Outcome out = check("pc-b", B);
        assertTrue(out.askAgain());
        assertFalse(out.answerUnsafe());
    }

    @Test
    void aDamagedDeathLogIsLeftAlone() throws IOException {
        write("playermob/lives.dat", "not nbt");
        check("pc-b", B);
        assertEquals("not nbt", read("playermob/lives.dat"));
        assertFalse(exists("playermob/.owner.json"));
    }

    @Test
    void waitingDeathReportsStayOnlyForPlayersWhoPlayedHere() throws IOException {
        UUID guest = UUID.randomUUID();
        check("pc-a", A);
        Path mark = game.resolve("playermob/.owner.json");
        OwnerMark.read(mark).withGuests(List.of(guest)).write(mark);
        String mine = report("/telemetry/death", A);
        String friends = report("/telemetry/run-summary", guest);
        String book = report("/telemetry/book-read", B);
        String odd = "{\"path\":\"/telemetry/death\",\"body\":\"not json\"}";
        write("dungeontrain/outbox/relay-outbox.json", "{\"pending\":[" + String.join(",", mine, friends, book, odd,
            report("/telemetry/death-detail", B), report("/telemetry/run-summary", B)) + "]}");
        write("config/discordpresence-reincarnation.json", "{\"posted\":[\"k\"],\"queue\":[{\"key\":\"1\",\"playerId\":\""
            + A + "\"},{\"key\":\"2\",\"playerId\":\"" + B + "\"},{\"key\":\"3\"}]}");
        check("pc-a", A);

        assertEquals("{\"pending\":[" + String.join(",", mine, friends, book, odd) + "]}",
            read("dungeontrain/outbox/relay-outbox.json"));
        assertEquals("{\"posted\":[\"k\"],\"queue\":[{\"key\":\"1\",\"playerId\":\"" + A + "\"},{\"key\":\"3\"}]}",
            read("config/discordpresence-reincarnation.json"));
        assertTrue(exists("dungeontrain/set-aside/relay-outbox.json"));
        assertTrue(exists("config/dungeontrain-set-aside/discordpresence-reincarnation.json"));
    }

    @Test
    void waitingReportsAreLeftAloneUntilGuestsAreNoted() throws IOException {
        check("pc-a", A);
        Path mark = game.resolve("playermob/.owner.json");
        OwnerMark now = OwnerMark.read(mark);
        new OwnerMark(now.computers(), now.players(), null).write(mark);
        String waiting = "{\"pending\":[" + report("/telemetry/death", B) + "]}";
        write("dungeontrain/outbox/relay-outbox.json", waiting);
        check("pc-a", A);
        assertEquals(waiting, read("dungeontrain/outbox/relay-outbox.json"));
    }

    private static String report(String path, UUID player) {
        return "{\"path\":\"" + path + "\",\"body\":\"{\\\"uuid\\\":\\\"" + player + "\\\"}\"}";
    }

    private Outcome check(String home, UUID player) {
        return CopiedFolderCheck.run(game, config, ComputerMark.open(Optional.of(dir.resolve(home)), game), player);
    }

    private void grant() throws IOException {
        write("config/discordpresence-client.toml",
            "[network]\n\tnetworkConsent = \"GRANTED\"\n\tconsentVersion = 3\n[chat]\n\ttagSuggestions = [\"@me\"]\n");
    }

    private void webhooks(String... urls) throws IOException {
        write("config/dungeontrain-tribute-webhook-client.toml", "[tributeWebhook]\n\turls = [\""
            + String.join("\", \"", urls) + "\"]\n\tnames = [\"123456789012345678=A\"]\n\tfeeds = []\n");
    }

    private void lives(UUID... players) throws IOException {
        ListTag deaths = new ListTag();
        for (UUID player : players) {
            CompoundTag life = new CompoundTag();
            life.putUUID("UUID", player);
            deaths.add(life);
        }
        CompoundTag log = new CompoundTag();
        log.put("Deaths", deaths);
        log.putLong("NextId", 99);
        Files.createDirectories(game.resolve("playermob"));
        NbtIo.writeCompressed(log, game.resolve("playermob/lives.dat"));
    }

    private ListTag lives(String path) throws IOException {
        CompoundTag log = NbtIo.readCompressed(game.resolve(path), NbtAccounter.unlimitedHeap());
        assertEquals(99, log.getLong("NextId"));
        return log.getList("Deaths", Tag.TAG_COMPOUND);
    }

    private List<UUID> livesOf() throws IOException {
        return lives("playermob/lives.dat").stream().map(t -> ((CompoundTag) t).getUUID("UUID")).toList();
    }

    @SuppressWarnings("unchecked")
    private <T> T toml(String file, String path) {
        try (CommentedFileConfig c = CommentedFileConfig.of(config.resolve(file))) {
            c.load();
            Object value = c.get(path);
            assertNotNull(value, path);
            return (T) value;
        }
    }

    private boolean anyFileHolds(String text) throws IOException {
        try (Stream<Path> files = Files.walk(game)) {
            return files.filter(Files::isRegularFile).anyMatch(f -> {
                try {
                    return new String(Files.readAllBytes(f), java.nio.charset.StandardCharsets.ISO_8859_1).contains(text);
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
        }
    }

    private boolean exists(String path) {
        return Files.exists(game.resolve(path));
    }

    private String read(String path) throws IOException {
        return Files.readString(game.resolve(path));
    }

    private void write(String path, String text) throws IOException {
        Path file = game.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }
}
