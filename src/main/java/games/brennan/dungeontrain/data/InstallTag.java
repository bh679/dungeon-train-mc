package games.brennan.dungeontrain.data;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * A public name for this install: 32 random hex characters, made the first time it is asked for and kept
 * at {@code <gameDir>/dungeontrain/.install-tag}. The relay uses it to know which of a player's computers
 * holds a saved run ({@code nap-follow.js}).
 *
 * <p>Its own file, not a hash of {@link InstallKey}: asking for a name at the title screen must never make
 * an install key, because the stores read "this install has sealed before" from that key existing. Nothing
 * secret is in it. Beside the key on purpose, so a restored archive or a copied folder brings both.</p>
 */
public final class InstallTag {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String FILE_NAME = ".install-tag";
    private static final Pattern SHAPE = Pattern.compile("[0-9a-f]{32}");
    private static final int TAG_BYTES = 16;

    private static volatile Supplier<Path> resolver = () -> PlayerDataPaths.root().resolve(FILE_NAME);
    private static volatile String tag;

    private InstallTag() {}

    /**
     * This install's tag, or empty when it can't be kept on disk: a tag that changed every session would
     * make each launch look like a new computer. Never throws.
     */
    public static synchronized Optional<String> get() {
        if (tag != null) return Optional.of(tag);
        try {
            Path path = resolver.get();
            String read = read(path);
            if (read == null) read = create(path);
            tag = read;
            return Optional.ofNullable(read);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] InstallTag: unavailable: {}", e.toString());
            return Optional.empty();
        }
    }

    private static String read(Path path) {
        if (!Files.isRegularFile(path)) return null;
        try {
            String s = Files.readString(path, StandardCharsets.US_ASCII).trim();
            if (SHAPE.matcher(s).matches()) return s;
            LOGGER.warn("[DungeonTrain] InstallTag: {} is not a tag; making a new one", path);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] InstallTag: couldn't read {}: {}", path, e.toString());
        }
        return null;
    }

    /** A new tag, only once it is on disk and reads back. */
    private static String create(Path path) {
        byte[] fresh = new byte[TAG_BYTES];
        new SecureRandom().nextBytes(fresh);
        String made = HexFormat.of().formatHex(fresh);
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, made, StandardCharsets.US_ASCII);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] InstallTag: couldn't write {}: {}", path, e.toString());
            return null;
        }
        return made.equals(read(path)) ? made : null;
    }

    /** Tests only: keep the tag under {@code dir}, starting from no memory of one. */
    public static synchronized void useDirectoryForTests(Path dir) {
        resolver = () -> dir.resolve(FILE_NAME);
        tag = null;
    }

    /** Tests only: back to the game directory. */
    public static synchronized void resetForTests() {
        resolver = () -> PlayerDataPaths.root().resolve(FILE_NAME);
        tag = null;
    }
}
