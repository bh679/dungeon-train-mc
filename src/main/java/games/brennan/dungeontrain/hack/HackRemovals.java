package games.brennan.dungeontrain.hack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.provenance.HackedItem;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Brennan's "remove" verdicts and the one-hour rule: the items the relay says to take off a player ({@code removals} of
 * {@code /hacks/outcomes}). A standing order, not a one-time message: while it stands, every copy the player can
 * reach is deleted, so one in another world or a chest opened later goes too.
 *
 * <p>An item goes only when it carries the hacked flag, its {@link HackReports#incidentKey} is exactly the
 * order's, it is not {@link HackVerified}, and a copy of it fits in the record the relay keeps, so it can be
 * given back. Whatever holds it, and everything else in there, stays.</p>
 */
public final class HackRemovals {

    /** The relay's limit on the copy it keeps (dp-relay {@code hack-reports.js}, MAX_REMOVED_SNBT). */
    static final int MAX_SNBT = 64 * 1024;
    /** The item's hacked id. The 40-hex fallback of an item the game never flagged is never an order. */
    private static final Pattern HACKED_ID = Pattern.compile("[0-9a-f]{32}");

    /** Delete the item with this hacked id. {@code auto}: nobody reported it within an hour; Brennan never judged it. */
    public record Order(long incidentId, String fingerprint, boolean auto) {

        public Order(long incidentId, String fingerprint) {
            this(incidentId, fingerprint, false);
        }

        /** The chat line that tells the player it is gone. */
        public String messageKey() {
            return auto ? "chat.dungeontrain.hack_report.removed_unreported" : "chat.dungeontrain.hack_report.removed";
        }
    }

    /** One deleted stack, as it was. {@code name} is in square brackets and hoverable, like the report prompt's. */
    public record Removed(Order order, Component name, int count, String snbt) {}

    /** What one check deleted, and whether any of it was in the ender chest. */
    public record Result(List<Removed> removed, boolean enderChest) {}

    private record Standing(List<Order> orders, long until) {}

    private static final Map<UUID, Standing> STANDING = new ConcurrentHashMap<>();

    private HackRemovals() {}

    /**
     * Replace {@code player}'s orders with the relay's newest answer. They lapse at {@code until} (epoch ms) unless
     * renewed, so a verdict changed while the relay can't be reached stops being acted on.
     */
    public static void set(UUID player, List<Order> orders, long until) {
        if (orders.isEmpty()) STANDING.remove(player);
        else STANDING.put(player, new Standing(List.copyOf(orders), until));
    }

    public static void forget(UUID player) {
        STANDING.remove(player);
    }

    static List<Order> standing(UUID player, long now) {
        Standing s = STANDING.get(player);
        return s == null || now >= s.until() ? List.of() : s.orders();
    }

    /**
     * Delete every ordered item {@code player} can reach now. Looks first: the ender chest is only opened for
     * writing when there is something to delete. Server thread.
     */
    public static Result apply(ServerPlayer player, long now) {
        List<Order> orders = standing(player.getUUID(), now);
        if (orders.isEmpty()) return new Result(List.of(), false);
        HolderLookup.Provider registries = player.registryAccess();
        Function<ItemStack, String> copy = s -> snbt(s, registries);
        if (!HackReach.any(player, stack -> hasOrdered(stack, orders, copy, null))) return new Result(List.of(), false);
        List<Removed> out = new ArrayList<>();
        HackReach.Changed changed = HackReach.forEach(player, stack -> {
            List<Removed> gone = removeFrom(stack, orders, copy);
            out.addAll(gone);
            return gone.size();
        });
        return new Result(List.copyOf(out), changed.enderChest());
    }

    /** Whether {@code stack} is an ordered item or holds one that {@link #removeFrom} would take. Changes nothing. */
    static boolean hasOrdered(ItemStack stack, List<Order> orders, Function<ItemStack, String> snbt,
                              Function<ItemStack, IItemHandler> handlerOf) {
        return match(stack, orders, snbt) != null || !inside(stack, orders, snbt, handlerOf).isEmpty();
    }

    /**
     * Empty {@code stack} when it is an ordered item, else delete the ordered items inside it. Returns what is
     * really gone: a modded container that can't be written keeps its items, and those are not claimed.
     * {@code snbt} gives the copy to keep, or null when there can't be one (the item then stays).
     */
    static List<Removed> removeFrom(ItemStack stack, List<Order> orders, Function<ItemStack, String> snbt) {
        return removeFrom(stack, orders, snbt, null);
    }

    /** {@link #removeFrom(ItemStack, List, Function)} with the item-handler lookup given (tests). */
    static List<Removed> removeFrom(ItemStack stack, List<Order> orders, Function<ItemStack, String> snbt,
                                    Function<ItemStack, IItemHandler> handlerOf) {
        Removed self = match(stack, orders, snbt);
        if (self != null) {
            stack.setCount(0);
            return List.of(self);
        }
        List<Removed> before = inside(stack, orders, snbt, handlerOf);
        if (before.isEmpty()) return before;
        walk(stack, inner -> {
            if (match(inner, orders, snbt) == null) return false;
            inner.setCount(0);
            return true;
        }, handlerOf);
        List<Removed> gone = new ArrayList<>(before);
        for (Removed left : inside(stack, orders, snbt, handlerOf)) gone.remove(firstLike(gone, left));
        return gone;
    }

    private static List<Removed> inside(ItemStack stack, List<Order> orders, Function<ItemStack, String> snbt,
                                        Function<ItemStack, IItemHandler> handlerOf) {
        List<Removed> found = new ArrayList<>();
        walk(stack, inner -> {
            Removed r = match(inner, orders, snbt);
            if (r != null) found.add(r);
            return false;
        }, handlerOf);
        return found;
    }

    private static void walk(ItemStack stack, HackContainerCheck.Visitor v, Function<ItemStack, IItemHandler> handlerOf) {
        if (handlerOf == null) HackContainerCheck.forEachInside(stack, v);
        else HackContainerCheck.forEachInside(stack, v, handlerOf);
    }

    private static Removed firstLike(List<Removed> list, Removed like) {
        for (Removed r : list) {
            if (r.order().equals(like.order()) && r.count() == like.count() && r.snbt().equals(like.snbt())) return r;
        }
        return null;
    }

    /** What deleting {@code stack} would remove, or null when no order covers it. */
    private static Removed match(ItemStack stack, List<Order> orders, Function<ItemStack, String> snbt) {
        if (stack.isEmpty() || !HackedItem.isHacked(stack) || HackVerified.isVerified(stack)) return null;
        String key = HackReports.incidentKey(stack);
        for (Order order : orders) {
            if (!order.fingerprint().equals(key)) continue;
            String copy = snbt.apply(stack);
            return copy == null ? null : new Removed(order, stack.getDisplayName(), stack.getCount(), copy);
        }
        return null;
    }

    private static String snbt(ItemStack stack, HolderLookup.Provider registries) {
        try {
            String s = stack.save(registries).toString();
            return s.length() <= MAX_SNBT ? s : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The {@code removals} of a {@code /hacks/outcomes} reply; none from a relay without them. Bad entries are skipped. */
    public static List<Order> parse(String body) {
        List<Order> out = new ArrayList<>();
        if (body == null || body.isBlank()) return out;
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return out;
        JsonElement arr = root.getAsJsonObject().get("removals");
        if (arr == null || !arr.isJsonArray()) return out;
        for (JsonElement el : (JsonArray) arr) {
            try {
                JsonObject o = el.getAsJsonObject();
                long incident = o.get("incidentId").getAsLong();
                String fp = o.get("fingerprint").getAsString();
                boolean auto = o.has("auto") && o.get("auto").getAsBoolean();
                if (incident > 0 && HACKED_ID.matcher(fp).matches()) out.add(new Order(incident, fp, auto));
            } catch (RuntimeException ignored) {
                // a malformed entry never hides the others
            }
        }
        return out;
    }
}
