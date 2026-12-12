package games.brennan.dungeontrain.hack;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Brennan's "keep" verdicts a player was told about, until the item turns up. A verdict marks the item
 * {@link HackVerified} wherever it is the moment it arrives, but the item may sit in a placed chest or shulker box
 * then; so each verdict is remembered on the player (under {@link Player#PERSISTED_NBT_TAG}, surviving death) and
 * checked once a second against their inventory, cursor, ender chest and the menu they have open, until it has
 * marked something. The mark then travels with the item.
 */
public final class HackKeepMarks {

    static final String KEEPS_TAG = "dungeontrain_hack_keeps";
    static final int MAX_KEEPS = 32;
    private static final String FP = "fp";
    private static final String INCIDENT = "incident";

    /** One remembered keep verdict. */
    public record Keep(String fingerprint, long incidentId) {}

    private HackKeepMarks() {}

    /** Remember {@code keep} for {@code player}, unless its fingerprint is empty. */
    public static void remember(ServerPlayer player, Keep keep) {
        add(persisted(player), keep);
    }

    /** Whether {@code player} has a keep still waiting for its item. */
    public static boolean hasPending(ServerPlayer player) {
        CompoundTag root = player.getPersistentData();
        return root.contains(Player.PERSISTED_NBT_TAG)
            && !root.getCompound(Player.PERSISTED_NBT_TAG).getList(KEEPS_TAG, Tag.TAG_COMPOUND).isEmpty();
    }

    /**
     * Mark every matching item {@code player} can reach now and forget each keep that marked something.
     * Returns how many stacks were marked. Server thread.
     */
    public static int apply(ServerPlayer player) {
        if (!hasPending(player)) return 0;
        CompoundTag data = persisted(player);
        int total = 0;
        for (Keep keep : read(data)) {
            int marked = markReachable(player, keep);
            if (marked > 0) {
                remove(data, keep.fingerprint());
                total += marked;
            }
        }
        return total;
    }

    /** Mark {@code keep}'s item in the inventory, cursor, ender chest and open menu. Returns how many. */
    public static int markReachable(ServerPlayer player, Keep keep) {
        if (keep.fingerprint().isEmpty()) return 0;
        int n = mark(player.getInventory(), keep) + mark(player.getEnderChestInventory(), keep);
        ItemStack carried = player.containerMenu.getCarried();
        n += markWithInside(carried, keep);
        if (player.containerMenu != player.inventoryMenu) {
            for (Slot slot : player.containerMenu.slots) {
                if (slot.container == player.getInventory()) continue;
                int m = markWithInside(slot.getItem(), keep);
                if (m > 0) {
                    slot.setChanged();
                    n += m;
                }
            }
        }
        return n;
    }

    private static int mark(Container container, Keep keep) {
        int n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            int m = markWithInside(container.getItem(i), keep);
            if (m > 0) {
                container.setChanged();
                n += m;
            }
        }
        return n;
    }

    /** {@code stack} itself and whatever it holds (shulker boxes, bundles, backpacks). */
    private static int markWithInside(ItemStack stack, Keep keep) {
        if (stack == null || stack.isEmpty()) return 0;
        int n = markIfMatch(stack, keep) ? 1 : 0;
        int[] inside = {0};
        HackContainerCheck.forEachInside(stack, inner -> {
            if (!markIfMatch(inner, keep)) return false;
            inside[0]++;
            return true;
        });
        return n + inside[0];
    }

    /** Marks {@code stack} verified when it is {@code keep}'s item and not yet marked. */
    public static boolean markIfMatch(ItemStack stack, Keep keep) {
        if (stack == null || stack.isEmpty() || HackVerified.isVerified(stack)) return false;
        if (!keep.fingerprint().equals(HackReports.incidentKey(stack))) return false;
        HackVerified.mark(stack, keep.incidentId());
        return true;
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
