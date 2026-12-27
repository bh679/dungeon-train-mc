package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.item.LiveHeadpiecePendingTag;
import games.brennan.dungeontrain.player.ServerLiveStatus;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.registry.ModItems;
import games.brennan.ediblebackpacks.registry.ModAttachments;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.Set;

/**
 * Decides what a loot-rolled Live Eye becomes for the player who first sees it.
 *
 * <p>Train loot is baked per carriage with no player in sight, so a Live Eye slot bakes a
 * {@link LiveHeadpiecePendingTag pending} Live Eye. The first time a player sees it — opening the
 * container, looking at it with Jade, breaking it, or it landing on the ground near them — it
 * resolves to a real Live Eye or, whenever the player can't have one, a TV:</p>
 * <ul>
 *   <li>a Kid with Livestreaming off never gets one ({@link ContentModeMirror#mayLootLiveHeadpiece});</li>
 *   <li>one at a time — a player already holding a Live Eye (inventory, worn, or ender chest) finds a TV in
 *       a container; one aboard a drifting carriage or lying on the ground replaces theirs when they take
 *       it, unless they are wearing theirs or live ({@link LiveHeadpieceLootGate});</li>
 *   <li>after seeing a Live Eye in a container, none for {@link #COOLDOWN_TICKS} (15 min);</li>
 *   <li>while anyone is broadcasting on the Live Feed only {@link #LIVE_KEEP_CHANCE} of slots stay a
 *       Live Eye, more for each platform the stream keeps off ({@link #liveKeepChance})
 *       ({@link ServerLiveStatus#isAnyoneLive}) — unless the Two Streams reward has its second
 *       channel free, which counts as nobody live ({@link ServerLiveStatus#isLiveForEyes});</li>
 *   <li>a slot baked while the Live Eye boost was on, seen after it ended, stays a Live Eye only
 *       {@link LiveEyeBoost#SPARE_KEEP_CHANCE} of the time ({@link LiveEyeBoost}).</li>
 * </ul>
 * A Live Eye a PlayerMob or Echo drops, real or pending, is a TV for a player who already holds one
 * ({@link #mobDropBlocked}).
 * The first real Live Eye granted here ends the boost.
 * A granted eye stays {@link LiveHeadpiecePendingTag#isUnclaimed unclaimed} until a player takes it, and
 * is checked again on every sighting: anyone already holding a Live Eye sees it become a TV. A player
 * carries at most one ({@link #extrasOver}; enforced by {@link LiveHeadpieceLootGate}).
 * TVs are ordinary loot and are never limited.
 */
public final class LiveEyeLootResolver {

    /** How long after seeing a Live Eye in a container a player gets no other: 15 minutes. */
    public static final long COOLDOWN_TICKS = 15L * 60L * 20L;
    /** Share of Live Eye slots that stay a Live Eye while someone is live (otherwise always). */
    public static final float LIVE_KEEP_CHANCE = 0.10f;
    /** Added to {@link #LIVE_KEEP_CHANCE} while the stream on air keeps off TikTok. */
    static final float TIKTOK_OFF_BONUS = 0.10f;
    /** Added to {@link #LIVE_KEEP_CHANCE} for each other platform the stream on air keeps off. */
    static final float PLATFORM_OFF_BONUS = 0.05f;

    private static final ResourceLocation TV_ID = ResourceLocation.fromNamespaceAndPath("vista", "television");

    public enum Outcome { LIVE_EYE, TV }

    private LiveEyeLootResolver() {}

    /**
     * Share of Live Eye slots that stay a Live Eye while someone is live and keeps their stream off
     * {@code platformsOff} ({@link ServerLiveStatus#platformsOff}): those channels are empty, so another
     * player is likelier to get the chance to fill them.
     */
    static float liveKeepChance(Set<String> platformsOff) {
        boolean tiktokOff = platformsOff.contains(ServerLiveStatus.TIKTOK);
        int others = platformsOff.size() - (tiktokOff ? 1 : 0);
        return LIVE_KEEP_CHANCE + (tiktokOff ? TIKTOK_OFF_BONUS : 0f) + others * PLATFORM_OFF_BONUS;
    }

    /** {@link #liveKeepChance(Set)} for whoever is live now. */
    public static float liveKeepChance() {
        return liveKeepChance(ServerLiveStatus.platformsOff());
    }

    /** The rule, pure for the tests. {@code roll} is uniform in [0, 1). */
    public static Outcome decide(boolean mayLoot, boolean holdsLiveEye, boolean onCooldown,
                                 boolean anyoneLive, float roll) {
        return decide(mayLoot, holdsLiveEye, onCooldown, anyoneLive, false, roll);
    }

