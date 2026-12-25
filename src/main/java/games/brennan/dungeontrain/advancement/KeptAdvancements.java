package games.brennan.dungeontrain.advancement;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerkProfiles;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.net.relay.AdvancementRevokeClient;
import games.brennan.dungeontrain.net.relay.AdvancementVouchClient;
import games.brennan.dungeontrain.player.DifficultyPartition;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * What a player had earned before each advancement reset ("It's Not That Simple",
 * {@link StartAgainAdvancement}), kept so their perk points survive it.
 *
 * <p>The exact ids are kept, never a point total or an assumed set: advancements get added over time, so
 * two players rarely reset with the same ones, and point values can change. {@link AdvancementCredit}
 * counts this list together with the live profiles, each advancement once, so earning one again after a
 * reset pays nothing more and a new one still pays.</p>
 *
 * <p>The list is a partition of {@link GlobalAchievementStore} ({@link GlobalAchievementStore#KEPT}), so it
 * is sealed, backed up, restored, struck by developer revocations and deleted by a profile reset like the
 * others. It is never replayed onto the tree: reset advancements stay reset.</p>
 */
public final class KeptAdvancements {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Players whose old reset the relay hasn't answered for yet, so their count may be too low. */
    private static final Set<UUID> AWAITING_RELAY = ConcurrentHashMap.newKeySet();

    private KeptAdvancements() {}

    /** The kept list {@code profileKey}'s advancements go to: one for all difficulties, one for perks test worlds. */
    static String keyFor(String profileKey) {
        if (games.brennan.dungeontrain.cheat.ServerTest.PROFILE.equals(profileKey)) return GlobalAchievementStore.SERVER_TEST_KEPT;
        return PerksGate.TEST_PROFILE.equals(profileKey) ? GlobalAchievementStore.TEST_KEPT : GlobalAchievementStore.KEPT;
    }

    /** Call before a reset revokes anything: keep everything the player's current profile holds. */
    public static void beforeReset(ServerPlayer player) {
        int added = keep(player.getUUID(), AdvancementProfiles.currentKey(player));
        LOGGER.info("[DungeonTrain] Advancement reset for {}: kept {} more advancement(s) for perk points",
            player.getName().getString(), added);
    }

    /** Merge {@code profileKey}'s profile into its kept list. @return how many ids the list gained */
    static int keep(UUID uuid, String profileKey) {
        return GlobalAchievementStore.copyInto(uuid, profileKey, keyFor(profileKey));
    }

    // ---------------- Resets from before the list existed ----------------

    /**
     * A player holding "It's Not That Simple" may have reset before this list existed. They held the
     * burrito to do it, so that is kept at once; for the rest, ask the relay which advancements it saw this
     * player earn cleanly on that difficulty and keep the ones nothing credits yet. Login, after the
     * replay. Asked at every login they hold it, so a failed answer is simply tried again. Until it
     * answers their count is not trusted ({@link #isAwaitingRelay}), so the login recount can't take back
     * perks the answer is about to pay for.
     */
    public static void recoverOnLogin(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || games.brennan.dungeontrain.cheat.OffRecordWorld.isApart()) return;
        UUID uuid = player.getUUID();
        AWAITING_RELAY.remove(uuid);
        if (!GlobalAchievementStore.read(uuid, AdvancementProfiles.currentKey(player)).contains(StartAgainAdvancement.ID)) return;
        keepConfirmed(uuid, List.of(CompletionistAdvancement.ID), revokedIds(uuid));
        // Login comes before the client's internet answer: the consent sync calls this again then.
        if (!games.brennan.dungeontrain.event.UploadConsent.telemetry(player)) return;
        Set<ResourceLocation> all = server.getAdvancements().getAllAdvancements().stream()
            .map(AdvancementHolder::id).collect(Collectors.toCollection(LinkedHashSet::new));
        List<String> missing = AdvancementVouch.gameplayIds(missing(all, AdvancementCredit.of(player).ids()));
        if (missing.isEmpty()) return;
        String name = player.getName().getString();
        AWAITING_RELAY.add(uuid);
        AdvancementVouchClient.askAll(uuid, DifficultyPartition.keyFor(player.level()), missing, confirmed -> server.execute(() -> {
            AWAITING_RELAY.remove(uuid);
            List<ResourceLocation> ids = confirmed.stream().map(ResourceLocation::tryParse).filter(id -> id != null).toList();
            int added = keepConfirmed(uuid, ids, revokedIds(uuid));
            if (added > 0) {
                LOGGER.info("[DungeonTrain] {} reset their advancements before they were kept; the relay's record gave back {}",
                    name, added);
            }
            // Nothing to restore: this is Dungeon Perks' way to have the points counted again now.
            ServerPlayer online = server.getPlayerList().getPlayer(uuid);
            if (online != null) PerkProfiles.restoreUnlocks(online, Map.of());
        }));
    }

    /** Is {@code uuid}'s count waiting on the relay's answer about an old reset? */
    static boolean isAwaitingRelay(UUID uuid) {
        return AWAITING_RELAY.contains(uuid);
    }

    /** Logout: a new login asks again. */
    public static void onLogout(UUID uuid) {
        AWAITING_RELAY.remove(uuid);
    }

    /** {@code all} without the ids already credited. */
    static Set<ResourceLocation> missing(Collection<ResourceLocation> all, Collection<ResourceLocation> credited) {
        Set<ResourceLocation> out = new LinkedHashSet<>(all);
        out.removeAll(Set.copyOf(credited));
        return out;
    }

    /** Keep {@code ids}, except any the developer took back. @return how many the list gained */
    static int keepConfirmed(UUID uuid, Collection<ResourceLocation> ids, Set<ResourceLocation> revoked) {
        return GlobalAchievementStore.appendAll(uuid, GlobalAchievementStore.KEPT,
            ids.stream().filter(id -> !revoked.contains(id)).toList());
    }

    private static Set<ResourceLocation> revokedIds(UUID uuid) {
        return AdvancementRevocations.cached(AdvancementRevocations.dir(), uuid).stream()
            .map(AdvancementRevokeClient.Revoke::adv).collect(Collectors.toSet());
    }
}
