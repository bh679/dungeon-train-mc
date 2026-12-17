package games.brennan.dungeontrain.perks.compat;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.neoforged.fml.ModList;

/**
 * Turns a player into a Dungeon Totems form for a while: the Throwables egg's chicken. It gives them
 * the Morphing totem's Morphed curse for the time and sets the form; when the curse runs out Dungeon
 * Totems' own expiry handler turns them back ({@code MorphEvents#onEffectExpired}).
 *
 * <p>The only hard references to Dungeon Totems' morph engine live in {@link Hard}, reached only when
 * the mod is loaded, and every call catches {@link Throwable}: {@code Morphs.setForm} and the Morphed
 * effect are not its public API (both exist since the 0.14.0 floor).</p>
 */
public final class DungeonTotemsMorphBridge {

    private static final Logger LOGGER = LogUtils.getLogger();
    private DungeonTotemsMorphBridge() {}

    /**
     * Morphs {@code player} into {@code form} for {@code ticks}. Does nothing, and returns false, when
     * Dungeon Totems is absent or they are already Morphed or Zombified, so a totem's curse is never cut short.
     */
    public static boolean morphFor(ServerPlayer player, EntityType<?> form, int ticks) {
        if (ticks <= 0 || !ModList.get().isLoaded("dungeontotems")) return false;
        try {
            return Hard.morphFor(player, form, ticks);
        } catch (Throwable t) {
            LOGGER.warn("Dungeon Totems morph failed for {}", player.getScoreboardName(), t);
            return false;
        }
    }

    private static final class Hard {
        static boolean morphFor(ServerPlayer player, EntityType<?> form, int ticks) {
            var morphed = games.brennan.dungeontotems.registry.TotemRegistries.MORPHED;
            var zombified = games.brennan.dungeontotems.registry.TotemRegistries.ZOMBIFIED;
            if (player.hasEffect(morphed) || player.hasEffect(zombified)) return false;
            player.addEffect(new net.minecraft.world.effect.MobEffectInstance(morphed, ticks, 0));
            games.brennan.dungeontotems.morph.Morphs.setForm(player, form);
            return true;
        }
    }
}