    /** As above; a player banned from the Live Eye by the text-filter ladder ({@code LiveModeration}) always finds a TV. */
    public static Outcome decide(boolean mayLoot, boolean holdsLiveEye, boolean onCooldown,
                                 boolean anyoneLive, boolean banned, float roll) {
        return decide(mayLoot, holdsLiveEye, onCooldown, anyoneLive, banned, false, roll);
    }

    /**
     * As above; {@code boostedSpare}: the slot was baked while the Live Eye boost was on and the boost has
     * since ended, so it stays a Live Eye only under {@link LiveEyeBoost#SPARE_KEEP_CHANCE}. Both chances
     * read the one roll, so a spare seen while someone is live keeps the lower of the two.
     */
    public static Outcome decide(boolean mayLoot, boolean holdsLiveEye, boolean onCooldown,
                                 boolean anyoneLive, boolean banned, boolean boostedSpare, float roll) {
        return decide(mayLoot, holdsLiveEye, onCooldown, anyoneLive, banned, boostedSpare, LIVE_KEEP_CHANCE, roll);
    }

    /** As above; {@code liveKeepChance}: the share that stays a Live Eye while someone is live. */
    static Outcome decide(boolean mayLoot, boolean holdsLiveEye, boolean onCooldown, boolean anyoneLive,
                          boolean banned, boolean boostedSpare, float liveKeepChance, float roll) {
        if (banned) return Outcome.TV;
        if (!mayLoot || holdsLiveEye || onCooldown) return Outcome.TV;
        if (boostedSpare && !LiveEyeBoost.keepBoostedSpare(roll)) return Outcome.TV;
        if (anyoneLive && roll >= liveKeepChance) return Outcome.TV;
        return Outcome.LIVE_EYE;
    }

    /**
     * Whether a Live Eye a PlayerMob or Echo drops becomes a TV for the player it lands by: they already
     * hold one, unless a second player is in the world and Two Streams is on, so the spare has somewhere
     * to go ({@link LiveEyeContainerEvents#onItemSpawn}).
     */
    public static boolean mobDropBlocked(boolean holdsLiveEye, int playersInWorld, boolean twoStreamsOn) {
        return holdsLiveEye && !(playersInWorld >= 2 && twoStreamsOn);
    }

    /** True while a seen-at stamp is within the cooldown. A clock that ran backwards expires it. */
    public static boolean onCooldown(long seenAt, long now) {
        return seenAt > 0 && now >= seenAt && now - seenAt < COOLDOWN_TICKS;
    }

    /**
     * What one pending Live Eye becomes for {@code player}. A granted Live Eye starts the cooldown, so
     * a second pending slot seen in the same pass becomes a TV.
     */
    public static ItemStack resolve(ServerPlayer player) {
        return resolve(player, ItemStack.EMPTY);
    }

    /** As {@link #resolve(ServerPlayer)} for the pending stack {@code pending} (read for its boosted stamp). */
    public static ItemStack resolve(ServerPlayer player, ItemStack pending) {
        return resolve(player, pending, holdsLiveEye(player));
    }

    /**
     * As {@link #resolve(ServerPlayer, ItemStack)}; {@code ownBlocks}: they have a Live Eye that a new one
     * can't replace. For one they pick up that is only one they wear or stream with
     * ({@link LiveHeadpieceLootGate#isWornOrLive}; taking the new one turns any other into a TV).
     */
    static ItemStack resolve(ServerPlayer player, ItemStack pending, boolean ownBlocks) {
        boolean boostedSpare = LiveHeadpiecePendingTag.isBoosted(pending) && !LiveEyeBoost.isArmed();
        Outcome outcome = decide(
            ContentModeMirror.mayLootLiveHeadpiece(player),
            ownBlocks,
            onCooldown(player),
            ServerLiveStatus.isLiveForEyes(player.server),
            LiveModeration.isBanned(player.getUUID()),
            boostedSpare,
            liveKeepChance(),
            player.getRandom().nextFloat());
        if (outcome == Outcome.LIVE_EYE) {
            LiveEyeBoost.disarm("loot");
            markSeen(player);
            ItemStack eye = new ItemStack(ModItems.LIVE_HEADPIECE.get());
            LiveHeadpiecePendingTag.markUnclaimed(eye);
            return eye;
        }
        return tv();
    }

    /**
     * Whether {@code player} could be given a Live Eye right now (no roll: a hand-out, not a loot slot).
     * Side-effect free, unlike {@link #resolve}; the caller starts the cooldown with {@link #markSeen}
     * once the eye is actually handed out ({@code LiveEyeTrainHandout}, {@code trader.WanderingTraderStock}).
     */
    public static boolean mayGrant(ServerPlayer player) {
        return decide(ContentModeMirror.mayLootLiveHeadpiece(player), holdsLiveEye(player), onCooldown(player),
            false, LiveModeration.isBanned(player.getUUID()), 0f) == Outcome.LIVE_EYE;
    }

