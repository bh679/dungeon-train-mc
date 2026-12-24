package games.brennan.dungeontrain.echo;

import games.brennan.dungeontrain.item.MendingStrip;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Which echo a mob is and which Mending items it came back with.
 *
 * <p>The rule (2026-12-23): an echo's Mending gear drops with Mending once, at the first death of that
 * echo anywhere. Every later copy of it, for every player, drops the same gear without Mending. This
 * class marks the mob as it spawns; {@link EchoDropClaims} settles its death.</p>
 *
 * <p>The echo's key hashes the player and the saved life itself, which is the same on the player's own
 * machine and in the relay's pool. Gear the mob picks up later is not in its list, so a player's own
 * Mending item never loses it.</p>
 */
public final class EchoMending {

    /** Persistent-data compound: {@code key} (hash), {@code items} (signature to how many are left), {@code relay}. */
    static final String TAG = "dungeontrain_echo_mending";
    private static final String TAG_KEY = "key";
    private static final String TAG_ITEMS = "items";
    private static final String TAG_RELAY = "relay";
    /** Persistent-data uuid: names this one life of the echo to the relay, so it is counted once. */
    private static final String TAG_CLAIM = "dungeontrain_echo_claim";
    private static final int KEY_HEX_CHARS = 32;

    private EchoMending() {}

    // ---------------- which echo ----------------

    /** The key of the echo made from {@code life} (a saved PlayerMob, or a note author's gear). */
    public static String echoKey(UUID player, CompoundTag life) {
        StringBuilder sb = new StringBuilder("echo-mending|v1|").append(player).append('|');
        canonical(life, sb);
        return hash(sb.toString());
    }

    /** The key of the friend called {@code label} who came back beside the echo {@code leaderKey}. */
    public static String friendKey(String leaderKey, String label) {
        return hash("echo-mending-friend|v1|" + leaderKey + '|' + label);
    }

    /** NBT as text with compound keys sorted, so equal tags read equal however they were loaded. */
    private static void canonical(Tag tag, StringBuilder sb) {
        if (tag instanceof CompoundTag compound) {
            sb.append('{');
            for (String name : new TreeSet<>(compound.getAllKeys())) {
                sb.append(name.length()).append(':').append(name).append('=');
                canonical(compound.get(name), sb);
                sb.append(',');
            }
            sb.append('}');
        } else if (tag instanceof ListTag list) {
            sb.append('[');
            for (Tag entry : list) {
                canonical(entry, sb);
                sb.append(',');
            }
            sb.append(']');
        } else {
            sb.append(tag.getId()).append(':').append(tag);
        }
    }

    // ---------------- marking at spawn ----------------

    /** Marks {@code mob} as echo {@code key}, sent by the relay or the player's own, with the Mending items it holds now. */
    public static void mark(LivingEntity mob, Iterable<ItemStack> pack, String key, boolean fromRelay) {
        Map<String, Integer> items = new HashMap<>();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            count(mob.getItemBySlot(slot), items);
        }
        pack.forEach(stack -> count(stack, items));
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_KEY, key);
        tag.putBoolean(TAG_RELAY, fromRelay);
        tag.put(TAG_ITEMS, listOf(items));
        mob.getPersistentData().put(TAG, tag);
    }

    /** True when other players can meet this echo too: only the relay knows whether it has dropped before. */
    static boolean isFromRelay(Entity mob) {
        return mob.getPersistentData().getCompound(TAG).getBoolean(TAG_RELAY);
    }

    /** The echo key {@code mob} was marked with. */
    public static Optional<String> keyOf(Entity mob) {
        if (mob == null || !mob.getPersistentData().contains(TAG)) return Optional.empty();
        return Optional.of(mob.getPersistentData().getCompound(TAG).getString(TAG_KEY)).filter(k -> !k.isEmpty());
    }

    /** This life of the echo's own id, the same for everything it drops and after a reload. */
    static UUID claimId(Entity mob) {
        CompoundTag data = mob.getPersistentData();
        if (!data.hasUUID(TAG_CLAIM)) data.putUUID(TAG_CLAIM, UUID.randomUUID());
        return data.getUUID(TAG_CLAIM);
    }

    // ---------------- its own items ----------------

    /** True when {@code stack} is, or has inside it, a Mending item the echo came back with. */
    public static boolean holdsOwn(Entity mob, ItemStack stack) {
        return keyOf(mob).isPresent() && !ownIn(left(mob), stack).isEmpty();
    }

    /**
     * Takes {@code stack}'s Mending items off the echo's list (they are leaving it) and returns the
     * signatures taken with their counts, for {@link #strip}.
     */
    static Map<String, Integer> take(Entity mob, ItemStack stack) {
        Map<String, Integer> left = left(mob);
        Map<String, Integer> own = ownIn(left, stack);
        Map<String, Integer> after = new HashMap<>(left);
        own.forEach((sig, n) -> after.computeIfPresent(sig, (s, have) -> have > n ? have - n : null));
        if (keyOf(mob).isPresent()) mob.getPersistentData().getCompound(TAG).put(TAG_ITEMS, listOf(after));
        return own;
    }

    /** A copy of {@code stack} with Mending off the items in {@code own}. */
    static ItemStack strip(ItemStack stack, Map<String, Integer> own) {
        Map<String, Integer> budget = new HashMap<>(own);
        return MendingStrip.without(stack, item -> {
            String sig = signature(item);
            int have = budget.getOrDefault(sig, 0);
            if (have <= 0) return false;
            budget.put(sig, have - item.getCount());
            return true;
        });
    }

    /** How many of each of {@code left}'s items are in {@code stack}. */
    static Map<String, Integer> ownIn(Map<String, Integer> left, ItemStack stack) {
        Map<String, Integer> found = new HashMap<>();
        count(stack, found);
        return found.entrySet().stream()
            .filter(e -> left.getOrDefault(e.getKey(), 0) > 0)
            .collect(Collectors.toMap(Map.Entry::getKey, e -> Math.min(e.getValue(), left.get(e.getKey()))));
    }

    static void count(ItemStack stack, Map<String, Integer> into) {
        for (ItemStack item : MendingStrip.mendingItems(stack)) {
            into.merge(signature(item), item.getCount(), Integer::sum);
        }
    }

    /** Item id and enchantments: what tells an echo's items apart while wear changes their damage. */
    static String signature(ItemStack stack) {
        return hash(BuiltInRegistries.ITEM.getKey(stack.getItem())
            + "|" + levels(stack, DataComponents.ENCHANTMENTS)
            + "|" + levels(stack, DataComponents.STORED_ENCHANTMENTS));
    }

    private static String levels(ItemStack stack, DataComponentType<ItemEnchantments> type) {
        return stack.getOrDefault(type, ItemEnchantments.EMPTY).entrySet().stream()
            .map(e -> e.getKey().getRegisteredName() + "=" + e.getIntValue())
            .sorted().collect(Collectors.joining(","));
    }

    private static Map<String, Integer> left(Entity mob) {
        CompoundTag items = mob.getPersistentData().getCompound(TAG).getCompound(TAG_ITEMS);
        return items.getAllKeys().stream().collect(Collectors.toMap(sig -> sig, items::getInt));
    }

    private static CompoundTag listOf(Map<String, Integer> items) {
        CompoundTag list = new CompoundTag();
        items.forEach(list::putInt);
        return list;
    }

    private static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, KEY_HEX_CHARS);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 missing", e);
        }
    }
}
