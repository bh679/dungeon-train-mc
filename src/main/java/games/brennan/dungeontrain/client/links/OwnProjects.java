package games.brennan.dungeontrain.client.links;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Our own mod and modpack pages on CurseForge and Modrinth, from {@code own_projects.json}: the only pages
 * on those sites {@link OwnAddresses} finds. A new mod of ours adds its line there (docs/guides/newmod.md).
 */
public final class OwnProjects {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String RESOURCE = "/assets/dungeontrain/own_projects.json";
    private static final Set<String> MODRINTH_KINDS = Set.of("mod", "modpack", "project");

    private record Listing(Set<String> slugs, Set<String> ids) {
        static final Listing NONE = new Listing(Set.of(), Set.of());

        static Listing of(JsonArray projects) {
            Set<String> slugs = new HashSet<>();
            Set<String> ids = new HashSet<>();
            for (JsonElement e : projects) {
                slugs.add(e.getAsJsonObject().get("slug").getAsString());
                ids.add(e.getAsJsonObject().get("id").getAsString());
            }
            return new Listing(Set.copyOf(slugs), Set.copyOf(ids));
        }

        boolean hasSlug(String segment) {
            return slugs.contains(segment.toLowerCase(Locale.ROOT));
        }
    }

    private record Projects(Listing curseForgeMods, Listing curseForgePacks, Listing modrinth) {}

    private static final Projects PROJECTS = load();

    private OwnProjects() {}

    /** Whether CurseForge path {@code segments} is one of our projects, or a page under it. */
    static boolean curseForge(List<String> segments) {
        if (segments.size() >= 2 && segments.get(0).equals("projects")) {
            String id = segments.get(1);
            return PROJECTS.curseForgeMods().ids().contains(id) || PROJECTS.curseForgePacks().ids().contains(id);
        }
        if (segments.size() < 3 || !segments.get(0).equals("minecraft")) return false;
        return switch (segments.get(1)) {
            case "mc-mods" -> PROJECTS.curseForgeMods().hasSlug(segments.get(2));
            case "modpacks" -> PROJECTS.curseForgePacks().hasSlug(segments.get(2));
            default -> false;
        };
    }

    /** Whether Modrinth path {@code segments} is one of our projects, or a page under it. */
    static boolean modrinth(List<String> segments) {
        if (segments.size() < 2 || !MODRINTH_KINDS.contains(segments.get(0))) return false;
        return PROJECTS.modrinth().hasSlug(segments.get(1)) || PROJECTS.modrinth().ids().contains(segments.get(1));
    }

    private static Projects load() {
        try (InputStream in = OwnProjects.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IOException("missing from the jar");
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                JsonObject cf = root.getAsJsonObject("curseforge");
                return new Projects(Listing.of(cf.getAsJsonArray("mods")), Listing.of(cf.getAsJsonArray("modpacks")),
                    Listing.of(root.getAsJsonArray("modrinth")));
            }
        } catch (IOException | RuntimeException e) {
            // Chat still works; our mod pages just stay plain text.
            LOGGER.error("[DungeonTrain] Could not read {}", RESOURCE, e);
            return new Projects(Listing.NONE, Listing.NONE, Listing.NONE);
        }
    }
}
