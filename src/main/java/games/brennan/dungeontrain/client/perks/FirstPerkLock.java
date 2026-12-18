package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.client.perks.host.SeenOnce;
import games.brennan.dungeontrain.client.perks.host.PerksClientHost;

/**
 * A player's first cosmic apple point stays in front of them until it goes into a perk: the menu
 * ({@link PerksScreen}) won't close and the sky ({@code client.constellation.ConstellationSkyControls})
 * won't close on a click away. Only while a perk can take the point (one unlocked, the point
 * affordable); a player with nothing unlocked yet can close it as ever.
 *
 * <p>"First" is this computer's {@link PerksClientHost#firstActivation}, marked the first time the
 * player is seen holding a point in a perk. Client thread only.</p>
 */
public final class FirstPerkLock {

    private FirstPerkLock() {}

    /** Does the lock hold right now? */
    public static boolean holds() {
        SeenOnce marker = PerksClientHost.get().firstActivation();
        if (!marker.isFirstEver()) return false;
        PerkMenuSnapshot s = PerkMenuSnapshot.current();
        if (s.ranksBought() > 0) {
            marker.markSeen();
            return false;
        }
        return applies(s);
    }

    /** With no point spent yet: can a perk take one? */
    static boolean applies(PerkMenuSnapshot s) {
        return s.ranksBought() == 0 && s.canAffordRank() && !s.unlocked().isEmpty();
    }
}
