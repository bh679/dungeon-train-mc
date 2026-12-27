package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.player.PlayerLifeRecord;
import games.brennan.playermob.player.PlayerLifeStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * Credits conduct <em>into</em> PlayerMob's per-life record, and carries that record across a nap — the only bridge in this package that
 * runs that way round. Every other one ({@link PlayerMobSocialBridge}, {@link PlayerMobSpawnBridge},
 * {@link FreePlayBridge}) installs an observer and waits to be told something; this one does the
 * telling.
 *
 * <p>PlayerMob distils a completed life into the two traits its echo is born with
 * ({@code PlayerLifeRecord.toTraits()}), so anything credited here changes how that player's echo
 * behaves when it comes back. The tally is a world {@code SavedData} and never leaves the machine,
 * which is why the callers do not gate on network consent.</p>
 *
 * <p>Unlike the seams in {@code playermob.compat}, {@code PlayerLifeStore} is ordinary public API
 * with no stability promise, so each entry point is guarded twice: {@code ModList.isLoaded} for a
 * missing mod, and {@code catch (Throwable)} for a build whose shape has moved underneath us. A
 * PlayerMob that no longer offers a signal must cost a player their credit, not their world.</p>
 */
public final class PlayerMobLifeBridge {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Logged once per session — a broken seam would otherwise repeat on every block placed. */
    private static boolean warned = false;

    private PlayerMobLifeBridge() {}

    /**
     * Record one act of sabotage against a build somebody made by hand. PlayerMob weighs these
     * into Fight/Flight on a capped term of their own, so a few raise the player's next echo and
     * a demolition does not saturate it.
     */
    public static void creditSabotage(ServerPlayer player) {
        if (!ModList.get().isLoaded("playermob")) return;
        try {
            PlayerLifeStore.record(player, PlayerLifeRecord.Signal.SABOTAGE, 1.0F);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOGGER.warn("[DungeonTrain] Could not credit sabotage to PlayerMob — "
                        + "echoes will not read it this session.", t);
            }
        }
    }

    /**
     * Record kindness for leaving something of worth in a drifting carriage's storage — a gift to
     * whoever rides it next. Credited as PlayerMob's {@code GIFT} signal, whose magnitude is the
     * kindness itself, so it moves the echo's Friendliness exactly as a gift to a PlayerMob does.
     * {@code DriftGenerosity} has already sized and capped it.
     */
    public static void creditGenerosity(ServerPlayer player, float kindness) {
        if (kindness <= 0.0F) return;
        if (!ModList.get().isLoaded("playermob")) return;
        try {
            PlayerLifeStore.record(player, PlayerLifeRecord.Signal.GIFT, kindness);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOGGER.warn("[DungeonTrain] Could not credit generosity to PlayerMob — "
                        + "echoes will not read it this session.", t);
            }
        }
    }

    /**
     * {@code player}'s life so far as PlayerMob records it, for a nap to carry ({@link EchoLifeCarry});
     * empty when there is none or it can't be read.
     */
    public static CompoundTag exportLife(ServerPlayer player) {
        if (!ModList.get().isLoaded("playermob")) return new CompoundTag();
        try {
            ServerLevel overworld = player.server.overworld();
            CompoundTag saved = PlayerLifeStore.get(overworld).save(new CompoundTag(), player.registryAccess());
            return EchoLifeCarry.export(saved, player.getUUID(), overworld.getGameTime());
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not read {}'s life from PlayerMob: their echo will only know "
                    + "what they do after the nap", player.getName().getString(), t);
            return new CompoundTag();
        }
    }

    /**
     * Puts a nap's {@link #exportLife} back as {@code owner}'s life in this world, in place of any they
     * have here. Other players' lives are kept. An empty {@code life} changes nothing.
     */
    public static void restoreLife(ServerLevel overworld, UUID owner, CompoundTag life) {
        if (life.isEmpty() || !ModList.get().isLoaded("playermob")) return;
        try {
            CompoundTag here = PlayerLifeStore.get(overworld).save(new CompoundTag(), overworld.registryAccess());
            PlayerLifeStore merged = PlayerLifeStore.load(EchoLifeCarry.merge(here, owner, life), overworld.registryAccess());
            merged.setDirty();
            overworld.getDataStorage().set(EchoLifeCarry.DATA_NAME, merged);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not give PlayerMob the life of {} back after a nap: their echo "
                    + "will only know what they do from here", owner, t);
        }
    }
}
