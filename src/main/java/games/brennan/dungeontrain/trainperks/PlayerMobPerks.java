package games.brennan.dungeontrain.trainperks;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerkRegistry;
import games.brennan.dungeonperks.perks.PerkTreeLoader;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeonperks.perks.aura.AuraDef;
import games.brennan.dungeonperks.perks.aura.AuraPicks;
import games.brennan.dungeonperks.perks.aura.Auras;
import games.brennan.dungeonperks.perks.echo.EchoPerks;
import games.brennan.dungeontrain.compat.EchoIdentity;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Gives a new PlayerMob the perks a player this deep might have: a share of the apples lying on the way there
 * ({@link LikelyApples}), spent along the perk paths ({@link MobPerkRoll}): at random near the start, mostly on hearts,
 * damage and armour deep in the train. They are stored like an
 * echo's ({@link EchoPerks}), so Dungeon Perks switches them on when the mob joins the world and saves them.
 *
 * <p>An echo is never touched, even one without perks: it carries what its player died with.</p>
 */
public final class PlayerMobPerks {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Share of the apples on the way that a mob found and ate: rolled per mob between these. */
    static final float MIN_FOUND = 0.3F;
    static final float MAX_FOUND = 0.9F;

    private PlayerMobPerks() {}

    /**
     * Call once per spawn, after the mob is finalized and dressed (its hat counts) and before it joins the world.
     * Never throws.
     */
    public static void rollFor(ServerLevel level, Entity entity) {
        if (!(entity instanceof PlayerMobEntity mob)) return;
        try {
            if (!PerksGate.isOn() || EchoIdentity.sourcePlayer(mob).isPresent() || !EchoPerks.of(mob).isEmpty()) return;
            int diffLevel = DifficultyProgression.currentTier(level);
            RandomSource rng = mob.getRandom();
            int points = pointsFound(LikelyApples.pointsBy(diffLevel), rng);
            PerkRegistry.bootstrap();
            Map<String, Integer> ranks = MobPerkRoll.roll(PerkTreeLoader.get(), PerkRegistry::isBuilt, points, diffLevel,
                MobLiveArmour.wearsLiveHat(mob), rng);
            if (ranks.isEmpty()) return;
            EchoPerks.set(mob, new EchoPerks(ranks, auraPicks(ranks, rng)));
            LOGGER.debug("[DungeonTrain] PlayerMob perks: level {} points {} -> {}", diffLevel, points, ranks);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] PlayerMob perks: roll failed, the mob spawns without any", e);
        }
    }

    /** The points a mob ate of the {@code onTheWay} it passed. */
    static int pointsFound(double onTheWay, RandomSource rng) {
        return (int) Math.round(onTheWay * (MIN_FOUND + rng.nextFloat() * (MAX_FOUND - MIN_FOUND)));
    }

    /** Random effects for each aura held, as many as its rank can run. */
    private static AuraPicks auraPicks(Map<String, Integer> ranks, RandomSource rng) {
        AuraPicks picks = AuraPicks.EMPTY;
        for (AuraDef def : Auras.all()) {
            int rank = ranks.getOrDefault(def.perkId(), 0);
            if (rank <= 0) continue;
            List<ResourceLocation> pool = new ArrayList<>(def.pool());
            Util.shuffle(pool, rng);
            picks = picks.with(def.perkId(), AuraPicks.on(pool, def.ladder().shape(rank).count()));
        }
        return picks;
    }
}
