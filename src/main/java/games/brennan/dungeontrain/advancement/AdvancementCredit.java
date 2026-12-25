package games.brennan.dungeontrain.advancement;

import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeonperks.perks.host.PerksHost;
import games.brennan.dungeontrain.player.DifficultyPartition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Which advancements pay a player's Advancement Points: the ones {@link GlobalAchievementStore} banked,
 * never the world's own tree. Only live runs bank ({@link AdvancementProfiles#record}), so a Free Play
 * earn sits on the tree but pays nothing, and a login replay or difficulty swap can't change the count.
 *
 * <p>Every difficulty's profile counts, each advancement once however many of them hold it: one set of
 * perk unlocks serves them all. A perks test world counts only the test profile, which no real profile
 * ever sees.</p>
 *
 * <p>What a player had earned before an advancement reset still pays: the kept list
 * ({@link KeptAdvancements}) is counted with the profiles.</p>
 */
public final class AdvancementCredit {

    /** Every difficulty's profile key. */
    static final List<String> DIFFICULTY_PROFILES = Arrays.stream(Difficulty.values())
        .map(DifficultyPartition::keyFor).distinct().toList();

    private AdvancementCredit() {}

    /** {@link PerksHost#creditedAdvancements} for Dungeon Train. */
    public static PerksHost.Credited of(ServerPlayer player) {
        UUID uuid = player.getUUID();
        return credited(countedFor(games.brennan.dungeontrain.cheat.OffRecordWorld.profile()),
            key -> GlobalAchievementStore.read(uuid, key),
            key -> GlobalAchievementStore.isUnreadable(uuid, key) || KeptAdvancements.isAwaitingRelay(uuid));
    }

    /** What {@code credited} held before this life: everything in it this life did not earn. */
    public static Set<ResourceLocation> before(Collection<ResourceLocation> credited, Collection<ResourceLocation> thisLife) {
        Set<ResourceLocation> past = new LinkedHashSet<>(credited);
        past.removeAll(Set.copyOf(thisLife));
        return past;
    }

    /** The profiles that pay: the world's own in a perks test or Server Test world, otherwise every difficulty's. */
    static List<String> profilesFor(String heldProfile) {
        return heldProfile != null ? List.of(heldProfile) : DIFFICULTY_PROFILES;
    }

    /** Everything the count reads: the profiles that pay plus their kept list. */
    static List<String> countedFor(String heldProfile) {
        return Stream.concat(profilesFor(heldProfile).stream(),
            Stream.of(KeptAdvancements.keyFor(heldProfile))).toList();
    }

    /**
     * The union of {@code profiles}' banked ids. Untrusted when any of them has a file that won't read,
     * because its empty answer might hide what was earned.
     */
    static PerksHost.Credited credited(List<String> profiles, Function<String, Set<ResourceLocation>> read,
                                       Predicate<String> unreadable) {
        Set<ResourceLocation> ids = new LinkedHashSet<>();
        boolean trusted = true;
        for (String profile : profiles) {
            ids.addAll(read.apply(profile));
            if (unreadable.test(profile)) trusted = false;
        }
        return new PerksHost.Credited(ids, trusted);
    }
}
