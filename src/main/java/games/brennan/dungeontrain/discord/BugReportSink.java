package games.brennan.dungeontrain.discord;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceConfig;
import games.brennan.discordpresence.discord.DiscordService;
import games.brennan.dungeontrain.event.UploadConsent;
import games.brennan.dungeontrain.net.BugReportLogsPacket.LogBlob;
import games.brennan.dungeontrain.net.PacketLimits;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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

    /** Most a report's gzipped files may add up to. The client's biggest set, "/bug full", aims for half of it. */
    static final long MAX_TOTAL_BYTES = 8L * 1024 * 1024;
    private static final long ARCHIVE_WAIT_SECONDS = 5;
    /** Writes reports to disk, one at a time, off the server thread. */
    private static final Executor ARCHIVER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "DungeonTrain-BugReportArchiver");
        t.setDaemon(true);
        return t;
    });

    private BugReportSink() {}

    /** How a report ended up: posted now, saved to resend once the relay answers, or not sent at all. */
    public enum Outcome { SENT, QUEUED, FAILED }

    /**
     * Archive and post one report. The report is kept in {@link BugReportOutbox} until the post lands,
     * so if the relay is unreachable it is resent later and the player is told it is waiting. The
     * future completes off the server thread and never fails. {@code devRequestFull} is non-null when this
     * upload answers a developer log request (whether the full set was asked for).
     *
     * <p>Nothing is written or sent without consent, over {@link #MAX_TOTAL_BYTES}, or past
     * {@link PacketLimits#BUG_LOGS}. A Server Test world's reports are taken: they are what testing is for.
     * The files are written on {@link #ARCHIVER}; the post goes back to the server thread.</p>
     */
    public static CompletableFuture<Outcome> accept(ServerPlayer player, String optionLabel, String systemInfo,
                                                    List<LogBlob> logs, @Nullable Boolean devRequestFull) {
        if (!UploadConsent.allowed(player) || !fits(logs)
                || (devRequestFull == null && !PacketLimits.BUG_LOGS.allow(player.getUUID()))) {
            return CompletableFuture.completedFuture(Outcome.FAILED);
        }
        // The items the player picked for this report travel with its logs, archived and resent alike.
        List<LogBlob> files = devRequestFull == null ? BugReportItems.withItemsFile(player, logs) : logs;
        boolean hasFiles = files != null && !files.isEmpty();
        boolean hasSpec = systemInfo != null && !systemInfo.isBlank();
        if (!hasFiles && !hasSpec) {
            return CompletableFuture.completedFuture(Outcome.FAILED);
        }
        // A survey answer's logs share the id its survey post already shows; a developer request gets its own.
        String reportId = devRequestFull == null
                ? BugReportIdPairing.forLogs(player.getUUID()) : BugReportId.generate();
        Report report = new Report(player, reportId, optionLabel, systemInfo, hasFiles ? files : List.of(), devRequestFull);
        CompletableFuture<Outcome> outcome = new CompletableFuture<>();
        ARCHIVER.execute(() -> {
            try {
                archiveThenPost(report, outcome);
            } catch (Throwable t) {
                LOGGER.warn("[DungeonTrain] bug report {} could not be archived: {}", reportId, t.toString());
                outcome.complete(Outcome.FAILED);
            }
        });
        return outcome;
    }

    /** One accepted report on its way to the disk and Discord. */
    private record Report(ServerPlayer player, String id, String optionLabel, String systemInfo,
                          List<LogBlob> files, @Nullable Boolean devRequestFull) {}

    /** On {@link #ARCHIVER}: write the files, queue the report, hand the post to the server thread. */
    private static void archiveThenPost(Report r, CompletableFuture<Outcome> outcome) {
        String name = r.player().getGameProfile().getName();
        MinecraftServer server = r.player().server;
        boolean hasFiles = !r.files().isEmpty();
        // 1) Archive the logs on the server (durable copy; also what a later resend reads back).
        Path dir = hasFiles ? BugReportLogStore.archive(r.player().getUUID(), name, r.files()) : null;
        String pathNote = !hasFiles ? null
                : dir == null ? "(server archive failed)" : BugReportLogStore.displayPath(dir);

        // 2) Logs on disk + somewhere to post: write it to the outbox first, so a relay that is down
        //    (or a player who quits mid-upload) can't lose it.
        BugReportOutbox.Entry queued = dir != null && webhookConfigured()
                ? BugReportOutbox.enqueueInFlight(r.player(), r.id(), r.optionLabel(), r.systemInfo(), dir, r.devRequestFull())
                : null;
        LOGGER.info("[DungeonTrain] Bug report {} from {} ({}): {} file(s){} archived to {}",
                r.id(), name, r.optionLabel(), r.files().size(),
                r.systemInfo() == null || r.systemInfo().isBlank() ? "" : " + system info",
                pathNote == null ? "(no archive)" : pathNote);

        // 3) Post to the feedback feed with the files attached + a reference message.
        if (queued != null && !BugReportOutbox.handOver(!server.isRunning() || server.isStopped(), queued.id())) {
            outcome.complete(Outcome.QUEUED); // the server is closing: the next one sends it
            return;
        }
        server.execute(() -> {
            if (queued != null) BugReportOutbox.started(queued.id());
            post(r.player(), r.id(), r.optionLabel(), r.systemInfo(), r.files(), pathNote).whenComplete((ok, err) -> {
                boolean landed = Boolean.TRUE.equals(ok);
                if (queued != null) BugReportOutbox.finish(server, queued, landed, true);
                outcome.complete(landed ? Outcome.SENT : queued != null ? Outcome.QUEUED : Outcome.FAILED);
            });
        });
    }

    /** Whether a report's files are within {@link #MAX_TOTAL_BYTES} together. */
    static boolean fits(@Nullable List<LogBlob> files) {
        return files == null || files.stream().mapToLong(f -> f.bytes().length).sum() <= MAX_TOTAL_BYTES;
    }

    /** Wait a moment for the reports accepted so far to be on disk and in the outbox. Called as the server stops. */
    static void awaitArchives() {
        try {
            CompletableFuture.runAsync(() -> { }, ARCHIVER).get(ARCHIVE_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warn("[DungeonTrain] bug reports were still being written as the server stopped");
        }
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
     * Whether this machine may use the network at all: a dedicated server by its operator's setting,
     * singleplayer/LAN by the host's own "use the internet?" answer (event/ServerProfiles).
     */
    static boolean networkAllowed(MinecraftServer server) {
        try {
            return UploadConsent.machine(server);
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
