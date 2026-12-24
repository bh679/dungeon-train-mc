package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perf.SpawnCounters;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;

/**
 * Per-band ambient-spawn rules. Only affects <em>ambient</em>
 * ({@link MobSpawnType#NATURAL} / {@link MobSpawnType#CHUNK_GENERATION}) spawns in the overworld —
 * the train's own scripted spawns (PlayerMobs, carriage contents, commands, etc., which use other
 * spawn types) are never touched.
 *
 * <ul>
 *   <li><b>Disintegration/End band:</b> the world is the End, so only its natives belong — endermen, and
 *       in a BetterEnd column whatever its biome lists ({@link EndBandSpawnRules}). Every other ambient
 *       mob whose position falls in the band's world-X range is cancelled.</li>
 *   <li><b>Upside-down band:</b> the terrain is a vertical mirror — the "ground" is a ceiling with
 *       an open gap at the train — so any naturally-spawned mob has nothing to stand on and simply
 *       falls to its death. Every ambient spawn (hostile <em>and</em> passive) in the band is
 *       cancelled — as well as in its entry lead-in and exit-fade transition zones, whose terrain
 *       is the same partial/composited mirror and just as unreliable to stand on.</li>
 *   <li><b>Spheres band:</b> open void with floating spheres — a mob spawned on a sphere's cap or
 *       on the fade's crumbling ground walks or falls off into the void. Every ambient spawn across
 *       the entry fade and the core is cancelled, as in the upside-down band.</li>
 * </ul>
 *
 * <p>{@link BandSpawnListGate} applies the same rules earlier, at the spawn list, so in normal play almost
 * nothing reaches this handler. It stays for chunk-generation spawns, which never read that list.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BandMobSpawnEvents {

    private BandMobSpawnEvents() {}

    // receiveCanceled: another mod may cancel this event to skip vanilla's finishing step (Piglin Proliferation
    // does, for about half its zombified piglins). That mob still spawns, so the guard must still see it.
    @SubscribeEvent(receiveCanceled = true)
    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        MobSpawnType type = event.getSpawnType();
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.CHUNK_GENERATION) return;

        ServerLevel level = event.getLevel().getLevel();
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        int x = (int) Math.floor(event.getX());
        int z = (int) Math.floor(event.getZ());

        BandSpawnListGate.Rule rule = BandSpawnListGate.bandRuleAt(level, x, z);
        if (rule == BandSpawnListGate.Rule.OPEN) return;

        // End band: only the End's natives survive: endermen, plus a BetterEnd column's own biome list (a BoP column's lists none).
        if (rule == BandSpawnListGate.Rule.END_NATIVES) {
            BlockPos pos = BlockPos.containing(event.getX(), event.getY(), event.getZ());
            if (EndBandSpawnRules.admits(event.getEntity() instanceof EnderMan,
                    EndBandSpawnRules.isBetterEndColumn(level, x, z),
                    EndBandSpawnRules.listedByBiome(level, pos, event.getEntity().getType()))) {
                return;
            }
        }

        // Upside-down band (plus its entry lead-in and exit-fade transition zones): the mirrored /
        // partial terrain gives ambient mobs nothing to stand on, so they just fall to their death.
        // Spheres band (entry fade + core): floating spheres over open void. Both refuse every
        // natural spawn, hostile and passive.
        event.setSpawnCancelled(true);
        if (type == MobSpawnType.NATURAL) SpawnCounters.count(SpawnCounters.Step.REFUSED_BAND);
    }
}
