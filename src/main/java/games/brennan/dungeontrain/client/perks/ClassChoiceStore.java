package games.brennan.dungeontrain.client.perks;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The classes each player has hidden in the perks menu, kept on this computer like the web page keeps
 * them per viewer: {@code config/dungeontrain/perks-classes.json}, player UUID to hidden class ids.
 * A player with no entry has never chosen: the menu starts them with every class hidden, so the first
 * time anyone sees the menu (on death included) no class is selected. A player with no perk unlocked
 * yet starts with every class hidden even when this computer saved a choice (another world, say).
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ClassChoiceStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new Gson();

    /** The file, read once per world (primed off the render thread at login) and kept in step by {@link #save}. */
    private static final ClassChoiceCache CACHE = new ClassChoiceCache(ClassChoiceStore::readFile);

    private ClassChoiceStore() {}

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        CACHE.clear();
        Util.ioPool().execute(CACHE::prime);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        CACHE.clear();
    }

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("dungeontrain").resolve("perks-classes.json");
    }

    private static JsonObject readAll() {
        Path f = file();
        if (!Files.exists(f)) return new JsonObject();
        try {
            JsonElement e = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8));
            return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("[DungeonTrain] perks class choice unreadable, starting fresh: {}", ex.toString());
            return new JsonObject();
        }
    }

    private static Map<String, Set<String>> readFile() {
        Map<String, Set<String>> out = new HashMap<>();
        readAll().entrySet().forEach(en -> {
            if (!en.getValue().isJsonArray()) return;
            Set<String> ids = new LinkedHashSet<>();
            en.getValue().getAsJsonArray().forEach(x -> ids.add(x.getAsString()));
            out.put(en.getKey(), Set.copyOf(ids));
        });
        return out;
    }

    /** The hidden classes this player chose, or empty when they never have. Reads the file the first time. */
    static Optional<Set<String>> load(UUID player) {
        return CACHE.get(player.toString());
    }

    /** As {@link #load} but never touches the disk: for the render thread. */
    static ClassChoiceCache.Peek peek(UUID player) {
        return CACHE.peek(player.toString());
    }

    static void save(UUID player, Set<String> hidden) {
        JsonObject all = new JsonObject();
        CACHE.put(player.toString(), hidden).forEach((id, set) -> {
            JsonArray arr = new JsonArray();
            set.stream().sorted().forEach(arr::add);
            all.add(id, arr);
        });
        Path f = file();
        try {
            Files.createDirectories(f.getParent());
            Files.writeString(f, GSON.toJson(all), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            LOGGER.warn("[DungeonTrain] could not save the perks class choice: {}", ex.toString());
        }
    }
}
