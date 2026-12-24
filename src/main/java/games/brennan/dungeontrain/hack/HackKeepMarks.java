package games.brennan.dungeontrain.hack;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Brennan's "keep" verdicts a player was told about, until the item turns up. A verdict marks the item
 * {@link HackVerified} wherever it is the moment it arrives, but the item may sit in a placed chest or shulker box
 * then; so each verdict is remembered on the player (under {@link Player#PERSISTED_NBT_TAG}, surviving death) and
 * checked once a second against their inventory, cursor, ender chest and the menu they have open, until it has
 * marked something. The mark then travels with the item.
 *
 * <p>Those remembered keeps live in one world's save. The relay also sends every keep standing for the player on
 * each ask ({@code keeps} of {@code /hacks/outcomes}), held here in memory like {@link HackRemovals}' orders and
 * checked the same way, so a kept item that turns up in another world (a new run, a restore) is marked too.</p>
 */
public final class HackKeepMarks {

    static final String KEEPS_TAG = "dungeontrain_hack_keeps";
    static final int MAX_KEEPS = 32;
    private static final String FP = "fp";
    private static final String INCIDENT = "incident";

    /** One remembered keep verdict. */
    public record Keep(String fingerprint, long incidentId) {}

    /** The item's hacked id. The 40-hex fallback of an item the game never flagged is never a standing keep. */
    private static final Pattern HACKED_ID = Pattern.compile("[0-9a-f]{32}");

    private record Standing(Map<String, Long> byFingerprint, long until) {}

    private static final Map<UUID, Standing> STANDING = new ConcurrentHashMap<>();

    /** Item keys already worked out for a player whose keeps need every item hashed ({@link Wanted#plain}). */
    private static final Map<UUID, HackKeyMemo> MEMOS = new ConcurrentHashMap<>();

    private HackKeepMarks() {}

    /**
     * Replace {@code player}'s standing keeps with the relay's newest answer. They lapse at {@code until} (epoch ms)
     * unless renewed, so a verdict changed while the relay can't be reached stops being acted on.
     */
    public static void setStanding(UUID player, List<Keep> keeps, long until) {
        Map<String, Long> map = new HashMap<>();
        for (Keep k : keeps) {
            if (k != null && HACKED_ID.matcher(k.fingerprint()).matches()) map.putIfAbsent(k.fingerprint(), k.incidentId());
        }
        if (map.isEmpty()) STANDING.remove(player);
        else STANDING.put(player, new Standing(Map.copyOf(map), until));
    }

    /** The player has left: their standing keeps and remembered item keys go. */
    public static void forgetStanding(UUID player) {
        STANDING.remove(player);
        MEMOS.remove(player);
    }

    /** {@code player}'s standing keeps, fingerprint to incident; empty once lapsed. */
    static Map<String, Long> standing(UUID player, long now) {
        Standing s = STANDING.get(player);
        return s == null || now >= s.until() ? Map.of() : s.byFingerprint();
    }

    /** The {@code keeps} of a {@code /hacks/outcomes} answer. A malformed entry never hides the others. */
    public static List<Keep> parse(String body) {
        List<Keep> out = new ArrayList<>();
        if (body == null || body.isBlank()) return out;
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return out;
        JsonElement arr = root.getAsJsonObject().get("keeps");
        if (arr == null || !arr.isJsonArray()) return out;
        for (JsonElement el : (JsonArray) arr) {
            try {
                JsonObject o = el.getAsJsonObject();
                long incident = o.get("incidentId").getAsLong();
                String fp = o.get("fingerprint").getAsString();
                if (incident > 0 && HACKED_ID.matcher(fp).matches()) out.add(new Keep(fp, incident));
            } catch (RuntimeException ignored) {
                // skip it
            }
        }
        return out;
    }

    /** Remember {@code keep} for {@code player}, unless its fingerprint is empty. */
    public static void remember(ServerPlayer player, Keep keep) {
        add(persisted(player), keep);
    }

    /** Drop a remembered keep: Brennan has since decided otherwise. */
    public static void forget(ServerPlayer player, String fingerprint) {
        if (hasPending(player)) remove(persisted(player), fingerprint);
    }

    /** Whether {@code player} has a keep still waiting for its item. */
    public static boolean hasPending(ServerPlayer player) {
        CompoundTag root = player.getPersistentData();
        return root.contains(Player.PERSISTED_NBT_TAG)
            && !root.getCompound(Player.PERSISTED_NBT_TAG).getList(KEEPS_TAG, Tag.TAG_COMPOUND).isEmpty();
    }

    /**
     * The keeps to look for, item key to incident. {@code plain}: one of them names an item the game never flagged
     * (a report from its prompt), so every ordinary item has to be hashed to know it. Otherwise only items with a
     * hacked id can match, and the rest cost nothing. {@code memo}: where a plain search remembers the keys it has
     * worked out, or null to work each one out every time.
     */
    record Wanted(Map<String, Long> incidents, boolean plain, HackKeyMemo memo) {

        /** Standing and remembered keeps together; the relay's standing one wins when both name an item. */
        static Wanted of(Map<String, Long> standing, List<Keep> remembered) {
            Map<String, Long> all = new HashMap<>(standing);
            for (Keep k : remembered) {
                if (!k.fingerprint().isEmpty()) all.putIfAbsent(k.fingerprint(), k.incidentId());
            }
            boolean plain = all.keySet().stream().anyMatch(key -> !HACKED_ID.matcher(key).matches());
            return new Wanted(Map.copyOf(all), plain, null);
        }

        /** The same keeps, remembering item keys in {@code memo}. */
        Wanted remembering(HackKeyMemo memo) {
            return new Wanted(incidents, plain, memo);
        }

        boolean isEmpty() {
            return incidents.isEmpty();
        }

        /** The key {@code stack} is wanted by, when it is one of these keeps' items and not yet marked. */
        Optional<String> match(ItemStack stack) {
            if (stack == null || stack.isEmpty() || HackVerified.isVerified(stack)) return Optional.empty();
            Optional<String> key = plain ? Optional.of(plainKey(stack)) : HackReports.hackedKey(stack);
            return key.filter(incidents::containsKey);
        }

        private String plainKey(ItemStack stack) {
            return memo == null ? HackReports.incidentKey(stack) : memo.keyOf(stack);
        }
    }

    /**
     * Mark every matching item {@code player} can reach now and forget each remembered keep that marked something.
     * Returns how many stacks were marked. Server thread.
     */
    public static int apply(ServerPlayer player) {
        Map<String, Long> standing = standing(player.getUUID(), System.currentTimeMillis());
        boolean pending = hasPending(player);
        if (standing.isEmpty() && !pending) return 0;
        Set<String> marked = new HashSet<>();
        Wanted wanted = Wanted.of(standing, pending ? read(persisted(player)) : List.of());
        HackKeyMemo memo = memoFor(player.getUUID(), wanted.plain());
        int total = markReachable(player, memo == null ? wanted : wanted.remembering(memo), marked);
        if (memo != null) memo.endPass();
        if (pending && !marked.isEmpty()) {
            CompoundTag data = persisted(player);
            for (String key : marked) remove(data, key);
        }
        return total;
    }

    /** The player's memo while their keeps need every item hashed; none, and the old one dropped, once they don't. */
    static HackKeyMemo memoFor(UUID player, boolean plain) {
        if (plain) return MEMOS.computeIfAbsent(player, id -> new HackKeyMemo());
        MEMOS.remove(player);
        return null;
    }

    /** Mark {@code keep}'s item in the inventory, cursor, ender chest and open menu. Returns how many. */
    public static int markReachable(ServerPlayer player, Keep keep) {
        return markReachable(player, Wanted.of(Map.of(), List.of(keep)), new HashSet<>());
    }

    /** Looks first: the ender chest is only opened for writing when there is something to mark. */
    private static int markReachable(ServerPlayer player, Wanted wanted, Set<String> marked) {
        if (wanted.isEmpty() || !HackReach.any(player, stack -> isWanted(stack, wanted))) return 0;
        return HackReach.forEach(player, stack -> markWithInside(stack, wanted, marked)).total();
    }

    /** Whether {@code stack} or anything it holds is still to be marked. Changes nothing. */
    static boolean isWanted(ItemStack stack, Wanted wanted) {
        if (wanted.match(stack).isPresent()) return true;
        boolean[] inside = {false};
        HackContainerCheck.forEachInside(stack, inner -> {
            if (!inside[0]) inside[0] = wanted.match(inner).isPresent();
            return false;
        });
        return inside[0];
    }

    /**
     * Mark {@code stack} itself and whatever it holds (shulker boxes, bundles, backpacks). Returns how many, and
     * adds the keys that marked something to {@code marked}.
     */
    static int markWithInside(ItemStack stack, Wanted wanted, Set<String> marked) {
        int[] n = {markIfMatch(stack, wanted, marked) ? 1 : 0};
        HackContainerCheck.forEachInside(stack, inner -> {
            if (!markIfMatch(inner, wanted, marked)) return false;
            n[0]++;
            return true;
        });
        return n[0];
    }

    /** Marks {@code stack} verified when it is a wanted item and not yet marked. */
    static boolean markIfMatch(ItemStack stack, Wanted wanted, Set<String> marked) {
        Optional<String> key = wanted.match(stack);
        key.ifPresent(k -> {
            HackVerified.mark(stack, wanted.incidents().get(k));
            marked.add(k);
        });
        return key.isPresent();
    }

    // ---- the remembered list (pure over a CompoundTag) ----

    /** Add {@code keep} to {@code data}'s list: one entry per fingerprint, the oldest dropped past {@link #MAX_KEEPS}. */
    static void add(CompoundTag data, Keep keep) {
        if (keep == null || keep.fingerprint() == null || keep.fingerprint().isEmpty()) return;
        ListTag list = data.getList(KEEPS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            if (list.getCompound(i).getString(FP).equals(keep.fingerprint())) return;
        }
        CompoundTag entry = new CompoundTag();
        entry.putString(FP, keep.fingerprint());
        entry.putLong(INCIDENT, keep.incidentId());
        list.add(entry);
        while (list.size() > MAX_KEEPS) list.remove(0);
        data.put(KEEPS_TAG, list);
    }

    static List<Keep> read(CompoundTag data) {
        ListTag list = data.getList(KEEPS_TAG, Tag.TAG_COMPOUND);
        List<Keep> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            String fp = e.getString(FP);
            if (!fp.isEmpty()) out.add(new Keep(fp, e.getLong(INCIDENT)));
        }
        return out;
    }

    static void remove(CompoundTag data, String fingerprint) {
        ListTag list = data.getList(KEEPS_TAG, Tag.TAG_COMPOUND);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.getCompound(i).getString(FP).equals(fingerprint)) list.remove(i);
        }
        if (list.isEmpty()) data.remove(KEEPS_TAG);
        else data.put(KEEPS_TAG, list);
    }

    private static CompoundTag persisted(ServerPlayer player) {
        CompoundTag root = player.getPersistentData();
        CompoundTag persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        root.put(Player.PERSISTED_NBT_TAG, persisted);
        return persisted;
    }
}
