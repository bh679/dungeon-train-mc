package games.brennan.dungeontrain.data.owner;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.discord.TributeWebhook;
import games.brennan.dungeontrain.discord.WebhookSettings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Takes another player's answers, links and waiting posts out of a {@code config/} folder, before any of it is
 * loaded. Entries are set back to their defaults rather than removed, so NeoForge finds the files correct. Every
 * other setting stays: modpacks ship those on purpose.
 */
final class CopiedSettings {

    static final String CONSENT_FILE = "discordpresence-client.toml";
    static final String CONSENT = "network.networkConsent";
    static final String CONSENT_VERSION = "network.consentVersion";
    static final String UNSET = "UNSET";
    static final int NO_ANSWER = -1;
    static final String CHOICES_FILE = "dungeontrain-client.toml";
    static final String LIVE_FILE = "dungeontrain-live-client.toml";
    static final String WEBHOOK_STEM = "dungeontrain-tribute-webhook-client";
    static final String WEBHOOK_FILE = WEBHOOK_STEM + ".toml";
    static final String SET_ASIDE = "dungeontrain-set-aside";

    private static final Map<String, Object> CHOICE_DEFAULTS = Map.of(
        "contentMode.mode", "ADULT", "contentMode.devChat", true, "contentMode.publicPosts", true);
    private static final Map<String, Object> LIVE_DEFAULTS = Map.of("liveFeed.streamingEnabled", true);

    /** Discord Presence's per-player files: {@code {"<uuid>": …}}. */
    private static final List<String> PER_PLAYER = List.of("discordpresence-threads.json",
        "discordpresence-presence.json", "discordpresence-autoresponse.json", "discordpresence-surveys.json");
    static final String RESEND_QUEUE = "discordpresence-resend-queue.json";
    static final String DEATHS_SENT = "discordpresence-reincarnation.json";

    private final Path config;

    CopiedSettings(Path config) {
        this.config = config;
    }

    /** Puts the internet question back to "not asked". Returns which version of it was answered, or {@link #NO_ANSWER}. */
    int clearAnswer() throws IOException {
        Path file = config.resolve(CONSENT_FILE);
        if (!Files.isRegularFile(file)) return NO_ANSWER;
        try (CommentedFileConfig toml = load(file)) {
            Object was = toml.get(CONSENT);
            if (was == null || UNSET.equals(String.valueOf(was))) return NO_ANSWER;
            int version = toml.get(CONSENT_VERSION) instanceof Number n ? n.intValue() : 0;
            toml.set(CONSENT, UNSET);
            toml.set(CONSENT_VERSION, 0);
            toml.save();
            return version;
        }
    }

    /** Puts what the question card also asks (Adult or Kid, developer chat, public posts, livestreaming) back to default. */
    void clearChoices() throws IOException {
        setPresent(config.resolve(CHOICES_FILE), CHOICE_DEFAULTS);
        setPresent(config.resolve(LIVE_FILE), LIVE_DEFAULTS);
    }

    /** The saved webhook links. */
    List<String> webhooks() throws IOException {
        Path file = config.resolve(WEBHOOK_FILE);
        if (!Files.isRegularFile(file)) return List.of();
        try (CommentedFileConfig toml = load(file)) {
            return TributeWebhook.cleanList(strings(toml, "urls"));
        }
    }

    /** Deletes every webhook link {@code computer} doesn't know, and the settings backups that may hold one. */
    void clearWebhooks(ComputerMark computer) throws IOException {
        try (DirectoryStream<Path> backups = Files.newDirectoryStream(config, WEBHOOK_STEM + "*.bak")) {
            for (Path backup : backups) Files.deleteIfExists(backup);
        }
        Path file = config.resolve(WEBHOOK_FILE);
        if (!Files.isRegularFile(file)) return;
        try (CommentedFileConfig toml = load(file)) {
            List<String> kept = strings(toml, "urls").stream().filter(computer::knowsWebhook).toList();
            Set<String> ids = kept.stream().map(TributeWebhook::webhookId).collect(Collectors.toSet());
            toml.set("tributeWebhook.urls", kept);
            for (String list : List.of("names", "feeds")) {
                toml.set("tributeWebhook." + list, WebhookSettings.encode(WebhookSettings.parse(strings(toml, list)), ids));
            }
            toml.save();
        }
    }

    /** Drops other players' waiting posts and per-player notes; {@code player}'s own stay. */
    void clearWaiting(UUID player) throws IOException {
        Path aside = config.resolve(SET_ASIDE);
        for (String name : PER_PLAYER) keepOnly(config.resolve(name), player, aside);
        OwnerFiles.setAside(config.resolve(RESEND_QUEUE), aside);
        // The list of deaths already sent stays: without it this player's own would all be sent again.
        Path deaths = config.resolve(DEATHS_SENT);
        JsonObject sent = json(deaths);
        if (sent != null && sent.has("queue") && sent.get("queue").isJsonArray() && !sent.getAsJsonArray("queue").isEmpty()) {
            Files.copy(deaths, OwnerFiles.free(aside, DEATHS_SENT));
            sent.add("queue", new JsonArray());
            OwnerFiles.writeAtomically(deaths, sent.toString());
        }
    }

    private static void keepOnly(Path file, UUID player, Path aside) throws IOException {
        JsonObject all = json(file);
        if (all == null) return;
        JsonObject own = new JsonObject();
        if (all.has(player.toString())) own.add(player.toString(), all.get(player.toString()));
        if (own.size() == all.size()) return;
        Files.copy(file, OwnerFiles.free(aside, file.getFileName().toString()));
        OwnerFiles.writeAtomically(file, own.toString());
    }

    /** The object in {@code file}, or null when it is missing or damaged (its owner reads that as empty). */
    private static JsonObject json(Path file) throws IOException {
        if (!Files.isRegularFile(file)) return null;
        try {
            return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void setPresent(Path file, Map<String, Object> values) throws IOException {
        if (!Files.isRegularFile(file)) return;
        try (CommentedFileConfig toml = load(file)) {
            Map<String, Object> changed = new LinkedHashMap<>();
            values.forEach((path, value) -> {
                Object was = toml.get(path);
                if (was != null && !String.valueOf(was).equals(String.valueOf(value))) changed.put(path, value);
            });
            if (changed.isEmpty()) return;
            changed.forEach(toml::set);
            toml.save();
        }
    }

    private static Collection<String> strings(CommentedFileConfig toml, String list) {
        Object value = toml.get("tributeWebhook." + list);
        if (!(value instanceof List<?> items)) return List.of();
        return items.stream().filter(String.class::isInstance).map(String.class::cast).toList();
    }

    private static CommentedFileConfig load(Path file) throws IOException {
        CommentedFileConfig toml = CommentedFileConfig.builder(file).sync()
            .writingMode(WritingMode.REPLACE_ATOMIC).preserveInsertionOrder().build();
        try {
            toml.load();
            return toml;
        } catch (RuntimeException e) {
            toml.close();
            throw new IOException("Could not read " + file.getFileName(), e);
        }
    }
}
