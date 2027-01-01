package games.brennan.dungeontrain.vault;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.data.SealedJson;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The number the relay last gave this computer for each of a player's vaults (dp-relay {@code player-vault.js}),
 * one per difficulty, kept at {@code <gameDir>/dungeontrain/vault-state/<uuid>.json}. Every vault upload says
 * the number it started from, which is how the relay tells a computer that is behind from one that is not.
 *
 * <p>Numbers only: nothing of the vault itself is kept here, and nothing here changes what a player owns.
 * Sealed ({@link SealedJson}) so a hand edit reads as no number at all. {@link #known} never touches the disk:
 * it answers from what {@link #load} read, so the server thread can ask.</p>
 */
public final class VaultState {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String DIR = "vault-state";
    private static final int SCHEMA = 1;
    private static final String STORE = "vault-state";
    private static final Pattern DIFFICULTY = Pattern.compile("[a-z]{1,24}");
    /** More vaults than there are difficulties is not a file of ours. */
    private static final int MAX_VAULTS = 16;

    private static volatile Supplier<Path> dir = () -> PlayerDataPaths.dir(DIR);
    private static final Map<UUID, Map<String, Long>> LOADED = new ConcurrentHashMap<>();

    private VaultState() {}

    /** Read {@code player}'s numbers from disk, once. Any thread but the server's. Never throws. */
    public static void load(UUID player) {
        LOADED.computeIfAbsent(player, VaultState::read);
    }

    /** The number for {@code difficulty}, or null when there is none or {@link #load} has not run. No disk. */
    @Nullable
    public static Long known(UUID player, String difficulty) {
        Map<String, Long> numbers = LOADED.get(player);
        return numbers == null ? null : numbers.get(difficulty);
    }

    /** The relay gave {@code player}'s {@code difficulty} vault the number {@code seq}. Off the server thread. */
    public static void set(UUID player, String difficulty, long seq) {
        if (seq < 0 || !DIFFICULTY.matcher(difficulty).matches()) return;
        Map<String, Long> next = LOADED.compute(player, (id, have) -> {
            Map<String, Long> numbers = new TreeMap<>(have != null ? have : read(id));
            numbers.put(difficulty, seq);
            return Map.copyOf(numbers);
        });
        write(player, next);
    }

    private static Path file(UUID player) {
        return dir.get().resolve(player + ".json");
    }

    private static String scope(UUID player) {
        return SealedJson.scope(STORE, player, "all");
    }

    private static Map<String, Long> read(UUID player) {
        try {
            Path file = file(player);
            if (!Files.isRegularFile(file)) return Map.of();
            return parse(Files.readString(file, StandardCharsets.UTF_8), scope(player));
        } catch (IOException | RuntimeException e) {
            LOGGER.info("[DungeonTrain] Vault numbers for {} don't read ({}); starting over", player, e.toString());
            return Map.of();
        }
    }

    /** The numbers in {@code text} when it carries our seal for {@code scope}; none otherwise. Throws on text that isn't JSON. */
    static Map<String, Long> parse(String text, String scope) {
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        SealedJson.Verdict verdict = SealedJson.verify(root, scope);
        if (verdict.unsealed() || !verdict.verified()) return Map.of();
        JsonElement seq = root.get("seq");
        if (seq == null || !seq.isJsonObject() || seq.getAsJsonObject().size() > MAX_VAULTS) return Map.of();
        Map<String, Long> out = new TreeMap<>();
        for (Map.Entry<String, JsonElement> e : seq.getAsJsonObject().entrySet()) {
            if (!DIFFICULTY.matcher(e.getKey()).matches()) continue;
            long n = e.getValue().getAsLong();
            if (n >= 0) out.put(e.getKey(), n);
        }
        return Map.copyOf(out);
    }

    /** The sealed file text for {@code numbers}. */
    static String text(Map<String, Long> numbers, String scope) {
        JsonObject seq = new JsonObject();
        new TreeMap<>(numbers).forEach(seq::addProperty);
        JsonObject root = new JsonObject();
        root.addProperty("v", SCHEMA);
        root.add("seq", seq);
        return SealedJson.seal(root, scope, false).toString();
    }

    private static void write(UUID player, Map<String, Long> numbers) {
        Path file = file(player);
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(tmp, text(numbers, scope(player)), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            // Only a number: without it the relay takes this computer for one it has not met.
            LOGGER.warn("[DungeonTrain] Couldn't keep the vault numbers for {}: {}", player, e.toString());
        }
    }

    /** Tests only: keep the files under {@code directory}, starting from no memory of any. */
    static void useDirectoryForTests(Path directory) {
        dir = () -> directory;
        LOADED.clear();
    }

    /** Tests only: back to the game directory. */
    static void resetForTests() {
        dir = () -> PlayerDataPaths.dir(DIR);
        LOADED.clear();
    }
}
