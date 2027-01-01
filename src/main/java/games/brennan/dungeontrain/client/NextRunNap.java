package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.cheat.AisDataIntegrity;
import games.brennan.dungeontrain.cheat.CheatModIntegrity;
import games.brennan.dungeontrain.cheat.DtConfigIntegrity;
import games.brennan.dungeontrain.cheat.UnapprovedModIntegrity;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.nap.NapBinding;
import games.brennan.dungeontrain.nap.NapBoundWorld;
import games.brennan.dungeontrain.nap.NapSlot;
import games.brennan.dungeontrain.nap.NapSnapshot;
import games.brennan.dungeontrain.nap.NapStore;
import games.brennan.dungeonperks.perks.PerksGate;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

/**
 * Which nap the next New World would wake, asked at the title screen. The world itself decides at server
 * start ({@code NapWake#planFor}); this asks the same things of the config files, mods and designs as they
 * are now, so "Reboard" is only ever promised when pressing it really brings the player back. Client-only.
 */
public final class NextRunNap {

    private static final Logger LOGGER = LogUtils.getLogger();

    private NextRunNap() {}

    /**
     * The slot of the nap a New World pressed now would wake, or empty when it would start a fresh run.
     *
     * @param creative the world starts in creative (the dev row), which is Free Play on its own
     */
    public static Optional<String> waitingSlot(boolean creative) {
        return waiting(creative).map(Waiting::slot);
    }

    /**
     * The nap a New World pressed now would wake. {@code arrivedSavedAtMs}: when it was saved, if the Dungeon
     * Train server handed it over from another computer ({@code NapStore#arrived}); 0 for one saved here.
     */
    public record Waiting(String slot, long arrivedSavedAtMs, Friend friend) {}

    /** Whose world a run was saved in, and when; null for the player's own. It wakes only there. */
    public record Friend(String hostName, long savedAtMs) {
        private static Friend of(NapSnapshot nap) {
            return nap.guestOf() == null ? null : new Friend(nap.guestOf().hostName(), nap.savedAtEpochMs());
        }
    }

    /** {@link #waitingSlot} with where the nap came from. */
    public static Optional<Waiting> waiting(boolean creative) {
        try {
            UUID player = Minecraft.getInstance().getUser().getProfileId();
            if (player == null) return Optional.empty();
            NapStore store = NapStore.local();
            Difficulty difficulty = ClientDisplayConfig.getNewRunDifficulty();
            // Most title screens have no nap at all: don't read configs and mods for those.
            if (!store.hasFile(player, NapSlot.key(false, difficulty))
                && !store.hasFile(player, NapSlot.key(true, difficulty))) return Optional.empty();
            String slot = slotFor(store, player, creative);
            Optional<Waiting> own = inSlot(store, player, slot, creative);
            if (own.isPresent() || creative) return own;
            // A friend's world decides itself whether it is Free Play, so either kind can be waiting.
            return inSlot(store, player, NapSlot.key(!NapSlot.isFreePlay(slot), difficulty), false)
                .filter(w -> w.friend() != null);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not work out which nap the next run wakes; showing New World.", e);
            return Optional.empty();
        }
    }

    /** @param creative a creative world wakes only the player's own runs */
    private static Optional<Waiting> inSlot(NapStore store, UUID player, String slot, boolean creative) {
        return store.loadChecked(player, slot)
            .filter(loaded -> NapSlot.matches(slot, loaded.nap(), !loaded.tampered()))
            .filter(loaded -> waits(loaded.nap(), player))
            .filter(loaded -> !creative || loaded.nap().guestOf() == null)
            .map(loaded -> new Waiting(slot,
                store.arrived(player, slot, loaded.nap().napId()) ? loaded.nap().savedAtEpochMs() : 0L,
                Friend.of(loaded.nap())));
    }

    /**
     * What the next run has to be before the nap in {@code napSlot} wakes, or empty when the next one
     * already wakes it.
     */
    public static Optional<Component> waitsFor(String napSlot) {
        if (waitingSlot(false).filter(napSlot::equals).isPresent()) return Optional.empty();
        String next = napSlot;
        try {
            UUID player = Minecraft.getInstance().getUser().getProfileId();
            if (player != null) next = slotFor(NapStore.local(), player, false);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not work out the next run's kind.", e);
        }
        return Optional.of(label(napSlot, next));
    }

    /** Free Play or Ranked, the difficulty, or both: whichever {@code nextSlot} has different from {@code napSlot}. Pure. */
    static Component label(String napSlot, String nextSlot) {
        String profile = NapSlot.profileOf(napSlot);
        if (PerksGate.TEST_PROFILE.equals(profile)) return Component.translatable("gui.dungeontrain.perks_test_world");
        boolean sameKind = NapSlot.isFreePlay(napSlot) == NapSlot.isFreePlay(nextSlot);
        Difficulty difficulty = Difficulty.byName(profile);
        boolean sameDifficulty = difficulty == null || profile.equals(NapSlot.profileOf(nextSlot));
        Component kind = Component.translatable(NapSlot.isFreePlay(napSlot)
            ? "gui.dungeontrain.custom_content.card.custom.tag" : "gui.dungeontrain.custom_content.card.default.tag");
        if (sameDifficulty) return kind;
        if (sameKind) return difficulty.getDisplayName();
        return Component.empty().append(kind).append(" (").append(difficulty.getDisplayName()).append(")");
    }

    /**
     * Whether a survival New World pressed now would be Free Play from its first tick: the causes a nap's
     * slot is worked out from, asked together.
     */
    static boolean nextRunFreePlay() {
        return startsFreePlay() || CheatModIntegrity.nextSessionFreePlay() || UnapprovedModIntegrity.nextSessionIdFreePlay();
    }

    private static String slotFor(NapStore store, UUID player, boolean creative) {
        String start = NapSlot.key(creative || startsFreePlay(), ClientDisplayConfig.getNewRunDifficulty());
        return NapSlot.toWake(start, s -> store.hasFile(player, s),
            () -> CheatModIntegrity.nextSessionFreePlay() || UnapprovedModIntegrity.nextSessionIdFreePlay());
    }

    /** The session causes {@link NapSlot#forNewWorld} counts that can already be true for a world not made yet. */
    private static boolean startsFreePlay() {
        Path configs = FMLPaths.CONFIGDIR.get();
        return CustomContentGate.nextRunFreePlay()
            || !DtConfigIntegrity.check(configs).isEmpty()
            || !AisDataIntegrity.check(configs).isEmpty();
    }

    /** A nap whose life is already saved in a world that is still there wakes only there (crash recovery). */
    public static boolean waits(NapSnapshot nap, UUID player) {
        return NapBinding.waitsForNewWorld(nap, nap.bound() && NapBoundWorld.holdsLife(
            Minecraft.getInstance().getLevelSource().getBaseDir(), nap.wakeLevelId(), player));
    }
}
