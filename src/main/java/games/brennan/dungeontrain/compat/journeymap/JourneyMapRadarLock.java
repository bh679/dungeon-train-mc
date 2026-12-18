package games.brennan.dungeontrain.compat.journeymap;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.cheat.JourneyMapRadarIntegrity;
import journeymap.common.network.model.ServerPropertyType;
import journeymap.common.properties.DefaultDimensionProperties;
import journeymap.common.properties.DimensionProperties;
import journeymap.common.properties.GlobalProperties;
import journeymap.common.properties.PermissionProperties;
import journeymap.common.properties.PropertiesManager;
import journeymap.common.properties.ServerOption;
import journeymap.common.util.PermissionsManager;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The part of the radar lock that reads and writes JourneyMap's own server settings — see
 * {@link JourneyMapRadarIntegrity} for the rules. Compiles against JourneyMap (compile-only, never
 * shipped), so it is reached only when JourneyMap is installed: from the {@code mixin/journeymap}
 * mixins, which {@code JourneyMapMixinPlugin} applies only then, and from
 * {@link JourneyMapRadarIntegrity} behind {@link JourneyMapRadarIntegrity#isJourneyMapLoaded()}.
 *
 * <p>"Radar on" is one rule in one place ({@link #radarOn}, {@link #globalRadarOn},
 * {@link #dimensionRadarOn}) for the load lock, the server's save guard and the client's question.
 * Ops-only counts as on: in singleplayer the world's owner is an op.</p>
 */
public final class JourneyMapRadarLock {

    private static final Logger LOGGER = LogUtils.getLogger();

    private JourneyMapRadarLock() {}

    /** The radar switch of a settings group is anything but None. */
    public static boolean radarOn(PermissionProperties props) {
        return value(props.radarEnabled) != ServerOption.NONE;
    }

    /** Global settings: the radar, or the world-wide player radar, is on. */
    public static boolean globalRadarOn(GlobalProperties props) {
        return radarOn(props) || value(props.worldPlayerRadar) != ServerOption.NONE;
    }

    /** Default-dimension settings count only when they are switched on to override the global ones. */
    public static boolean defaultDimensionRadarOn(DefaultDimensionProperties props) {
        return Boolean.TRUE.equals(value(props.enabled)) && radarOn(props);
    }

    /** A dimension's settings count only when they are switched on to override the global ones. */
    public static boolean dimensionRadarOn(DimensionProperties props) {
        return Boolean.TRUE.equals(value(props.enabled)) && radarOn(props);
    }

    /** Set every radar switch of these settings to None. True if anything changed. */
    public static boolean forceOff(PermissionProperties props) {
        boolean changed = setNone(props.radarEnabled);
        if (props instanceof GlobalProperties global) {
            changed |= setNone(global.worldPlayerRadar);
        }
        return changed;
    }

    private static boolean setNone(Object field) {
        if (value(field) == ServerOption.NONE) return false;
        try {
            field.getClass().getMethod("set", Object.class).invoke(field, ServerOption.NONE);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("JourneyMap setting could not be set", e);
        }
        return true;
    }

    /**
     * A JourneyMap setting's value. Read reflectively: its field types implement JourneyMap's API
     * interfaces, which ship nested inside JourneyMap's jar and so aren't on DT's compile classpath.
     */
    private static Object value(Object field) {
        try {
            return field.getClass().getMethod("get").invoke(field);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("JourneyMap setting could not be read", e);
        }
    }

    /**
     * Hold the radar off in JourneyMap's loaded server settings, unless this world said yes.
     * True when the settings could be read (the lock is active, or deliberately off).
     */
    public static boolean enforce() {
        if (JourneyMapRadarIntegrity.isRadarAllowed()) return true;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return false;
        try {
            PropertiesManager manager = PropertiesManager.getInstance();
            forceOffAndSave(manager.getGlobalProperties(), "global");
            forceOffAndSave(manager.getDefaultDimensionProperties(), "default dimension");
            for (ResourceKey<Level> key : server.levelKeys()) {
                forceOffAndSave(manager.getDimProperties(key), key.location().toString());
            }
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not hold JourneyMap's entity radar off: {}", t.toString());
            return false;
        }
    }

    private static void forceOffAndSave(@Nullable PermissionProperties props, String which) {
        if (props == null || !forceOff(props)) return;
        props.save();
        LOGGER.info("[DungeonTrain] JourneyMap entity radar ({}) set to None.", which);
    }

    /**
     * The server's save guard. {@code json} is a settings group a player sent from the Server Admin
     * screen. Returns it with the radar switched off when it turns the radar on and is not allowed
     * ({@link JourneyMapRadarIntegrity#allowRadarSave}), or {@code null} to apply it unchanged.
     */
    @Nullable
    public static String guardSave(ServerPlayer player, int type, String json, String dimension) {
        PermissionProperties incoming = parse(type, json, dimension);
        if (incoming == null || !turnsRadarOn(incoming)) return null;
        if (JourneyMapRadarIntegrity.allowRadarSave(player)) return null;
        forceOff(incoming);
        LOGGER.info("[DungeonTrain] {} saved JourneyMap settings with entity radar on, unasked — kept at None.",
            player.getGameProfile().getName());
        return incoming.toJsonString(false);
    }

    private static boolean turnsRadarOn(PermissionProperties props) {
        if (props instanceof GlobalProperties global) return globalRadarOn(global);
        if (props instanceof DefaultDimensionProperties def) return defaultDimensionRadarOn(def);
        if (props instanceof DimensionProperties dim) return dimensionRadarOn(dim);
        return false;
    }

    /** A fresh settings object of the sent group's type, filled from its JSON; null for add-on groups. */
    @Nullable
    private static PermissionProperties parse(int type, String json, String dimension) {
        try {
            ServerPropertyType kind = ServerPropertyType.getFromType(type);
            if (kind == null) return null;
            PermissionProperties props = switch (kind) {
                case GLOBAL -> new GlobalProperties();
                case DEFAULT -> new DefaultDimensionProperties();
                case DIMENSION -> new DimensionProperties(dimension);
                default -> null;
            };
            if (props == null) return null;
            return props.load(json, false);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not read JourneyMap settings being saved: {}", t.toString());
            return null;
        }
    }

    /**
     * Who may turn the radar on: whoever JourneyMap lets change its server settings. JourneyMap's
     * {@code canServerAdmin} is false for a singleplayer world's owner (its save handler lets them
     * through because the server runs in the client), so the owner is accepted here too. A LAN guest
     * is not: their radar-on save is held at None.
     */
    public static boolean canServerAdmin(ServerPlayer player) {
        if (!player.server.isDedicatedServer() && player.server.isSingleplayerOwner(player.getGameProfile())) {
            return true;
        }
        try {
            return PermissionsManager.getInstance().canServerAdmin(player);
        } catch (Throwable t) {
            return false;
        }
    }
}
