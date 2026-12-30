package games.brennan.dungeontrain.player.leave;

/**
 * What may hurt, or go for, a body left on the train: a hostile mob acting for itself, and nothing
 * else. Not a player, not the world (fire, lava, a block in its head, a thrown potion's cloud), and
 * no mob that answers to a player.
 */
public final class BodyHarm {

    private BodyHarm() {}

    /**
     * @param hostileType the attacker is a kind of mob that attacks players by itself
     * @param minion      it is a player's summoned minion
     * @param converted   a player turned it to their side
     * @param owned       it is a tamed animal or anything else with an owner
     * @param body        it is itself a left body
     */
    public static boolean allowed(boolean hostileType, boolean minion, boolean converted, boolean owned, boolean body) {
        return hostileType && !minion && !converted && !owned && !body;
    }
}
