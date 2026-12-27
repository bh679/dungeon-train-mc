package games.brennan.dungeontrain.archivebot.archive;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import games.brennan.dungeontrain.loot.VaultFindEvent;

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
    /** Prefix of the board listing every find of one item; the rest is that item's name key. */
    public static final String ITEM_PREFIX = "firsts_item:";
    /** Prefix of the board telling what happened to the number 1 of one item; the rest is as for {@link #ITEM_PREFIX}. */
    public static final String HISTORY_PREFIX = "firsts_history:";

    private static final String K = "gui.dungeontrain.archive.firsts.";

    private WorldFirsts() {}

    /** One line of the relay's advancement record book. */
    public record First(String id, String uuid, String name, long ts) {}

    /** An advancement that can be a first: {@code title} is its translation key, or its plain text. */
    public record Adv(String id, String title, boolean hidden) {}

    /**
     * A number 1 vault find: who pulled it, and who has it. {@code place} is where it is; not with a player,
     * {@code heldBy} is whose echo has it, who sold it, who left it drifting, or who ended it.
     */
    public record ItemFirst(String itemId, String foundUuid, String foundBy, String heldUuid, String heldBy, ItemPlace place) {

        public ItemFirst(String itemId, String foundUuid, String foundBy, String heldUuid, String heldBy) {
            this(itemId, foundUuid, foundBy, heldUuid, heldBy, ItemPlace.PLAYER);
        }
    }

    /** One line of an item's history: what happened ({@link VaultFindEvent}), to or by whom, and when. */
    public record ItemStep(VaultFindEvent kind, String uuid, String name, long ts) {}

    /** One numbered find of an item: who pulled it, from which kind of vault, and when. */
    public record ItemFind(int serial, String uuid, String name, String vault, long ts) {}

    public static boolean isFirstsBoard(String boardId) {
        return PLAYERS.equals(boardId) || ADVANCEMENTS.equals(boardId) || ITEMS.equals(boardId)
            || isItemBoard(boardId) || isHistoryBoard(boardId);
    }

    public static boolean isItemBoard(String boardId) {
        return !after(ITEM_PREFIX, boardId).isEmpty();
    }

    public static boolean isHistoryBoard(String boardId) {
        return !after(HISTORY_PREFIX, boardId).isEmpty();
    }

    /** The item name key {@code boardId} carries after {@code prefix}, or "" when it is no such board. */
    private static String after(String prefix, String boardId) {
        return boardId != null && boardId.startsWith(prefix) ? boardId.substring(prefix.length()) : "";
    }

    /** The name key of the one item {@code boardId} is about, or "" for any other board. */
    public static String itemKey(String boardId) {
        return after(ITEM_PREFIX, boardId) + after(HISTORY_PREFIX, boardId);
    }

    /** {@code a1b2...}: dashes stripped, lower-cased, as the relay stores some uuids dashed and some not. */
    public static String normUuid(String uuid) {
        return uuid == null ? "" : uuid.replace("-", "").toLowerCase(Locale.ROOT);
    }

    // ---- reading the relay ----------------------------------------------------------------------

    /** {@code {ok:true, firsts:[{id, uuid, name, ts}]}}; empty when the answer is not that. */
    public static Optional<List<First>> parseFirsts(String body) {
        return rows(body, "firsts").map(arr -> {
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

    /** {@code {ok:true, firsts:[{itemId, foundUuid, foundBy, heldUuid, heldBy, state?}]}}; empty when the answer is not that. */
    public static Optional<List<ItemFirst>> parseItems(String body) {
        return rows(body, "firsts").map(arr -> {
            List<ItemFirst> out = new ArrayList<>(arr.size());
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                String id = text(o, "itemId");
                if (id.isEmpty()) continue;
                out.add(new ItemFirst(id, normUuid(text(o, "foundUuid")), text(o, "foundBy"),
                    normUuid(text(o, "heldUuid")), text(o, "heldBy"),
                    ItemPlace.of(text(o, "state"))));
            }
            return List.copyOf(out);
        });
    }

    /** {@code {ok:true, finds:[{serial, uuid, name, vault, ts}]}}, number 1 first; empty when the answer is not that. */
    public static Optional<List<ItemFind>> parseFinds(String body) {
        return rows(body, "finds").map(arr -> {
            List<ItemFind> out = new ArrayList<>(arr.size());
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                int serial = (int) Math.min(Integer.MAX_VALUE, number(o, "serial"));
                if (serial < 1) continue;
                out.add(new ItemFind(serial, normUuid(text(o, "uuid")), text(o, "name"), text(o, "vault"), number(o, "ts")));
            }
            out.sort(Comparator.comparingInt(ItemFind::serial));
            return List.copyOf(out);
        });
    }

    /** {@code {ok:true, history:[{kind, uuid, name, ts}]}}, newest first; empty when the answer is not that. */
    public static Optional<List<ItemStep>> parseHistory(String body) {
        return rows(body, "history").map(arr -> {
            List<ItemStep> out = new ArrayList<>(arr.size());
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                if (text(o, "kind").isEmpty()) continue;
                out.add(new ItemStep(VaultFindEvent.of(text(o, "kind")), normUuid(text(o, "uuid")), text(o, "name"), number(o, "ts")));
            }
            return List.copyOf(out);
        });
    }

    private static Optional<JsonArray> rows(String body, String key) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return Optional.empty();
            JsonObject o = root.getAsJsonObject();
            if (!o.has("ok") || !o.get("ok").isJsonPrimitive() || !o.get("ok").getAsBoolean()) return Optional.empty();
            return o.has(key) && o.get(key).isJsonArray() ? Optional.of(o.getAsJsonArray(key)) : Optional.empty();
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
     * Every rare item: the found ones oldest first, then one nameless row for each of {@code rare} nobody
     * has found, which the screen draws as "????" (its name never leaves the server). A found row's name
     * is the item ({@code label} of its id), its score the finder, its place an {@link ItemPlace}
     * code, its extra the player there, "" where the screen names nobody. {@code yourRank}
     * is how many the reader holds, {@code count} how many are found, {@code total} how many there are.
     */
    public static ArchiveState.Board items(List<ItemFirst> items, List<String> rare, Function<String, String> label,
                                           String viewer, int limit) {
        List<ArchiveState.Row> rows = new ArrayList<>(items.size());
        Set<String> found = new java.util.HashSet<>();
        int yours = 0;
        for (ItemFirst i : items) {
            if (!found.add(i.itemId())) continue;
            boolean you = i.place() == ItemPlace.PLAYER && !viewer.isEmpty() && i.heldUuid().equals(viewer);
            if (you) yours++;
            rows.add(new ArchiveState.Row(i.place().code(), label.apply(i.itemId()), i.foundBy(), you,
                i.place().named() ? i.heldBy() : ""));
        }
        int known = rows.size();
        for (String id : rare) {
            if (found.add(id)) rows.add(new ArchiveState.Row(0, "", "", false, ""));
        }
        return new ArchiveState.Board(ITEMS, K + "items", "", cut(rows, limit), yours, "", known, rows.size());
    }

    /**
     * Every find of one item, number 1 first: a row's place is its number, its name the finder, its score
     * the kind of vault, its extra the time in epoch milliseconds. {@code labelKey} is the item's name.
     */
    public static ArchiveState.Board itemFinds(String boardId, String labelKey, List<ItemFind> finds, String viewer, int limit) {
        List<ArchiveState.Row> rows = new ArrayList<>(finds.size());
        int yours = 0;
        for (ItemFind f : finds) {
            boolean you = !viewer.isEmpty() && f.uuid().equals(viewer);
            if (you) yours++;
            rows.add(new ArchiveState.Row(f.serial(), f.name(), f.vault(), you, Long.toString(f.ts())));
        }
        return new ArchiveState.Board(boardId, labelKey, K + "item_list", cut(rows, limit), yours, "", finds.size(), finds.size());
    }

    /**
     * What happened to the number 1 of one item, newest first: a row's name is the player, its score the
     * {@link VaultFindEvent}, its extra the time in epoch milliseconds. {@code labelKey} is the item's name.
     */
    public static ArchiveState.Board itemHistory(String boardId, String labelKey, List<ItemStep> steps, String viewer, int limit) {
        List<ArchiveState.Row> rows = new ArrayList<>(steps.size());
        for (ItemStep s : steps) {
            rows.add(new ArchiveState.Row(0, s.name(), s.kind().wire(), !viewer.isEmpty() && s.uuid().equals(viewer), Long.toString(s.ts())));
        }
        return new ArchiveState.Board(boardId, labelKey, K + "number_one", cut(rows, limit), 0, "", steps.size(), steps.size());
    }

    private static List<ArchiveState.Row> cut(List<ArchiveState.Row> rows, int limit) {
        return List.copyOf(rows.subList(0, Math.min(Math.max(0, limit), rows.size())));
    }
}
