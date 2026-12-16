package games.brennan.dungeontrain.data.owner;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/** The small file helpers the owner marks and the copied-folder clearing share. */
final class OwnerFiles {

    private OwnerFiles() {}

    static void writeAtomically(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        replace(tmp, file);
    }

    static void replace(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** {@code dir/name}, or {@code dir/name.2}, {@code .3}… when taken, so nothing set aside is overwritten. */
    static Path free(Path dir, String name) throws IOException {
        Files.createDirectories(dir);
        Path out = dir.resolve(name);
        for (int i = 2; Files.exists(out); i++) out = dir.resolve(name + "." + i);
        return out;
    }

    /** Moves {@code file} (or folder) into {@code dir}; nothing to do when it isn't there. */
    static void setAside(Path file, Path dir) throws IOException {
        if (Files.exists(file)) Files.move(file, free(dir, file.getFileName().toString()));
    }

    /** The object in {@code file}, or null when it is missing or damaged (its owner reads that as empty). */
    @Nullable
    static JsonObject json(Path file) throws IOException {
        if (!Files.isRegularFile(file)) return null;
        try {
            return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    static Set<String> strings(@Nullable JsonElement el) {
        Set<String> out = new LinkedHashSet<>();
        if (el == null || !el.isJsonArray()) return out;
        for (JsonElement e : el.getAsJsonArray()) {
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) out.add(e.getAsString());
        }
        return out;
    }

    static JsonArray array(Collection<String> values) {
        JsonArray out = new JsonArray();
        values.forEach(out::add);
        return out;
    }
}
