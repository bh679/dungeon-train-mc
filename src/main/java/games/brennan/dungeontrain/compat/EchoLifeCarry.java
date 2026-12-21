package games.brennan.dungeontrain.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.UUID;

/**
 * One player's share of PlayerMob's per-world life record ({@code data/playermob_lives.dat}): how they
 * treated its mobs, their reflexes, reading and writing, the animals they tamed and their trades. Their
 * echo is made from it when they die, so a nap, which moves the life to a new world, has to bring it along.
 *
 * <p>Works on the tag PlayerMob's {@code PlayerLifeStore} saves, with no Minecraft world, so the running
 * game ({@link PlayerMobLifeBridge}) and a crashed save read from disk ({@code nap.CrashNapBuilder})
 * share it. Inputs are never changed.</p>
 */
public final class EchoLifeCarry {

    /** PlayerMob's SavedData name ({@code PlayerLifeStore.DATA_NAME}, private there). */
    public static final String DATA_NAME = "playermob_lives";

    private static final String TAG_UUID = "UUID";
    private static final String TAG_PETS = "Pets";
    private static final String TAG_LEDGER = "Ledger";
    private static final String TAG_LAST_SEEN = "LastSeen";
    /** Every list that belongs to the life in progress. {@code LastLife} is a finished one, so it stays behind. */
    private static final String[] LIFE_LISTS = {"Current", TAG_PETS, "Shopping"};

    private EchoLifeCarry() {}

    /**
     * {@code player}'s entries in {@code saved}; empty when they have none.
     *
     * @param gameTime the world's clock. Pets are ranked by when they were last seen on it, and the next
     *                 world's clock starts again, so their times are made relative to now: any pet seen
     *                 after waking then counts as more recent.
     */
    public static CompoundTag export(CompoundTag saved, UUID player, long gameTime) {
        CompoundTag out = new CompoundTag();
        if (saved == null) return out;
        for (String key : LIFE_LISTS) {
            ListTag mine = entries(saved, key, player, true);
            if (!mine.isEmpty()) out.put(key, mine);
        }
        for (Tag entry : out.getList(TAG_PETS, Tag.TAG_COMPOUND)) {
            for (Tag pet : ((CompoundTag) entry).getList(TAG_LEDGER, Tag.TAG_COMPOUND)) {
                CompoundTag p = (CompoundTag) pet;
                p.putLong(TAG_LAST_SEEN, p.getLong(TAG_LAST_SEEN) - gameTime);
            }
        }
        return out;
    }

    /** {@code saved} with {@code player}'s entries replaced by the {@code carried} ones; everything else is kept. */
    public static CompoundTag merge(CompoundTag saved, UUID player, CompoundTag carried) {
        CompoundTag out = saved.copy();
        for (String key : LIFE_LISTS) {
            ListTag list = entries(saved, key, player, false);
            list.addAll(entries(carried, key, player, true));
            out.put(key, list);
        }
        return out;
    }

    /** Copies of the entries under {@code key} that are ({@code mine}) or aren't {@code player}'s. */
    private static ListTag entries(CompoundTag from, String key, UUID player, boolean mine) {
        ListTag out = new ListTag();
        for (Tag t : from.getList(key, Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) t;
            boolean isMine = entry.hasUUID(TAG_UUID) && player.equals(entry.getUUID(TAG_UUID));
            if (isMine == mine) out.add(entry.copy());
        }
        return out;
    }
}
