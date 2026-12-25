package games.brennan.dungeontrain.archivebot.archive;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * The three world firsts boards of the Leaderboards program, built from the relay's record books: who
 * holds the most firsts, who earned each advancement first, and who found and who holds each number 1
 * vault find. Pure, so the rules are unit-tested without a server; {@link WorldFirstsBoards} feeds it.
 *
 * <p>A hidden advancement the reader has not earned is sent with an empty name, which the screen draws
 * as "???": its real title never leaves the server.</p>
 */
public final class WorldFirsts {

    public static final String PLAYERS = "firsts_players";
    public static final String ADVANCEMENTS = "firsts_advancements";
    public static final String ITEMS = "firsts_items";

    private static final String K = "gui.dungeontrain.archive.firsts.";

    private WorldFirsts() {}

    /** One line of the relay's advancement record book. */
    public record First(String id, String uuid, String name, long ts) {}

    /** An advancement that can be a first: {@code title} is its translation key, or its plain text. */
    public record Adv(String id, String title, boolean hidden) {}

    /** A number 1 vault find: who pulled it, and the last player seen carrying it. */
    public record ItemFirst(String itemId, String foundUuid, String foundBy, String heldUuid, String heldBy) {}

    public static boolean isFirstsBoard(String boardId) {
        return PLAYERS.equals(boardId) || ADVANCEMENTS.equals(boardId) || ITEMS.equals(boardId);
    }

    /** {@code a1b2...}: dashes stripped, lower-cased, as the relay stores some uuids dashed and some not. */
    public static String normUuid(String uuid) {
        return uuid == null ? "" : uuid.replace("-", "").toLowerCase(Locale.ROOT);
    }

    // ---- reading the relay ----------------------------------------------------------------------

