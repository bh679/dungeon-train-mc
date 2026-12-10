package games.brennan.dungeontrain.perks.effects.archivist;

import games.brennan.dungeontrain.perks.BuiltPerks;
import games.brennan.dungeontrain.perks.PerkEffects;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.PerkStats.Unit;
import games.brennan.dungeontrain.perks.effects.archivist.follow.FavouriteAuthor;
import games.brennan.dungeontrain.perks.effects.archivist.follow.FollowsClientState;

/**
 * The Archivist class's tier 2/3 perk ids (kebab-case slugs of the tree's perk names). Rank is read
 * through {@code Perks.rank(player, id)}: the points the player has made active this life, 0 when the
 * perk is locked or inactive.
 */
public final class ArchivistPerks {

    /** Tier 2: follow players to find more of their books and photos ({@code follow/FavouriteAuthor}). */
    public static final String FAV_AUTHOR = "fav-author";
    /** Tier 2: the Live Eye cannot be forcibly taken for longer ({@link LiveEyeSafeDuration}). */
    public static final String LIVE_EYE_SAFE_DURATION = "live-eye-safe-duration";
    /** Tier 3: takeover and book votes count for more ({@link VoteWeight}). */
    public static final String VOTE_WEIGHT = "vote-weight";
    /** Tier 3: disposable cameras take extra shots ({@link ExtraCamShots}). */
    public static final String EXTRA_CAM_SHOTS = "extra-cam-shots";
    /** Tier 2: armour while wearing the Live Eye ({@link LiveEyeArmour}). */
    public static final String LIVE_EYE_ARMOUR = "live-eye-armour";

    /** The relay's default holder-vote window (LIVE_TAKEOVER_HOLDER_VOTE_MS), in minutes. */
    static final double HOLDER_VOTE_BASE_MIN = 10;
    /** The relay's default takeover protection (LIVE_TAKEOVER_MIN_MS) less the holder-vote window, in minutes. */
    static final double COMMUNITY_VOTE_BASE_MIN = 10;
    private static final double MS_PER_MIN = 60_000.0;

    private ArchivistPerks() {}

    /** Marks the built Archivist perks and registers their menu stats. */
    public static void declare() {
        BuiltPerks.markBuilt(LIVE_EYE_SAFE_DURATION, VOTE_WEIGHT, EXTRA_CAM_SHOTS, FAV_AUTHOR, LIVE_EYE_ARMOUR);
        PerkEffects.register(new LiveEyeArmour());
        PerkStats.register(LIVE_EYE_ARMOUR, "armour",
            r -> PerkStats.plus(LiveEyeArmour.armourAtRank(r), Unit.ARMOUR));
        // Favourite Author: r follow slots, and the share at the follows r makes active. The share reads the
        // client's follow count (the card is client-only); the +2% per author is never written on the card.
        PerkStats.register(FAV_AUTHOR, "authors", r -> PerkStats.num(r, Unit.PLAIN));
        PerkStats.register(FAV_AUTHOR, "their_share", r -> PerkStats.num(Math.round(FavouriteAuthor.cardShare(
            FavouriteAuthor.activeCount(FollowsClientState.followCount(), r)) * 100), Unit.PERCENT));
        PerkStats.register(LIVE_EYE_SAFE_DURATION, "protected",
            r -> PerkStats.num(protectedMinutes(r), Unit.MINUTES));
        PerkStats.register(LIVE_EYE_SAFE_DURATION, "community_vote",
            r -> PerkStats.num(communityVoteMinutes(r), Unit.MINUTES));
        PerkStats.register(EXTRA_CAM_SHOTS, "extra_shots",
            r -> PerkStats.plus(ExtraCamShots.CHANCE_PER_RANK * r, Unit.PLAIN));
        PerkStats.register(VOTE_WEIGHT, "vote_weight",
            r -> PerkStats.num(VoteWeight.weight(r), Unit.MULTIPLIER));
    }

    /** Minutes the holder may vote on a takeover: the relay's window plus this perk's share. */
    static double protectedMinutes(int rank) {
        return HOLDER_VOTE_BASE_MIN + LiveEyeSafeDuration.holderVoteExtraMs(rank) / MS_PER_MIN;
    }

    /** Minutes a takeover still needs a community vote once the holder's vote window has passed. */
    static double communityVoteMinutes(int rank) {
        return COMMUNITY_VOTE_BASE_MIN + LiveEyeSafeDuration.communityVoteExtraMs(rank) / MS_PER_MIN;
    }
}
