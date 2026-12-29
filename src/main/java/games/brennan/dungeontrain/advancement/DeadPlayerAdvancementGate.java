package games.brennan.dungeontrain.advancement;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.function.Predicate;

/**
 * No advancements are earned on the death screen. {@code mixin/PlayerAdvancementsDeadGateMixin} refuses
 * every award, in every namespace, while the player {@linkplain #isOnDeathScreen lies dead}, with these
 * exceptions:
 * <ul>
 *   <li>{@link #ALLOWED_WHILE_DEAD}: The Great Beyond, which is made for the death screen ("Complete the
 *       feedback survey after death"), and the emerald ones ({@link EmeraldAdvancements}), which a stack still
 *       burning after the death, or the Dungeon Chest it opens on, can finish.</li>
 *   <li>Advancements granted by other advancements: the Everything Burrito, each tab-complete and the tab
 *       copies and heads that follow an earned original ({@link #grantedByOthers}). An advancement earned on
 *       the death tick, or The Great Beyond itself, can finish one, and the capstone check runs
 *       {@link DeferredCapstoneGrants#DELAY_TICKS} ticks later, when the player is already on the death
 *       screen.</li>
 * </ul>
 *
 * <p><b>Dead means dead for at least a tick</b> ({@code deathTime > 0}). A totem fires
 * {@code minecraft:used_totem} while health is still 0, before it heals the player, and advancements earned
 * <em>by dying</em> ({@code contained_loop}, Death Note ones) are awarded in the death event itself. Both
 * happen with {@code deathTime == 0} and pass. After respawn the player is a new, living entity.</p>
 *
 * <p><b>The tribute room counts as death.</b> The visit after death respawns the player into their room, so
 * they are alive there, but it is still the time between lives: nothing is earned in it either, with the same
 * exceptions ({@link #isAfterDeath}) and a few of its own, {@link #ALLOWED_IN_TRIBUTE_ROOM}. Tracking pauses
 * there too ({@link LifeDisqualification#isPaused}).</p>
 *
 * <p>A refused award is lost, not deferred, as for a criterion already granted: a kill landing after the
 * player died does not count, and state criteria (location, inventory, counters) fire again after respawn
 * by themselves.</p>
 */
public final class DeadPlayerAdvancementGate {

    /** Advancements a dead player may still earn by their own action. */
    static final Set<ResourceLocation> ALLOWED_WHILE_DEAD = Set.of(SurveyAdvancement.ID,
        EmeraldAdvancements.FILTHY_RICH, EmeraldAdvancements.MONEY_TO_BURN);

    /**
     * Advancements also earned on the tribute room visit, though not on the death screen. Neither asks
     * anything of the life being lived: Sound Check is a settings change, and Hungry for Apples is a craft,
     * which would be lost for good if it were refused, since its backpacks are used up.
     */
    static final Set<ResourceLocation> ALLOWED_IN_TRIBUTE_ROOM = Set.of(
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "dungeon_train/changed_engine_volume"),
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "dungeon_train/upgraded_backpack"));

    private DeadPlayerAdvancementGate() {}

    /** Is {@code player} lying dead, on the death screen, rather than alive or in the tick it died? */
    public static boolean isOnDeathScreen(ServerPlayer player) {
        return player.isDeadOrDying() && player.deathTime > 0;
    }

    /** Is {@code player} between lives: lying dead, or on the tribute room visit that follows? */
    public static boolean isAfterDeath(ServerPlayer player) {
        return isAfterDeath(isOnDeathScreen(player), TributeRoomVisitSessions.isVisiting(player.getUUID()));
    }

    /** Pure form of {@link #isAfterDeath(ServerPlayer)}. */
    static boolean isAfterDeath(boolean onDeathScreen, boolean visitingTributeRoom) {
        return onDeathScreen || visitingTributeRoom;
    }

    /** Is {@code player} on their tribute room visit, and {@code advancementId} one that is earned there? */
    public static boolean isEarnedOnVisit(ServerPlayer player, ResourceLocation advancementId) {
        return isEarnedOnVisit(isOnDeathScreen(player), TributeRoomVisitSessions.isVisiting(player.getUUID()),
            advancementId);
    }

    /** Pure form of {@link #isEarnedOnVisit(ServerPlayer, ResourceLocation)}. */
    static boolean isEarnedOnVisit(boolean onDeathScreen, boolean visitingTributeRoom,
                                   ResourceLocation advancementId) {
        return visitingTributeRoom && !onDeathScreen && advancementId != null
            && ALLOWED_IN_TRIBUTE_ROOM.contains(advancementId);
    }

    /** Should an award of {@code advancementId} to {@code player} be refused now? */
    public static boolean refuses(ServerPlayer player, ResourceLocation advancementId) {
        if (isEarnedOnVisit(player, advancementId)) return false;
        return refuses(isAfterDeath(player), advancementId, DeadPlayerAdvancementGate::grantedByOthers);
    }

    /**
     * Pure form of {@link #refuses(ServerPlayer, ResourceLocation)}: refused only after death, and then
     * unless the advancement is allowed while dead or granted by others.
     */
    static boolean refuses(boolean afterDeath, ResourceLocation advancementId,
                           Predicate<ResourceLocation> grantedByOthers) {
        if (!afterDeath || advancementId == null) return false;
        if (ALLOWED_WHILE_DEAD.contains(advancementId)) return false;
        return !grantedByOthers.test(advancementId);
    }

    /** Granted because other advancements were earned: a capstone, a tab-complete, or a tab copy/head. */
    static boolean grantedByOthers(ResourceLocation id) {
        return CompletionistAdvancement.isDerivedGrant(id) || TabGateways.isLinked(id);
    }
}
