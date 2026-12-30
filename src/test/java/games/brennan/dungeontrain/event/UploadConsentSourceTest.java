package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keeps two shortcuts out of the code that decides whether something about a player is sent:
 *
 * <ul>
 *   <li>"this is a dedicated server, so yes": a dedicated server's players each have their own answer,
 *       and its operator has one too ({@link UploadConsent}).</li>
 *   <li>a player-data report gated on the operator's telemetry switch alone.</li>
 * </ul>
 */
class UploadConsentSourceTest {

    private static final Path MAIN =
            games.brennan.dungeontrain.RepoPaths.root().resolve("src/main/java/games/brennan/dungeontrain");

    /** A dedicated-server check OR-ed with anything on a line that also speaks of consent. */
    private static final Pattern DEDICATED_SHORTCUT = Pattern.compile(
            "isDedicatedServer\\(\\)\\s*\\|\\|.*(Consent|isGranted|networkAllowed)"
            + "|(Consent|isGranted|networkAllowed).*\\|\\|\\s*\\S*isDedicatedServer\\(\\)");

    /** Reporters that send data about one player; each must ask {@link UploadConsent}. */
    private static final List<String> PLAYER_REPORTERS = List.of(
            "discord/DeathReporter.java", "discord/DeathDetailReporter.java",
            "discord/DeathEquipmentReporter.java", "discord/DeathInventoryReporter.java",
            "discord/RunSummaryReporter.java", "discord/PortalStatsReporter.java",
            "discord/BuilderTimeReporter.java", "discord/WorldInfoReporter.java",
            "discord/BugReportSink.java", "discord/BugReportOutbox.java",
            "hack/HackReports.java", "chest/ChestReports.java", "loot/VaultFinds.java",
            "advancement/FirstEverAdvancements.java", "advancement/AdvancementVouch.java",
            "advancement/KeptAdvancements.java", "echo/EchoUsageReporter.java",
            "event/LiveCloseCallEvents.java", "net/RideGalleryPacket.java", "net/ModRecommendPacket.java",
            "net/BookReadClosedPacket.java", "net/BookVotePacket.java", "net/BookReportPacket.java",
            "net/BookProtestPacket.java", "net/BookBoostPacket.java");

    @Test
    void noConsentCheckIsShortCutByBeingADedicatedServer() throws IOException {
        List<String> hits = new ArrayList<>();
        try (Stream<Path> files = Files.walk(MAIN)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                List<String> lines = Files.readAllLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    String code = line.strip();
                    if (code.startsWith("*") || code.startsWith("//") || code.startsWith("/*")) continue;
                    if (DEDICATED_SHORTCUT.matcher(line).find()) hits.add(MAIN.relativize(file) + ":" + (i + 1));
                }
            }
        }
        assertTrue(hits.isEmpty(), "a dedicated server is not by itself consent; use UploadConsent: " + hits);
    }

    @Test
    void everyPlayerReporterAsksTheUploadRule() throws IOException {
        List<String> missing = new ArrayList<>();
        for (String name : PLAYER_REPORTERS) {
            if (!Files.readString(MAIN.resolve(name)).contains("UploadConsent.")) missing.add(name);
        }
        assertTrue(missing.isEmpty(), "these send player data without asking UploadConsent: " + missing);
    }
}
