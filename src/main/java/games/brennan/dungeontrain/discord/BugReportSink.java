package games.brennan.dungeontrain.discord;

import com.mojang.logging.LogUtils;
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
     * Archive and post one report. If the post fails while the relay is unreachable, the report is kept
     * in {@link BugReportOutbox} and resent later; the player is told it is waiting. The future
     * completes on the server thread and never fails. {@code devRequestFull} is non-null when this
     * upload answers a developer log request (whether the full set was asked for).
     */
    public static CompletableFuture<Outcome> accept(ServerPlayer player, String optionLabel, String systemInfo,
                                                    List<LogBlob> files, @Nullable Boolean devRequestFull) {
        boolean hasFiles = files != null && !files.isEmpty();
        boolean hasSpec = systemInfo != null && !systemInfo.isBlank();
        if (!hasFiles && !hasSpec) {
            return CompletableFuture.completedFuture(Outcome.FAILED);
        }
        String name = player.getGameProfile().getName();

        // 1) Archive the logs on the server (durable copy; also what a later resend reads back).
        Path dir = hasFiles ? BugReportLogStore.archive(player.getUUID(), name, files) : null;
        String pathNote = !hasFiles ? null
                : dir == null ? "(server archive failed)" : BugReportLogStore.displayPath(dir);

        // 2) Post to the feedback feed with the files attached + a reference message.
        CompletableFuture<Boolean> posted = post(player, optionLabel, systemInfo, files, pathNote);
        LOGGER.info("[DungeonTrain] Bug report from {} ({}): {} file(s){} archived to {}",
                name, optionLabel, hasFiles ? files.size() : 0,
                hasSpec ? " + system info" : "", pathNote == null ? "(no archive)" : pathNote);

        // 3) A failed upload with logs on disk waits in the outbox for the relay to come back.
        CompletableFuture<Outcome> outcome = new CompletableFuture<>();
        MinecraftServer server = player.server;
        posted.whenComplete((ok, err) -> server.execute(() -> {
            if (Boolean.TRUE.equals(ok)) {
                outcome.complete(Outcome.SENT);
            } else if (dir != null && webhookConfigured()
                    && BugReportOutbox.enqueue(player, optionLabel, systemInfo, dir, devRequestFull)) {
                BugReportOutbox.notifySaved(player);
                outcome.complete(Outcome.QUEUED);
            } else {
                outcome.complete(Outcome.FAILED);
            }
        }));
        return outcome;
    }

    /**
     * Post an already-archived report. The future completes {@code true} only once Discord confirmed the
     * files post, {@code false} when there was nothing to post or the upload failed. Never fails.
     */
    static CompletableFuture<Boolean> post(ServerPlayer player, String optionLabel, String systemInfo,
                                           List<LogBlob> files, @Nullable String pathNote) {
        boolean hasFiles = files != null && !files.isEmpty();
        boolean hasSpec = systemInfo != null && !systemInfo.isBlank();
        List<DiscordService.NamedFile> attachments = new ArrayList<>(hasFiles ? files.size() : 0);
        if (hasFiles) {
            for (LogBlob b : files) {
                attachments.add(new DiscordService.NamedFile(b.filename(), b.bytes()));
            }
        }
        StringBuilder content = new StringBuilder("🐛 Bug report — **")
                .append(DiscordMarkdown.escape(sanitizeInline(optionLabel))).append("**");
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
