package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Polytone is on the whitelist for its looks (colormaps, textures, sounds, particles, GUI tweaks),
 * but a resource pack can also use it to light up the dark or thin out fog with a line of JSON:
 * a custom lightmap, {@code force_bright_lightmap}, fog distance overrides, or the colour file's
 * Blindness/Darkness fog distances. Same deal as {@link CpmScalingIntegrity}: the mod is allowed,
 * using its advantage features costs the run.
 *
 * <p>Polytone is All Rights Reserved, so nothing here touches its code. The client lists the
 * loaded resources Polytone reads ({@code client/PolytonePackScanner}) and hands the paths, with
 * each text file's contents, to {@link #offending}. Anything found is kept in {@link #findings()};
 * the integrated server marks the host's run Free Play (permanent, like a cheat command), so a
 * pack switched on mid-run costs that run. A dedicated server never sees a client's packs, the
 * same gap every client-mod check has.</p>
 *
 * <p>The list below is a deny-list of the surfaces read from Polytone 5.3.8's own managers
 * (folders are {@code <namespace>:polytone/<folder>/…}). A newer Polytone may add surfaces: check
 * its {@code content/*Manager} folder names and modifier keys when bumping the approval.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PolytonePackIntegrity {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String MOD_ID = "polytone";

    /** Resource roots the client lists: Polytone's own plus the legacy formats it also reads. */
    public static final List<String> ROOTS = List.of("polytone", "optifine", "colormatic", "vanadium");

    /**
     * Any file at all under these folders counts: custom lightmaps (brightness at every light level),
     * post-processing chains and shader modifiers (can brighten or outline anything), and coloured
     * light sources (extra light the world doesn't have).
     */
    static final List<String> WHOLE_FOLDERS = List.of(
        "polytone/lightmaps/", "optifine/lightmap", "colormatic/lightmap",
        "polytone/post_chains/", "polytone/post_shaders/", "polytone/post_targets/",
        "polytone/shader_modifiers/", "polytone/colored_lights/");

    /** Dimension modifier keys: fullbright, a custom lightmap, ambient light, fog that stays thin at night or in rain. */
    static final Set<String> DIMENSION_KEYS = Set.of("force_bright_lightmap", "lightmap", "constant_ambient_light",
        "no_night_fog_darken", "no_weather_fog_darken");

    /** Modifier folders (each with Polytone's alias), and the keys in them that change what you can see. */
    static final Map<String, Set<String>> KEYED_FOLDERS = Map.of(
        "polytone/dimension_modifiers/", DIMENSION_KEYS,
        "polytone/dimension_effects/", DIMENSION_KEYS,
        // Biome and fluid: fog distance (including underwater vision).
        "polytone/biome_modifiers/", Set.of("fog_start", "fog_end", "fog_radius", "fog_fade"),
        "polytone/biome_effects/", Set.of("fog_start", "fog_end", "fog_radius", "fog_fade"),
        "polytone/fluid_modifiers/", Set.of("fog_radius", "fog_fade"),
        "polytone/fluid_properties/", Set.of("fog_radius", "fog_fade"),
        // Blocks: see-through (can_occlude/render_type) or self-lit blocks; entities: self-lit mobs.
        "polytone/block_modifiers/", Set.of("can_occlude", "render_type", "client_light", "colored_light"),
        "polytone/block_properties/", Set.of("can_occlude", "render_type", "client_light", "colored_light"),
        "polytone/entity_modifiers/", Set.of("colored_light"));

    /** Keys in the colour file (any root, {@code colors.json} or {@code color.properties}) that thin fog. */
    static final Set<String> COLOR_FILE_KEYS = Set.of(
        "blindness_fog_distance", "darkness_fog_distance",
        "water_fog_brightening", "water_fog_brightening_time", "sky_render_distance");

    static final int CHECK_TICKS = 40;

    private static volatile List<String> findings = List.of();
    private static volatile boolean logged;

    private PolytonePackIntegrity() {}

    /** One loaded resource: its path ({@code namespace:path}), the pack it came from, and its text (null for binary). */
    public record Entry(String location, String packId, String text) {}

    /** What the last resource reload found, e.g. {@code "file/bright.zip: minecraft:polytone/lightmaps/overworld.png"}. */
    public static List<String> findings() {
        return findings;
    }

    /** Called by the client scanner after every resource reload. */
    public static void setFindings(List<String> found) {
        List<String> next = List.copyOf(found);
        if (!next.equals(findings)) logged = false;
        findings = next;
    }

    /** Pure: which of these resources use a Polytone surface that changes brightness or fog? */
    public static List<String> offending(List<Entry> entries) {
        List<String> out = new ArrayList<>();
        for (Entry e : entries) {
            if (isModOwnPack(e.packId())) continue;
            if (isOffending(pathOf(e.location()), e.text())) out.add(e.packId() + ": " + e.location());
        }
        return List.copyOf(out);
    }

    /**
     * A mod jar's own resources (and vanilla's) are not a player's pack: the mod is judged by the
     * whitelist itself. Polytone ships its GUI lightmap that way, for one. Optional packs a mod
     * offers in the pack screen are NOT skipped: switching one on is the player's choice.
     */
    static boolean isModOwnPack(String packId) {
        return packId == null || packId.equals("vanilla") || packId.equals("mod_resources") || packId.startsWith("mod/");
    }

    static boolean isOffending(String path, String text) {
        String p = path.toLowerCase(Locale.ROOT);
        for (String folder : WHOLE_FOLDERS) {
            if (p.startsWith(folder)) return true;
        }
        for (Map.Entry<String, Set<String>> keyed : KEYED_FOLDERS.entrySet()) {
            if (p.startsWith(keyed.getKey())) return hasAnyKey(text, keyed.getValue());
        }
        if (isColorFile(p)) return hasAnyKey(text, COLOR_FILE_KEYS);
        return false;
    }

    static boolean isColorFile(String path) {
        for (String root : ROOTS) {
            if (path.equals(root + "/colors.json") || path.equals(root + "/color.properties")) return true;
        }
        return false;
    }

    /**
     * Does the text set any of these keys — as a JSON key ({@code "key":}) or a properties key
     * ({@code key=} / {@code key:})? A file that can't be read (null) fails closed: it was in a
     * folder Polytone reads, and we can't show it's harmless.
     */
    static boolean hasAnyKey(String text, Set<String> keys) {
        if (text == null) return true;
        for (String key : keys) {
            Pattern json = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:");
            Pattern props = Pattern.compile("(?m)^\\s*(?:[\\w.]*\\.)?" + Pattern.quote(key) + "\\s*[=:]");
            if (json.matcher(text).find() || props.matcher(text).find()) return true;
        }
        return false;
    }

    private static String pathOf(String location) {
        int colon = location.indexOf(':');
        return colon < 0 ? location : location.substring(colon + 1);
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % CHECK_TICKS != 0) return;
        List<String> found = findings;
        if (found.isEmpty()) return;
        // The findings are this machine's client packs: they belong to the host, nobody else.
        MinecraftServer server = player.getServer();
        if (server == null || server.isDedicatedServer() || !server.isSingleplayerOwner(player.getGameProfile())) return;
        if (!logged) {
            logged = true;
            LOGGER.warn("[DungeonTrain] A resource pack uses Polytone to change brightness or fog, so this run is Free Play: {}",
                String.join(", ", found));
        }
        if (RunIntegrity.isPermanentlyCheated(player)) return;
        RunIntegrity.markCheated(player, Component.translatable("chat.dungeontrain.free_play.cause.polytone_pack"));
    }
}
