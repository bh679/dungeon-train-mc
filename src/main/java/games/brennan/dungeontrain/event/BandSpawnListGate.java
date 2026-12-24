package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perf.SpawnCounters;
import games.brennan.dungeontrain.worldgen.DisintegrationBand;
import games.brennan.dungeontrain.worldgen.NetherBand;
import games.brennan.dungeontrain.worldgen.OthersideCore;
import games.brennan.dungeontrain.worldgen.SpheresBand;
import games.brennan.dungeontrain.worldgen.UpsideDownBand;
import games.brennan.dungeontrain.worldgen.structure.BandStructureSpawns;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Refuses a band's ambient spawns before the spawner picks a mob, by taking them off the spawn list.
 *
 * <p>{@link NetherMobSpawner} and {@link BandMobSpawnEvents} refuse the same spawns at
 * {@code FinalizeSpawnEvent}, after the mob is built and placed. A refused mob never counts towards the
 * mob cap, so the cap never fills in a band and the spawner built mobs every tick only to drop them
 * (player logs of 16-24 Dec 2026: about 1000 built per two seconds in the Nether band, 3 kept). With an
 * empty list the try ends at the pick. Most of those mobs were BetterNether's hydrogen jellyfish, which
 * its Nether biomes list and its own spawn rule then turns down, every time, after the mob is built.</p>
 *
 * <p>The rules themselves live here, as {@link #netherRefusesAt} and {@link #bandRuleAt}, and the late
 * handlers read them too, so the two places cannot drift. The late handlers stay: chunk-generation
 * spawns read the biome's list directly and never come through this event.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BandSpawnListGate {

    /** {@code /dungeontrain debug band-spawn-gate <on|off>}: off leaves the refusing to the late handlers, to compare. */
    public static volatile boolean ENABLED = true;

    /** What a band does with ambient spawns at a block. */
    enum Rule {
        /** Not in a band with a rule of its own. */
        OPEN,
        /** The End band: endermen, plus a BetterEnd column's own biome list. */
        END_NATIVES,
        /** Nothing ambient: the upside-down band with its lead-in and exit, and the spheres band. */
        NOTHING
    }

    private BandSpawnListGate() {}

    @SubscribeEvent
    public static void onPotentialSpawns(LevelEvent.PotentialSpawns event) {
        if (!ENABLED) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        if (event.getSpawnerDataList().isEmpty()) return;
        BlockPos pos = event.getPos();

        if (netherRefusesAt(level, pos)) {
            keepOnly(event, BandSpawnListGate::netherListKeeps);
            return;
        }
        Rule rule = bandRuleAt(level, pos.getX(), pos.getZ());
        if (rule == Rule.NOTHING) {
            refuseAll(event);
        } else if (rule == Rule.END_NATIVES) {
            boolean betterEnd = EndBandSpawnRules.isBetterEndColumn(level, pos.getX(), pos.getZ());
            List<MobSpawnSettings.SpawnerData> removed = new ArrayList<>();
            for (MobSpawnSettings.SpawnerData data : event.getSpawnerDataList()) {
                // The late rule asks "is it an EnderMan"; before a mob exists only its type can answer.
                boolean enderman = data.type == EntityType.ENDERMAN;
                boolean listed = betterEnd && EndBandSpawnRules.listedByBiome(level, pos, data.type);
                if (!EndBandSpawnRules.admits(enderman, betterEnd, listed)) removed.add(data);
            }
            if (removed.isEmpty()) return;
            removed.forEach(event::removeSpawnerData);
            SpawnCounters.count(SpawnCounters.Step.VETOED);
        }
    }

    /**
     * Whether the Nether band leaves a mob on its spawn list although {@link #netherRefusesAt} refuses there.
     *
     * <p>Zombified piglins and striders stay, because some of them have always joined the band. Piglin
     * Proliferation turns about half the zombified piglins into its own variants, and seats a traveler on
     * the odd strider, and cancels {@code FinalizeSpawnEvent} as it does, so the late refusal in
     * {@link NetherMobSpawner} never sees those (the place guards do: they receive cancelled events, the
     * Nether rule and the monster cap on purpose do not; {@code SpawnGuardCancelledEventsTest}). Measured on 24 Dec 2026: 56 of the 59 zombified piglins
     * around a train there had come in that way. Taking them off the list would empty the band of them.
     * Left on it, they fill the monster cap as before and the spawner then stops trying for monsters.</p>
     */
    static boolean netherListKeeps(EntityType<?> type) {
        return type == EntityType.ZOMBIFIED_PIGLIN || type == EntityType.STRIDER;
    }

    private static void keepOnly(LevelEvent.PotentialSpawns event, Predicate<EntityType<?>> keeps) {
        List<MobSpawnSettings.SpawnerData> removed = new ArrayList<>();
        for (MobSpawnSettings.SpawnerData data : event.getSpawnerDataList()) {
            if (!keeps.test(data.type)) removed.add(data);
        }
        if (removed.isEmpty()) return;
        removed.forEach(event::removeSpawnerData);
        SpawnCounters.count(SpawnCounters.Step.VETOED);
    }

    private static void refuseAll(LevelEvent.PotentialSpawns event) {
        event.setCanceled(true);
        SpawnCounters.count(SpawnCounters.Step.VETOED);
    }

    /**
     * Whether the Nether band refuses ambient spawns at {@code pos}: everywhere in the band the End band
     * does not own, except inside a structure that runs its own monsters (a fortress), in a Deeper Dark
     * core's own biomes, and in the mountains' lush caves.
     */
    static boolean netherRefusesAt(ServerLevel level, BlockPos pos) {
        int x = pos.getX();
        boolean inBand = NetherBand.heightRampAt(level, x) > 0.0 && DisintegrationBand.middleRampAt(level, x) <= 0.0;
        if (!inBand) return false;
        Holder<Biome> biome = level.getBiome(pos);
        return netherRefuses(true,
                () -> biome.is(Biomes.LUSH_CAVES),
                () -> OthersideCore.isOthersideBiome(biome),
                () -> BandStructureSpawns.inMonsterSpawningStructure(level, pos));
    }

    /** Pure: the exemptions are asked in order, cheapest first, and only inside the band. */
    static boolean netherRefuses(boolean inBand, BooleanSupplier lushCave, BooleanSupplier othersideBiome,
                                 BooleanSupplier monsterStructure) {
        if (!inBand) return false;
        return !lushCave.getAsBoolean() && !othersideBiome.getAsBoolean() && !monsterStructure.getAsBoolean();
    }

    /** The rule of the End, upside-down or spheres band at a column. The End band wins where they meet. */
    static Rule bandRuleAt(ServerLevel level, int x, int z) {
        return bandRule(DisintegrationBand.middleRampAt(level, x, z) > 0.0,
                () -> UpsideDownBand.isInBandEntryLeadOrExit(level, x, z),
                () -> SpheresBand.voidRamp(level, x, z) > 0.0);
    }

    /** Pure form of {@link #bandRuleAt}. */
    static Rule bandRule(boolean endBand, BooleanSupplier upsideDown, BooleanSupplier spheres) {
        if (endBand) return Rule.END_NATIVES;
        if (upsideDown.getAsBoolean() || spheres.getAsBoolean()) return Rule.NOTHING;
        return Rule.OPEN;
    }
}