    /** A fresh Live Eye no player has taken yet. */
    public static ItemStack unclaimedEye() {
        ItemStack eye = new ItemStack(ModItems.LIVE_HEADPIECE.get());
        LiveHeadpiecePendingTag.markUnclaimed(eye);
        return eye;
    }

    /**
     * {@code player} sees {@code container}: resolve its pending Live Eyes, turn its unclaimed ones into
     * TVs when the player already holds a Live Eye, and start the cooldown if a real one is left. Returns
     * true when a slot changed (the caller marks the block dirty).
     */
    public static boolean resolveContainer(ServerPlayer player, Container container) {
        return resolveContainer(player, container, holdsLiveEye(player), false);
    }

    /**
     * As {@link #resolveContainer(ServerPlayer, Container)}; {@code ownBlocks} as in {@link #resolve}.
     * {@code drifting}: the container belongs to a drifting build, so each decided item remembers it was
     * pending and the build travels on undecided ({@link LiveHeadpiecePendingTag#rememberPending}).
     */
    static boolean resolveContainer(ServerPlayer player, Container container, boolean ownBlocks, boolean drifting) {
        boolean changed = false;
        if (ownBlocks) {
            for (int i = 0; i < container.getContainerSize(); i++) {
                ItemStack eye = container.getItem(i);
                if (!LiveHeadpiecePendingTag.isUnclaimed(eye)) continue;
                ItemStack tv = tv();
                if (drifting) LiveHeadpiecePendingTag.rememberPending(tv, LiveHeadpiecePendingTag.isBoosted(eye));
                container.setItem(i, tv);
                changed = true;
            }
        }
        if (countRealLiveEyes(container) > 0) markSeen(player);
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack pending = container.getItem(i);
            if (!LiveHeadpiecePendingTag.isPending(pending)) continue;
            ItemStack decided = resolve(player, pending, ownBlocks);
            if (drifting) LiveHeadpiecePendingTag.rememberPending(decided, LiveHeadpiecePendingTag.isBoosted(pending));
            container.setItem(i, decided);
            changed = true;
        }
        return changed;
    }

    /** How many of {@code held} real Live Eyes are over the one a player may carry. */
    public static int extrasOver(int held) {
        return Math.max(0, held - 1);
    }

    /** True when {@code container} holds a pending or real Live Eye — the only containers worth resolving. */
    public static boolean holdsAnyLiveEye(Container container) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (container.getItem(i).is(ModItems.LIVE_HEADPIECE.get())) return true;
        }
        return false;
    }

    /** A real (resolved) Live Eye in the inventory (worn included), ender chest or backpack, shulkers in any included. */
    public static boolean holdsLiveEye(ServerPlayer player) {
        return heldLiveEyes(player) > 0;
    }

    /** Every real Live Eye {@code player} holds: inventory (worn included), ender chest and backpack, packed ones too. */
    public static int heldLiveEyes(ServerPlayer player) {
        return countRealLiveEyes(player.getInventory()) + countRealLiveEyes(player.getEnderChestInventory())
            + LiveEyeHoldings.count(backpack(player));
    }

    /** The player's Edible Backpack slots (a jarJar'd sibling, so always present). */
    static ItemStackHandler backpack(ServerPlayer player) {
        return player.getData(ModAttachments.BACKPACK).items();
    }

    /**
     * Resolved (not pending) Live Eyes in {@code container}, counting those packed in shulker boxes and
     * bundles ({@link LiveEyeHoldings}) — any side, so a client can count its own inventory.
     */
    public static int countRealLiveEyes(Container container) {
        return LiveEyeHoldings.count(container);
    }

    private static boolean onCooldown(ServerPlayer player) {
        return onCooldown(player.getData(ModDataAttachments.LIVE_EYE_SEEN_AT.get()), now(player));
    }

    /** Start {@code player}'s Live Eye cooldown now (a granted or gifted eye). */
    public static void markSeen(ServerPlayer player) {
        player.setData(ModDataAttachments.LIVE_EYE_SEEN_AT.get(), now(player));
    }

    private static long now(ServerPlayer player) {
        return player.server.overworld().getGameTime();
    }

    /** Vista's TV — a required dependency, so the lookup only misses in a broken install. */
    static ItemStack tv() {
        var item = BuiltInRegistries.ITEM.get(TV_ID);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }
}
