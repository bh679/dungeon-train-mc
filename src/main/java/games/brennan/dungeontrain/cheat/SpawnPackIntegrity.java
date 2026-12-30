package games.brennan.dungeontrain.cheat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.Resource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A data pack added to the world that changes which mobs spawn, or how often, puts the world in
 * <b>Free Play</b> for good, through {@link WorldSettingsIntegrity#markEasierModSetting}.
 *
 * <p>{@code /datapack} already does that by being a command. This covers a pack dropped into the
 * world's folder or picked on the Create World screen, which runs no command at all.</p>
 *
 * <p>Read from the server's own loaded resources, so pack order and overlay folders are already
 * settled, and only where the added pack's copy is the one in use. Checked once per start: the game
 * reads all of these files only then. Packs inside mod jars never count, and neither does a pack
 * holding translations, recipes, loot or features.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class SpawnPackIntegrity {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The kinds of data file that decide spawning, by the folder they sit in under {@code data/<namespace>/}. */
    enum Kind {
        BIOME("worldgen/biome"),
        STRUCTURE("worldgen/structure"),
        BIOME_MODIFIER("neoforge/biome_modifier"),
        STRUCTURE_MODIFIER("neoforge/structure_modifier");

        final String folder;

        Kind(String folder) {
            this.folder = folder;
        }
    }

    /** Modifier types that cannot touch spawning. Anything else, a mod's own type included, counts. */
    private static final Set<String> SPAWNLESS_MODIFIERS = Set.of(
        "neoforge:none", "neoforge:add_features", "neoforge:remove_features",
        "neoforge:add_carvers", "neoforge:remove_carvers");

    private SpawnPackIntegrity() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        ServerLevel overworld = server.overworld();
        if (overworld == null || WorldSettingsIntegrity.isWorldFreePlay()
                || WorldSettingsIntegrity.isQuietWorld(overworld)) {
            return;
        }
        try {
            find(server).ifPresent(pack ->
                WorldSettingsIntegrity.markEasierModSetting(server, "mob spawns (data pack " + pack + ")"));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Added data packs could not be checked for spawn changes", e);
        }
    }

    /** The first added pack found changing spawns, by the name the player gave it. */
    private static Optional<String> find(MinecraftServer server) {
        Map<String, String> added = server.getPackRepository().getSelectedPacks().stream()
            .filter(pack -> pack.getPackSource() == PackSource.WORLD)
            .collect(Collectors.toMap(Pack::getId, pack -> displayName(pack.getId())));
        if (added.isEmpty()) return Optional.empty();
        for (Kind kind : Kind.values()) {
            Map<ResourceLocation, List<Resource>> files = server.getResourceManager()
                .listResourceStacks(kind.folder, id -> id.getPath().endsWith(".json"));
            for (Map.Entry<ResourceLocation, List<Resource>> file : files.entrySet()) {
                List<Resource> copies = file.getValue(); // lowest priority first
                Resource used = copies.get(copies.size() - 1);
                if (!added.containsKey(used.sourcePackId())) continue;
                Resource shipped = copies.reversed().stream()
                    .filter(copy -> !added.containsKey(copy.sourcePackId())).findFirst().orElse(null);
                if (changesSpawns(kind, read(file.getKey(), used), shipped != null, read(file.getKey(), shipped))) {
                    LOGGER.info("[DungeonTrain] Data pack {} changes mob spawns: {}", used.sourcePackId(), file.getKey());
                    return Optional.of(added.get(used.sourcePackId()));
                }
            }
        }
        return Optional.empty();
    }

    /** {@code file/My Pack.zip} as the player knows it: {@code My Pack.zip}. */
    static String displayName(String packId) {
        return packId.startsWith("file/") ? packId.substring("file/".length()) : packId;
    }

    /** The file's JSON, or null (logged) when it can't be read: an unreadable file is not counted. */
    @Nullable
    private static JsonElement read(ResourceLocation id, @Nullable Resource resource) {
        if (resource == null) return null;
        try (Reader reader = resource.openAsReader()) {
            return JsonParser.parseReader(reader);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] {} in {} could not be read: {}", id, resource.sourcePackId(), e.toString());
            return null;
        }
    }

    /**
     * Pure: does this file change spawning?
     *
     * @param json     the added pack's file; null when unreadable, which never counts
     * @param replaces whether the game ships a file of the same name, which this one switches off
     * @param shipped  that shipped file; an identical copy changes nothing
     */
    static boolean changesSpawns(Kind kind, @Nullable JsonElement json, boolean replaces, @Nullable JsonElement shipped) {
        if (json == null || !json.isJsonObject()) return false;
        if (replaces) return !json.equals(shipped);
        JsonObject file = json.getAsJsonObject();
        return switch (kind) {
            case BIOME -> true; // a biome file is its own spawn list
            case STRUCTURE -> file.get("spawn_overrides") instanceof JsonObject overrides && !overrides.isEmpty();
            case BIOME_MODIFIER, STRUCTURE_MODIFIER -> !SPAWNLESS_MODIFIERS.contains(modifierType(file));
        };
    }

    private static String modifierType(JsonObject file) {
        JsonElement type = file.get("type");
        if (type == null || !type.isJsonPrimitive()) return "";
        ResourceLocation id = ResourceLocation.tryParse(type.getAsString());
        return id == null ? "" : id.toString();
    }
}
