package games.brennan.dungeontrain.data.owner;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.nap.NapRestore;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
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
 *
 * <p>{@code guests} are the players who joined a world here. Their deaths belong in this folder, but knowing a guest
 * never makes the folder theirs. Null in a mark from before guests were noted.</p>
 */
public record OwnerMark(Set<String> computers, Set<String> players, @Nullable Set<String> guests) {

    /** Most computers and players kept, oldest dropped first. */
    static final int MAX = 16;
    static final int MAX_GUESTS = 1000;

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
        computers = capped(computers, MAX);
        players = capped(players, MAX);
        guests = guests == null ? null : capped(guests, MAX_GUESTS);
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
        return new OwnerMark(computer == null ? Set.of() : Set.of(computer), Set.of(scramble(player)), Set.of());
    }

    /** This mark with this player and computer added. */
    OwnerMark with(@Nullable String computer, UUID player) {
        OwnerMark added = of(computer, player);
        return new OwnerMark(union(computers, added.computers), union(players, added.players), guests);
    }

    /** Whether {@code player} has played in this folder, as its owner or a guest. */
    public boolean hasPlayed(UUID player) {
        String id = scramble(player);
        return players.contains(id) || (guests != null && guests.contains(id));
    }

    /** This mark with {@code joined} noted as guests; players it already knows are left out. */
    public OwnerMark withGuests(Collection<UUID> joined) {
        Set<String> all = new LinkedHashSet<>(guests == null ? Set.of() : guests);
        joined.stream().filter(p -> !hasPlayed(p)).map(OwnerMark::scramble).forEach(all::add);
        return new OwnerMark(computers, players, all);
    }

    /** The mark in {@code file}, or null when there is none or it is damaged. */
    @Nullable
    public static OwnerMark read(Path file) {
        if (!Files.isRegularFile(file)) return null;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            OwnerMark mark = new OwnerMark(OwnerFiles.strings(o.get("computers")), OwnerFiles.strings(o.get("players")),
                o.has("guests") ? OwnerFiles.strings(o.get("guests")) : null);
            return mark.computers.isEmpty() && mark.players.isEmpty() ? null : mark;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public void write(Path file) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("about", "Who uses this folder, so a shared copy of it is noticed.");
        o.add("computers", OwnerFiles.array(computers));
        o.add("players", OwnerFiles.array(players));
        if (guests != null) o.add("guests", OwnerFiles.array(guests));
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

    private static Set<String> capped(Set<String> in, int max) {
        Set<String> out = new LinkedHashSet<>();
        in.stream().skip(Math.max(0, in.size() - max)).forEach(out::add);
        return Collections.unmodifiableSet(out);
    }
}
