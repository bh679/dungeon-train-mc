package games.brennan.dungeontrain.perks.effects.archivist;

import games.brennan.dungeontrain.trainperks.VoteWeight;
import games.brennan.dungeontrain.perks.BuiltPerks;
import games.brennan.dungeontrain.perks.PerkEffects;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.PerkStats.Unit;
import games.brennan.dungeontrain.trainperks.follow.FavouriteAuthor;
import games.brennan.dungeontrain.trainperks.follow.FollowsClientState;

/**
 * The Archivist class's tier 2/3 perk ids (kebab-case slugs of the tree's perk names). Rank is read
 * through {@code Perks.rank(player, id)}: the points the player has made active this life, 0 when the
 * perk is locked or inactive.
 */
public final class ArchivistPerks {

    /** Tier 2: follow players to find more of their books and photos ({@code follow/FavouriteAuthor}). */
    public static final String FAV_AUTHOR = "fav-author";
    /** Tier 2: takeover and book votes count for more ({@link VoteWeight}). */
    public static final String VOTE_WEIGHT = "vote-weight";
    /** Tier 3: disposable cameras take extra shots ({@link ExtraCamShots}). */
    public static final String EXTRA_CAM_SHOTS = "extra-cam-shots";
    /** Tier 3: armour while wearing the Live Eye ({@link LiveEyeArmour}). */
    public static final String LIVE_EYE_ARMOUR = "live-eye-armour";

    private ArchivistPerks() {}

    /** Marks the built Archivist perks and registers their menu stats. */
    public static void declare() {
        BuiltPerks.markBuilt(VOTE_WEIGHT, EXTRA_CAM_SHOTS, FAV_AUTHOR, LIVE_EYE_ARMOUR);
        PerkEffects.register(new LiveEyeArmour());
        PerkStats.register(LIVE_EYE_ARMOUR, "armour",
            r -> new PerkStats.Or(PerkStats.plus(LiveEyeArmour.bonus(r, LiveEyeArmour.Head.EYE), Unit.ARMOUR),
                PerkStats.plus(LiveEyeArmour.bonus(r, LiveEyeArmour.Head.TV), Unit.ARMOUR)));
        // Favourite Author: r follow slots, and the share at the follows r makes active. The share reads the
        // client's follow count (the card is client-only); the +2% per author is never written on the card.
        PerkStats.register(FAV_AUTHOR, "authors", r -> PerkStats.num(r, Unit.PLAIN));
        PerkStats.register(FAV_AUTHOR, "their_share", r -> PerkStats.num(Math.round(FavouriteAuthor.cardShare(
            FavouriteAuthor.activeCount(FollowsClientState.followCount(), r)) * 100), Unit.PERCENT));
        PerkStats.register(EXTRA_CAM_SHOTS, "extra_shots",
            r -> PerkStats.plus(ExtraCamShots.CHANCE_PER_RANK * r, Unit.PLAIN));
        PerkStats.register(VOTE_WEIGHT, "vote_weight",
            r -> PerkStats.num(VoteWeight.weight(r), Unit.MULTIPLIER));
    }
}
