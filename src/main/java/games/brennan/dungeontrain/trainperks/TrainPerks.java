package games.brennan.dungeontrain.trainperks;

import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.perks.BuiltPerks;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.PerkStats.Unit;
import games.brennan.dungeontrain.perks.TierOnePerks;
import games.brennan.dungeontrain.perks.effects.archivist.ArchivistPerks;
import games.brennan.dungeontrain.perks.host.PerksHost;
import games.brennan.dungeontrain.trainperks.builder.BuilderPerks;
import games.brennan.dungeontrain.trainperks.follow.FavouriteAuthor;
import games.brennan.dungeontrain.trainperks.follow.FollowsClientState;

/** The perks that only make sense on the train, declared in their classes' places. */
public final class TrainPerks {

    private TrainPerks() {}

    public static void declare(PerksHost.Slot slot) {
        switch (slot) {
            case ARCHIVIST_AUTHOR -> favouriteAuthor();
            case ARCHIVIST_VOTE -> {
                BuiltPerks.markBuilt(ArchivistPerks.VOTE_WEIGHT);
                PerkStats.register(ArchivistPerks.VOTE_WEIGHT, "vote_weight",
                    r -> PerkStats.num(VoteWeight.weight(r), Unit.MULTIPLIER));
            }
            case TIER_ONE -> {
                BuiltPerks.markBuilt(TierOnePerks.DRIFT_CHANCE);
                // Drift Chance shows the Group carriage chance only, never rooms (Brennan, 2026-10-27).
                PerkStats.register(TierOnePerks.DRIFT_CHANCE, "drift_groups", r -> PerkStats.num(
                    DriftChance.boosted(DungeonTrainConfig.getSharedGroupChance(), r) * 100, Unit.PERCENT));
            }
            case CLASS -> BuilderPerks.declare();
        }
    }

    /**
     * Favourite Author: r follow slots, and the share at the follows r makes active. The share reads the
     * client's follow count (the card is client-only); the +2% per author is never written on the card.
     */
    private static void favouriteAuthor() {
        BuiltPerks.markBuilt(ArchivistPerks.FAV_AUTHOR);
        PerkStats.register(ArchivistPerks.FAV_AUTHOR, "authors", r -> PerkStats.num(r, Unit.PLAIN));
        PerkStats.register(ArchivistPerks.FAV_AUTHOR, "their_share", r -> PerkStats.num(Math.round(
            FavouriteAuthor.cardShare(FavouriteAuthor.activeCount(FollowsClientState.followCount(), r)) * 100), Unit.PERCENT));
    }
}