    /** {@code {ok:true, firsts:[{id, uuid, name, ts}]}}; empty when the answer is not that. */
    public static Optional<List<First>> parseFirsts(String body) {
        return rows(body).map(arr -> {
            List<First> out = new ArrayList<>(arr.size());
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                String id = text(o, "id");
                if (id.isEmpty()) continue;
                out.add(new First(id, normUuid(text(o, "uuid")), text(o, "name"), number(o, "ts")));
            }
            return List.copyOf(out);
        });
    }

    /** {@code {ok:true, firsts:[{itemId, foundUuid, foundBy, heldUuid, heldBy}]}}; empty when the answer is not that. */
    public static Optional<List<ItemFirst>> parseItems(String body) {
        return rows(body).map(arr -> {
            List<ItemFirst> out = new ArrayList<>(arr.size());
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                String id = text(o, "itemId");
                if (id.isEmpty()) continue;
                out.add(new ItemFirst(id, normUuid(text(o, "foundUuid")), text(o, "foundBy"),
                    normUuid(text(o, "heldUuid")), text(o, "heldBy")));
            }
            return List.copyOf(out);
        });
    }

    private static Optional<JsonArray> rows(String body) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return Optional.empty();
            JsonObject o = root.getAsJsonObject();
            if (!o.has("ok") || !o.get("ok").isJsonPrimitive() || !o.get("ok").getAsBoolean()) return Optional.empty();
            return o.has("firsts") && o.get("firsts").isJsonArray() ? Optional.of(o.getAsJsonArray("firsts")) : Optional.empty();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static String text(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static long number(JsonObject o, String key) {
        JsonElement e = o.get(key);
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsLong() : 0L;
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    // ---- the boards -----------------------------------------------------------------------------

    /** The firsts that still stand for an advancement in {@code all}, by advancement id. */
    static Map<String, First> held(List<Adv> all, List<First> firsts) {
        Map<String, First> byId = new HashMap<>();
        for (First f : firsts) byId.putIfAbsent(f.id(), f);
        Map<String, First> out = new LinkedHashMap<>();
        for (Adv a : all) {
            First f = byId.get(a.id());
            if (f != null) out.put(a.id(), f);
        }
        return out;
    }

    static int unclaimed(List<Adv> all, List<First> firsts) {
        return all.size() - held(all, firsts).size();
    }

    /** Players by how many firsts they hold, most first; equal counts share a place. */
    public static ArchiveState.Board players(List<Adv> all, List<First> firsts, String viewer, int limit) {
        record Tally(String uuid, String name, int count, long latest) {}
        Map<String, Tally> tallies = new LinkedHashMap<>();
        for (First f : held(all, firsts).values()) {
            if (f.uuid().isEmpty()) continue;
            Tally t = tallies.get(f.uuid());
            boolean takeName = !f.name().isBlank() && (t == null || t.name().isBlank() || f.ts() >= t.latest());
            String name = takeName ? f.name() : t == null ? "" : t.name();
            tallies.put(f.uuid(), new Tally(f.uuid(), name, (t == null ? 0 : t.count()) + 1,
                t == null ? f.ts() : Math.max(t.latest(), f.ts())));
        }
        List<Tally> order = tallies.values().stream().filter(t -> !t.name().isBlank())
            .sorted(Comparator.comparingInt(Tally::count).reversed().thenComparing(Tally::name, String.CASE_INSENSITIVE_ORDER))
            .toList();
        List<ArchiveState.Row> rows = new ArrayList<>(order.size());
        int place = 0;
        int yourRank = 0;
        String yourScore = "";
        for (int i = 0; i < order.size(); i++) {
            Tally t = order.get(i);
            if (i == 0 || t.count() != order.get(i - 1).count()) place = i + 1;
            boolean you = t.uuid().equals(viewer);
            if (you) {
                yourRank = place;
                yourScore = Integer.toString(t.count());
            }
            rows.add(new ArchiveState.Row(place, t.name(), Integer.toString(t.count()), you));
        }
        return new ArchiveState.Board(PLAYERS, K + "players", "", cut(rows, limit), yourRank, yourScore,
            unclaimed(all, firsts), all.size());
    }

    /**
     * Every advancement with who earned it first: claimed ones newest first, then the unclaimed. A row's
     * name is the title (empty when masked), its score the earner (empty for nobody yet), its extra the
     * time of the earn in epoch milliseconds. {@code yourRank} is how many the reader holds.
     */
    public static ArchiveState.Board advancements(List<Adv> all, List<First> firsts, Set<String> earned,
                                                  String viewer, int limit) {
        Map<String, First> held = held(all, firsts);
        Function<Adv, String> title = a -> a.hidden() && !earned.contains(a.id()) ? "" : a.title();
        List<ArchiveState.Row> rows = new ArrayList<>(all.size());
        int yours = 0;
        List<Adv> claimed = all.stream().filter(a -> held.containsKey(a.id()))
            .sorted(Comparator.comparingLong((Adv a) -> held.get(a.id()).ts()).reversed().thenComparing(Adv::id)).toList();
        for (Adv a : claimed) {
            First f = held.get(a.id());
            boolean you = !viewer.isEmpty() && f.uuid().equals(viewer);
            if (you) yours++;
            rows.add(new ArchiveState.Row(0, title.apply(a), f.name(), you, Long.toString(f.ts())));
        }
        all.stream().filter(a -> !held.containsKey(a.id())).sorted(Comparator.comparing(Adv::id))
            .forEach(a -> rows.add(new ArchiveState.Row(0, title.apply(a), "", false, "")));
        return new ArchiveState.Board(ADVANCEMENTS, K + "advancements", "", cut(rows, limit), yours, "",
            all.size() - held.size(), all.size());
    }

    /**
     * Every number 1 vault find, oldest first: a row's name is the item ({@code label} of its id), its
     * score the finder, its extra the holder. {@code yourRank} is how many the reader holds.
     */
    public static ArchiveState.Board items(List<ItemFirst> items, Function<String, String> label, String viewer, int limit) {
        List<ArchiveState.Row> rows = new ArrayList<>(items.size());
        int yours = 0;
        for (ItemFirst i : items) {
            boolean you = !viewer.isEmpty() && i.heldUuid().equals(viewer);
            if (you) yours++;
            rows.add(new ArchiveState.Row(0, label.apply(i.itemId()), i.foundBy(), you, i.heldBy()));
        }
        return new ArchiveState.Board(ITEMS, K + "items", "", cut(rows, limit), yours, "", items.size(), items.size());
    }

    private static List<ArchiveState.Row> cut(List<ArchiveState.Row> rows, int limit) {
        return List.copyOf(rows.subList(0, Math.min(Math.max(0, limit), rows.size())));
    }
}
