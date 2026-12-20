package games.brennan.dungeontrain.advancement;

import games.brennan.dungeonperks.perks.PerksGate;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Adds what a player earned in live play to their Test profile. Every difficulty counts, as it does for live
 * perk points ({@link AdvancementCredit}). Only adds, only to Test; the live profiles are read. The Train
 * Editor tab is left out, since every profile already shares it.
 */
public final class LiveAdvancementCopy {

    /** How many advancements live play and Test hold, and how many Test would hold after the copy. */
    public record Counts(int live, int test, int after) {}

    private LiveAdvancementCopy() {}

    /** @return how many finished advancements Test gained */
    public static int intoTest(UUID uuid) {
        int added = 0;
        for (String profile : AdvancementCredit.DIFFICULTY_PROFILES) {
            Set<ResourceLocation> unverified = GlobalAchievementStore.unverified(uuid, profile);
            List<ResourceLocation> earned = new ArrayList<>();
            List<ResourceLocation> onTrust = new ArrayList<>();
            for (ResourceLocation id : own(GlobalAchievementStore.read(uuid, profile))) {
                (unverified.contains(id) ? onTrust : earned).add(id);
            }
            added += GlobalAchievementStore.appendAll(uuid, PerksGate.TEST_PROFILE, earned);
            added += GlobalAchievementStore.appendAllAbsorbed(uuid, PerksGate.TEST_PROFILE, onTrust);
        }
        Set<ResourceLocation> finished = GlobalAchievementStore.read(uuid, PerksGate.TEST_PROFILE);
        for (String profile : AdvancementCredit.DIFFICULTY_PROFILES) {
            for (Map.Entry<ResourceLocation, Set<String>> started : GlobalCriteriaProgress.read(uuid, profile).entrySet()) {
                if (finished.contains(started.getKey()) || GlobalAchievementStore.isShared(started.getKey())) continue;
                GlobalCriteriaProgress.addAll(uuid, PerksGate.TEST_PROFILE, started.getKey(), started.getValue());
            }
        }
        return added;
    }

    /**
     * Make Test hold exactly what live play does, dropping whatever else it had.
     *
     * @return how many finished advancements Test holds
     */
    public static int replaceTest(UUID uuid) {
        GlobalAchievementStore.clearTest(uuid);
        GlobalCriteriaProgress.clearTest(uuid);
        return intoTest(uuid);
    }

    /** The counts for the title screen, where no world is open: nothing read here is kept for the next one. */
    public static Counts counts(UUID uuid) {
        try {
            Set<ResourceLocation> live = new HashSet<>();
            for (String profile : AdvancementCredit.DIFFICULTY_PROFILES) live.addAll(own(GlobalAchievementStore.read(uuid, profile)));
            Set<ResourceLocation> test = own(GlobalAchievementStore.read(uuid, PerksGate.TEST_PROFILE));
            Set<ResourceLocation> after = new HashSet<>(test);
            after.addAll(live);
            return new Counts(live.size(), test.size(), after.size());
        } finally {
            GlobalAchievementStore.evict(uuid);
        }
    }

    private static Set<ResourceLocation> own(Collection<ResourceLocation> ids) {
        Set<ResourceLocation> out = new HashSet<>(ids);
        out.removeIf(GlobalAchievementStore::isShared);
        return out;
    }
}
