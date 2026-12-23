package games.brennan.dungeontrain.nap;

import games.brennan.dungeonperks.perks.cooldown.PerkClock;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Perk cooldowns across a nap. They are kept in the player's persistent data as times on the world's
 * clock, and the world a nap wakes in starts its clock at 0, so each is saved as the time it had left.
 */
final class NapPerkTimers {

    /** Where NeoForge keeps {@code Entity#getPersistentData} in a saved player. */
    static final String PERSISTENT_DATA = "NeoForgeData";

    private NapPerkTimers() {}

    /** A copy of the saved {@code player}, its perk timers made relative to {@code gameTime}, the napped world's clock. */
    static CompoundTag rebased(CompoundTag player, long gameTime) {
        CompoundTag out = player.copy();
        if (out.contains(PERSISTENT_DATA, Tag.TAG_COMPOUND)) {
            out.put(PERSISTENT_DATA, PerkClock.rebased(out.getCompound(PERSISTENT_DATA), gameTime));
        }
        return out;
    }
}
