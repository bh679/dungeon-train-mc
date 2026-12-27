package games.brennan.dungeontrain.data.owner;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.discord.TributeWebhook;
import games.brennan.dungeontrain.nap.NapRestore;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * This computer's own half of {@link OwnerMark}: a random id kept outside the game folder, so a copy of the game
 * never brings it along. Says nothing about the computer and is never sent.
 *
 * <p>It also remembers which webhook links were used here, as fingerprints, so a modpack update that overwrites the
 * player's settings with the maker's can't cost them their own links.</p>
 *
 * <p>No-throw: a locked-down computer simply has no id ({@link #id()} null) and only the player is compared.</p>
 */
public final class ComputerMark {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String FILE = "computer.json";
    private static final int MAX_WEBHOOKS = 200;

    /** Null when this computer can't keep a file outside the game folder. */
    @Nullable private final Path file;
    @Nullable private final String id;
    private final Set<String> webhooks;

    private ComputerMark(@Nullable Path file, @Nullable String id, Set<String> webhooks) {
        this.file = file;
        this.id = id;
        this.webhooks = Set.copyOf(webhooks);
    }

    /**
     * The mark kept in {@code dir}, made on first use. {@code dir} inside {@code gameDir} counts as none: some
     * launchers point the home folder there, and the id would then travel with the copy.
     */
    public static ComputerMark open(Optional<Path> dir, Path gameDir) {
        if (dir.isEmpty() || dir.get().toAbsolutePath().normalize().startsWith(gameDir.toAbsolutePath().normalize())) {
            return new ComputerMark(null, null, Set.of());
        }
        Path file = dir.get().resolve(FILE);
        ComputerMark kept = read(file);
        if (kept != null) return kept;
        ComputerMark made = new ComputerMark(file, UUID.randomUUID().toString(), Set.of());
        try {
            made.write();
            return made;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not keep this computer's mark; only the player is compared ({})", e.toString());
            return new ComputerMark(null, null, Set.of());
        }
    }

    /** This computer's id, or null when it can't keep one. */
    @Nullable
    public String id() {
        return id;
    }

    /** Whether {@code url} was used on this computer before. */
    boolean knowsWebhook(String url) {
        return webhooks.contains(fingerprint(url));
    }

    /** Remembers {@code urls} as this computer's own. */
    void rememberWebhooks(Collection<String> urls) throws IOException {
        if (file == null) return;
        Set<String> all = new LinkedHashSet<>(webhooks);
        boolean added = false;
        for (String url : urls) added |= all.add(fingerprint(url));
        if (!added || all.size() > MAX_WEBHOOKS) return;
        new ComputerMark(file, id, all).write();
    }

    private static String fingerprint(String url) {
        return NapRestore.sha256(TributeWebhook.normalize(url).getBytes(StandardCharsets.UTF_8));
    }

    @Nullable
    private static ComputerMark read(Path file) {
        if (!Files.isRegularFile(file)) return null;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            String id = UUID.fromString(o.get("id").getAsString()).toString();
            return new ComputerMark(file, id, OwnerFiles.strings(o.get("webhooks")));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] This computer's mark was unreadable; making a new one ({})", e.toString());
            return null;
        }
    }

    private void write() throws IOException {
        if (file == null) return;
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.add("webhooks", OwnerFiles.array(webhooks));
        OwnerFiles.writeAtomically(file, o.toString());
    }
}
