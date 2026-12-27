package games.brennan.dungeontrain.chest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CollectionTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * The note {@link ChestFileRecord} keeps beside an Ender Chest file, and the fingerprints in it. Signed with a
 * key of its own in the same folder, not {@code InstallKey}: every install on the computer shares that folder.
 * It stops a hand edit, not someone who reads this code.
 */
final class ChestSeal {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String SUFFIX = ".dtnote";
    static final String KEY_FILE = ".dtnote-key";
    private static final String ALGORITHM = "HmacSHA256";
    private static final int KEY_BYTES = 32;

    private ChestSeal() {}

    // ---- fingerprints ------------------------------------------------------------------------------

    /** The same for the same data, whatever order a compound's keys come in. */
    static String fingerprint(Tag tag) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (DataOutputStream out = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest))) {
                feed(tag, out);
            }
            return HexFormat.of().formatHex(digest.digest(), 0, 16);
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void feed(Tag tag, DataOutputStream out) throws IOException {
        // An empty list loses its element type on the way through a file.
        out.writeByte(tag.getId());
        if (tag instanceof CompoundTag compound) {
            out.writeInt(compound.size());
            for (String key : new TreeSet<>(compound.getAllKeys())) {
                out.writeUTF(key);
                feed(compound.get(key), out);
            }
        } else if (tag instanceof ListTag list) {
            out.writeInt(list.size());
            for (Tag entry : (CollectionTag<Tag>) (CollectionTag<?>) list) feed(entry, out);
        } else {
            tag.write(out);
        }
    }

    // ---- the note ----------------------------------------------------------------------------------

    static Path beside(Path chestFile) {
        return chestFile.resolveSibling(chestFile.getFileName() + SUFFIX);
    }

    /** The fingerprints per slot noted for {@code chestFile}; empty when there is no note, or not one of ours. */
    static Optional<Map<String, Set<String>>> read(Path chestFile) {
        Path note = beside(chestFile);
        if (!Files.isRegularFile(note)) return Optional.empty();
        try {
            JsonObject o = JsonParser.parseString(Files.readString(note)).getAsJsonObject();
            String data = o.get("data").getAsString();
            byte[] seal = HexFormat.of().parseHex(o.get("seal").getAsString());
            if (!MessageDigest.isEqual(seal, mac(chestFile, data))) {
                LOGGER.info("[DungeonTrain] {} doesn't carry our seal; starting it over", note.getFileName());
                return Optional.empty();
            }
            Map<String, Set<String>> out = new HashMap<>();
            for (Map.Entry<String, JsonElement> e : JsonParser.parseString(data).getAsJsonObject().entrySet()) {
                Set<String> prints = new HashSet<>();
                for (JsonElement print : e.getValue().getAsJsonArray()) prints.add(print.getAsString());
                out.put(e.getKey(), Set.copyOf(prints));
            }
            return Optional.of(Map.copyOf(out));
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            LOGGER.info("[DungeonTrain] {} doesn't read ({}); starting it over", note.getFileName(), e.toString());
            return Optional.empty();
        }
    }

    static boolean write(Path chestFile, Map<String, Set<String>> prints) {
        JsonObject slots = new JsonObject();
        new TreeMap<>(prints).forEach((slot, set) -> {
            JsonArray a = new JsonArray();
            new TreeSet<>(set).forEach(a::add);
            slots.add(slot, a);
        });
        Path note = beside(chestFile);
        Path tmp = note.resolveSibling(note.getFileName() + ".tmp");
        try {
            Files.createDirectories(note.getParent());
            JsonObject o = new JsonObject();
            o.addProperty("data", slots.toString());
            o.addProperty("seal", HexFormat.of().formatHex(mac(chestFile, slots.toString())));
            Files.writeString(tmp, o.toString());
            Files.move(tmp, note, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | GeneralSecurityException e) {
            LOGGER.warn("[DungeonTrain] Couldn't write {}: {}", note.getFileName(), e.toString());
            return false;
        }
    }

    static void delete(Path chestFile) {
        try {
            Files.deleteIfExists(beside(chestFile));
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't delete {}: {}", beside(chestFile).getFileName(), e.toString());
        }
    }

    static void deleteAll(Path store) {
        if (!Files.isDirectory(store)) return;
        List<Path> notes;
        try (Stream<Path> files = Files.list(store)) {
            notes = files.filter(p -> p.getFileName().toString().endsWith(SUFFIX)).toList();
            for (Path note : notes) Files.deleteIfExists(note);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't start the Ender Chest notes in {} over: {}", store, e.toString());
        }
    }

    /** Over the player's file name too, so one player's note says nothing for another's. */
    private static byte[] mac(Path chestFile, String data) throws IOException, GeneralSecurityException {
        Mac mac = Mac.getInstance(ALGORITHM);
        mac.init(new SecretKeySpec(key(chestFile.resolveSibling(KEY_FILE)), ALGORITHM));
        mac.update((chestFile.getFileName() + "\n").getBytes(StandardCharsets.UTF_8));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] key(Path file) throws IOException {
        if (Files.isRegularFile(file)) {
            byte[] key = Files.readAllBytes(file);
            if (key.length == KEY_BYTES) return key;
            Files.delete(file);
        }
        byte[] fresh = new byte[KEY_BYTES];
        new SecureRandom().nextBytes(fresh);
        try {
            Files.write(file, fresh, StandardOpenOption.CREATE_NEW);
            return fresh;
        } catch (FileAlreadyExistsException e) {
            return Files.readAllBytes(file);
        }
    }
}
