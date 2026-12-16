package games.brennan.dungeontrain.data.owner;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.nap.NapRestore;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Whose folder this is: the computers and players that have used it, in a small file that travels with it.
 *
 * <p>A modpack made from a played game carries that player's files. The mark says so: a folder whose mark knows
 * neither this player nor this computer ({@link ComputerMark}) is somebody else's copy. Players are stored
 * scrambled, as the mark ends up in shared packs.</p>
 */
public record OwnerMark(Set<String> computers, Set<String> players) {

    /** Most of each kept, oldest dropped first. */
    static final int MAX = 16;

    /** Whose a folder is, as its mark tells it. */
    public enum Verdict {
        /** The mark knows this player or this computer. */
        OWN,
        /** The mark knows neither. */
        FOREIGN,
        /** No mark, or one that can't be read. */
        UNMARKED
    }

    public OwnerMark {
        computers = capped(computers);
        players = capped(players);
    }

    /** {@code computer} is null when this computer has no id of its own ({@link ComputerMark}). */
    static Verdict judge(@Nullable OwnerMark mark, @Nullable String computer, UUID player) {
        if (mark == null) return Verdict.UNMARKED;
        boolean known = mark.players.contains(scramble(player))
            || (computer != null && mark.computers.contains(computer));
        return known ? Verdict.OWN : Verdict.FOREIGN;
    }

    /** A new mark for this player on this computer. */
    static OwnerMark of(@Nullable String computer, UUID player) {
        return new OwnerMark(computer == null ? Set.of() : Set.of(computer), Set.of(scramble(player)));
    }

    /** This mark with this player and computer added. */
    OwnerMark with(@Nullable String computer, UUID player) {
        OwnerMark added = of(computer, player);
        return new OwnerMark(union(computers, added.computers), union(players, added.players));
    }

    /** The mark in {@code file}, or null when there is none or it is damaged. */
    @Nullable
    static OwnerMark read(Path file) {
        if (!Files.isRegularFile(file)) return null;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            OwnerMark mark = new OwnerMark(OwnerFiles.strings(o.get("computers")), OwnerFiles.strings(o.get("players")));
            return mark.computers.isEmpty() && mark.players.isEmpty() ? null : mark;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    void write(Path file) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("about", "Who uses this folder, so a shared copy of it is noticed.");
        o.add("computers", OwnerFiles.array(computers));
        o.add("players", OwnerFiles.array(players));
        OwnerFiles.writeAtomically(file, o.toString());
    }

    static String scramble(UUID player) {
        return NapRestore.sha256(("dungeontrain-owner:" + player).getBytes(StandardCharsets.UTF_8));
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> out = new LinkedHashSet<>(a);
        out.addAll(b);
        return out;
    }

    private static Set<String> capped(Set<String> in) {
        Set<String> out = new LinkedHashSet<>();
        in.stream().skip(Math.max(0, in.size() - MAX)).forEach(out::add);
        return Collections.unmodifiableSet(out);
    }
}
