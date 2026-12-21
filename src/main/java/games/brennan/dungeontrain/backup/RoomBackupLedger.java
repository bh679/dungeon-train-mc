package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Which tribute room files the relay already has, by their contents, so a join sends only what is new; and a
 * random id of this game folder, so the same player's rooms in two folders are kept apart there. Losing the
 * file costs one more upload of each room, nothing else.
 *
 * <p>Remembered per relay: a room given to a test relay is not one the live relay has. Thread-safe.</p>
 */
final class RoomBackupLedger {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String FILE = "room-backups.json";

    private final Supplier<Path> file;
    private String place;
    private Map<String, String> sent;

    RoomBackupLedger(Supplier<Path> file) {
        this.file = file;
    }

    /** This game folder's id: random, says nothing about the computer. */
    synchronized String place() {
        load();
        return place;
    }

    /** Whether {@code relay} took room {@code fileName} with exactly these contents. */
    synchronized boolean has(String relay, String fileName, String sha) {
        load();
        return sha.equals(sent.get(entry(relay, fileName)));
    }

    synchronized void taken(String relay, String fileName, String sha) {
        load();
        if (sha.equals(sent.put(entry(relay, fileName), sha))) return;
        write();
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** The relay's address is only fingerprinted: it carries the key games reach it with. */
    private static String entry(String relay, String fileName) {
        return sha256(relay.getBytes(StandardCharsets.UTF_8)).substring(0, 8) + "/" + fileName;
    }

    private void load() {
        if (sent != null) return;
        sent = new TreeMap<>();
        Path path = file.get();
        try {
            if (Files.isRegularFile(path)) {
                JsonObject o = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
                place = UUID.fromString(o.get("place").getAsString()).toString();
                o.getAsJsonObject("sent").entrySet().forEach(e -> sent.put(e.getKey(), e.getValue().getAsString()));
                return;
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] {} doesn't read, starting it again: {}", path, e.toString());
            sent.clear();
        }
        if (place == null) place = UUID.randomUUID().toString();
        write();
    }

    private void write() {
        JsonObject o = new JsonObject();
        o.addProperty("place", place);
        JsonObject s = new JsonObject();
        sent.forEach(s::addProperty);
        o.add("sent", s);
        Path path = file.get();
        try {
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, o.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] {} not written: {}", path, e.toString());
        }
    }
}
