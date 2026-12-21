package games.brennan.dungeontrain.discord;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.discordpresence.config.DiscordPresenceConfig;
import games.brennan.discordpresence.discord.DiscordService;
import games.brennan.dungeontrain.net.BugReportLogsPacket.LogBlob;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Server-side sink for a player's bug-report logs (from {@code BugReportLogsPacket}): archives them
 * under {@code logs/<version>/<user>/} via {@link BugReportLogStore}, then posts them as Discord
 * attachments to the feedback feed via Discord Presence
 * ({@link DiscordService#postFeedbackAttachments}). The Discord message names the chosen bug option,
 * lists the attached files, and references the server archive path. For a "Lag" report it also folds
 * the client-collected system-spec summary into the message as an inline code block (allocated game
 * memory, CPU/GPU, OS, launcher) so it's readable at a glance without downloading anything.
 * Best-effort throughout; {@link #accept} hands back whether the post landed, was saved to resend
 * once the relay answers again ({@link BugReportOutbox}), or was not sent.
 */
public final class BugReportSink {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Keep the spec block comfortably under Discord's 2000-char message limit (the rest is short). */
    private static final int MAX_SPEC_CHARS = 1700;

    private BugReportSink() {}

    /** How a report ended up: posted now, saved to resend once the relay answers, or not sent at all. */
    public enum Outcome { SENT, QUEUED, FAILED }

    /**
     * Archive and post one report. The report is kept in {@link BugReportOutbox} until the post lands,
     * so if the relay is unreachable it is resent later and the player is told it is waiting. The
     * future completes off the server thread and never fails. {@code devRequestFull} is non-null when this
     * upload answers a developer log request (whether the full set was asked for).
     */
    public static CompletableFuture<Outcome> accept(ServerPlayer player, String optionLabel, String systemInfo,
                                                    List<LogBlob> logs, @Nullable Boolean devRequestFull) {
        // The items the player picked for this report travel with its logs, archived and resent alike.
        List<LogBlob> files = devRequestFull == null ? BugReportItems.withItemsFile(player, logs) : logs;
        boolean hasFiles = files != null && !files.isEmpty();
        boolean hasSpec = systemInfo != null && !systemInfo.isBlank();
        if (!hasFiles && !hasSpec) {
            return CompletableFuture.completedFuture(Outcome.FAILED);
        }
        String name = player.getGameProfile().getName();
        // A survey answer's logs share the id its survey post already shows; a developer request gets its own.
        String reportId = devRequestFull == null
                ? BugReportIdPairing.forLogs(player.getUUID()) : BugReportId.generate();

        // 1) Archive the logs on the server (durable copy; also what a later resend reads back).
        Path dir = hasFiles ? BugReportLogStore.archive(player.getUUID(), name, files) : null;
        String pathNote = !hasFiles ? null
                : dir == null ? "(server archive failed)" : BugReportLogStore.displayPath(dir);

        // 2) Logs on disk + somewhere to post + internet allowed: write it to the outbox first, so a
        //    relay that is down (or a player who quits mid-upload) can't lose it.
        BugReportOutbox.Entry queued = dir != null && webhookConfigured() && networkAllowed(player.server)
                ? BugReportOutbox.enqueueInFlight(player, reportId, optionLabel, systemInfo, dir, devRequestFull)
                : null;

        // 3) Post to the feedback feed with the files attached + a reference message.
        CompletableFuture<Boolean> posted = post(player, reportId, optionLabel, systemInfo, files, pathNote);
        LOGGER.info("[DungeonTrain] Bug report {} from {} ({}): {} file(s){} archived to {}",
                reportId, name, optionLabel, hasFiles ? files.size() : 0,
                hasSpec ? " + system info" : "", pathNote == null ? "(no archive)" : pathNote);

        MinecraftServer server = player.server;
        return posted.handle((ok, err) -> {
            boolean landed = Boolean.TRUE.equals(ok);
            if (queued != null) BugReportOutbox.finish(server, queued, landed, true);
            return landed ? Outcome.SENT : queued != null ? Outcome.QUEUED : Outcome.FAILED;
        });
    }

    /**
     * Post an already-archived report under {@code reportId} (null: an older outbox entry with no id,
     * posted without one). The future completes {@code true} only once Discord confirmed the
     * files post, {@code false} when there was nothing to post or the upload failed. Never fails.
     */
    static CompletableFuture<Boolean> post(ServerPlayer player, @Nullable String reportId, String optionLabel,
                                           String systemInfo, List<LogBlob> files, @Nullable String pathNote) {
        boolean hasFiles = files != null && !files.isEmpty();
        boolean hasSpec = systemInfo != null && !systemInfo.isBlank();
        List<DiscordService.NamedFile> attachments = new ArrayList<>(hasFiles ? files.size() : 0);
        if (hasFiles) {
            for (LogBlob b : files) {
                attachments.add(new DiscordService.NamedFile(b.filename(), b.bytes()));
            }
        }
        StringBuilder content = new StringBuilder(headline(reportId, optionLabel));
        if (hasFiles) {
            String filenames = files.stream().map(LogBlob::filename).map(DiscordMarkdown::escape).collect(Collectors.joining(", "));
            content.append("\nAttached logs: ").append(filenames)
                    .append("\nArchived on server: `").append(pathNote).append("`");
        }
        if (hasSpec) {
            content.append("\nSystem info:\n").append(specBlock(systemInfo));
        }
        try {
            return DiscordService.get().postFeedbackAttachmentsAsync(player, content.toString(), attachments);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] bug-report post failed to start: {}", t.toString());
            return CompletableFuture.completedFuture(false);
        }
    }

    /**
     * The post's first lines: the answer, then the report id alone in a code block so it copies in one
     * go from the player's Discord thread. The relay reads the id back out of that block.
     */
    static String headline(@Nullable String reportId, String optionLabel) {
        StringBuilder sb = new StringBuilder("🐛 Bug report — **")
                .append(DiscordMarkdown.escape(sanitizeInline(optionLabel))).append("**");
        if (BugReportId.isValid(reportId)) {
            sb.append("\n```\n").append(reportId).append("\n```");
        }
        return sb.toString();
    }

    /**
     * Whether Discord Presence may use the network here: the same test it applies itself. A dedicated
     * server always may; singleplayer/LAN waits on the local player's "use the internet?" answer.
     */
    static boolean networkAllowed(MinecraftServer server) {
        if (server == null) return false;
        if (server.isDedicatedServer()) return true;
        try {
            return DiscordPresenceClientConfig.isGranted();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Whether Discord Presence has anywhere to post at all (no webhook = reports are never sent). */
    private static boolean webhookConfigured() {
        try {
            return !DiscordPresenceConfig.getWebhookUrl().isBlank();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Wrap the spec in a fenced code block, neutralising stray fences and truncating to fit Discord. */
    private static String specBlock(String spec) {
        String s = spec.replace("```", "ʼʼʼ");
        if (s.length() > MAX_SPEC_CHARS) {
            s = s.substring(0, MAX_SPEC_CHARS) + "\n…";
        }
        return "```\n" + s + "\n```";
    }

    private static String sanitizeInline(String s) {
        if (s == null || s.isBlank()) {
            return "Other";
        }
        return s.replace('\n', ' ').replace('\r', ' ').trim();
    }
}
