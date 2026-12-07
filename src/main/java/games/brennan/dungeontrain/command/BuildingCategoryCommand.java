package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.building.BuildingCategories;
import games.brennan.dungeontrain.building.BuildingCategory;
import games.brennan.dungeontrain.building.BuildingCategorySettings;
import games.brennan.dungeontrain.building.BuildingDensity;
import games.brennan.dungeontrain.building.BuildingMeta;
import games.brennan.dungeontrain.building.BuildingRegistry;
import games.brennan.dungeontrain.editor.EditorDevMode;
import games.brennan.dungeontrain.worldgen.TrainPhase;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.Locale;

/**
 * {@code /dungeontrain editor buildings category …} and {@code … band …}: the player's building categories
 * and each band's building density ({@link BuildingCategories}).
 *
 * <ul>
 *   <li>{@code category new <name>} — a new tab, in the bands Buildings uses.</li>
 *   <li>{@code category rename <id> <name>} — a category you made gets a new name.</li>
 *   <li>{@code category delete <id>} — a category you made goes; its buildings move to Buildings.</li>
 *   <li>{@code category band <id> <band> on|off} — which bands its buildings may start in.</li>
 *   <li>{@code category set <building> <id>} — move a building into a category.</li>
 *   <li>{@code band <band> inc|dec|<step>} — how thickly buildings stand in a band.</li>
 * </ul>
 *
 * <p>Changes apply to chunks generated afterwards; the start veto's memo keys on the settings' version.</p>
 */
final class BuildingCategoryCommand {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final SuggestionProvider<CommandSourceStack> CATEGORIES = (ctx, b) ->
        SharedSuggestionProvider.suggest(BuildingCategories.settings().categories().stream().map(BuildingCategory::id), b);

    private static final SuggestionProvider<CommandSourceStack> OWN_CATEGORIES = (ctx, b) ->
        SharedSuggestionProvider.suggest(BuildingCategories.settings().categories().stream().map(BuildingCategory::id)
            .filter(id -> !BuildingCategorySettings.isBuiltIn(id)), b);

    private static final SuggestionProvider<CommandSourceStack> BANDS = (ctx, b) ->
        SharedSuggestionProvider.suggest(BuildingCategorySettings.HOSTABLE.stream().map(TrainPhase::token), b);

    private static final SuggestionProvider<CommandSourceStack> BUILDINGS = (ctx, b) ->
        SharedSuggestionProvider.suggest(BuildingRegistry.names(), b);

    private static final SuggestionProvider<CommandSourceStack> STEPS = (ctx, b) ->
        SharedSuggestionProvider.suggest(java.util.Arrays.stream(BuildingDensity.values()).map(BuildingDensity::token), b);

    private BuildingCategoryCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> category() {
        return Commands.literal("category")
            .then(Commands.literal("new")
                .then(Commands.argument("name", StringArgumentType.greedyString())
                    .executes(ctx -> create(ctx.getSource(), StringArgumentType.getString(ctx, "name")))))
            .then(Commands.literal("rename")
                .then(Commands.argument("id", StringArgumentType.word()).suggests(OWN_CATEGORIES)
                    .then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(ctx -> rename(ctx.getSource(), StringArgumentType.getString(ctx, "id"),
                            StringArgumentType.getString(ctx, "name"))))))
            .then(Commands.literal("delete")
                .then(Commands.argument("id", StringArgumentType.word()).suggests(OWN_CATEGORIES)
                    .executes(ctx -> delete(ctx.getSource(), StringArgumentType.getString(ctx, "id")))))
            .then(Commands.literal("band")
                .then(Commands.argument("id", StringArgumentType.word()).suggests(CATEGORIES)
                    .then(Commands.argument("band", StringArgumentType.word()).suggests(BANDS)
                        .then(Commands.literal("on").executes(ctx -> band(ctx.getSource(),
                            StringArgumentType.getString(ctx, "id"), StringArgumentType.getString(ctx, "band"), true)))
                        .then(Commands.literal("off").executes(ctx -> band(ctx.getSource(),
                            StringArgumentType.getString(ctx, "id"), StringArgumentType.getString(ctx, "band"), false))))))
            .then(Commands.literal("set")
                .then(Commands.argument("building", StringArgumentType.word()).suggests(BUILDINGS)
                    .then(Commands.argument("id", StringArgumentType.word()).suggests(CATEGORIES)
                        .executes(ctx -> set(ctx.getSource(), StringArgumentType.getString(ctx, "building"),
                            StringArgumentType.getString(ctx, "id"))))));
    }

    static LiteralArgumentBuilder<CommandSourceStack> band() {
        return Commands.literal("band")
            .then(Commands.argument("band", StringArgumentType.word()).suggests(BANDS)
                .then(Commands.literal("inc").executes(ctx -> density(ctx.getSource(),
                    StringArgumentType.getString(ctx, "band"), +1, null)))
                .then(Commands.literal("dec").executes(ctx -> density(ctx.getSource(),
                    StringArgumentType.getString(ctx, "band"), -1, null)))
                .then(Commands.argument("step", StringArgumentType.word()).suggests(STEPS)
                    .executes(ctx -> density(ctx.getSource(), StringArgumentType.getString(ctx, "band"), 0,
                        StringArgumentType.getString(ctx, "step")))));
    }

    // ---- handlers ----

    private static int create(CommandSourceStack source, String rawName) {
        BuildingCategorySettings s = BuildingCategories.settings();
        String name = rawName.strip();
        String base = BuildingCategory.idFrom(name);
        if (base.isEmpty()) return fail(source, "A category name needs a letter or digit.");
        if (name.length() > BuildingCategory.MAX_NAME_LENGTH) {
            return fail(source, "Category names are at most " + BuildingCategory.MAX_NAME_LENGTH + " characters.");
        }
        if (nameTaken(s, name, null)) return fail(source, "There is already a category called " + name + ".");
        String id = freeId(s, base);
        BuildingCategory created = new BuildingCategory(id, name,
            s.find(BuildingCategorySettings.BUILDINGS_ID).map(BuildingCategory::bandMask)
                .orElse(BuildingCategorySettings.DEFAULT_MASK));
        return save(source, s.with(created), "Made category " + name + ". Move buildings into it from their sheet.");
    }

    private static int rename(CommandSourceStack source, String id, String rawName) {
        BuildingCategorySettings s = BuildingCategories.settings();
        if (BuildingCategorySettings.isBuiltIn(id)) return fail(source, "The built-in categories keep their names.");
        BuildingCategory c = s.find(id).orElse(null);
        if (c == null) return fail(source, "No category " + id + ".");
        String name = rawName.strip();
        if (BuildingCategory.idFrom(name).isEmpty()) return fail(source, "A category name needs a letter or digit.");
        if (name.length() > BuildingCategory.MAX_NAME_LENGTH) {
            return fail(source, "Category names are at most " + BuildingCategory.MAX_NAME_LENGTH + " characters.");
        }
        if (nameTaken(s, name, id)) return fail(source, "There is already a category called " + name + ".");
        return save(source, s.with(c.withName(name)), "Renamed to " + name + ".");
    }

    private static int delete(CommandSourceStack source, String id) {
        BuildingCategorySettings s = BuildingCategories.settings();
        if (BuildingCategorySettings.isBuiltIn(id)) return fail(source, "The built-in categories can't be deleted.");
        BuildingCategory c = s.find(id).orElse(null);
        if (c == null) return fail(source, "No category " + id + ".");
        int moved = 0;
        try {
            for (String name : BuildingRegistry.names()) {
                BuildingMeta meta = BuildingMeta.load(name);
                if (!id.equals(meta.category())) continue;
                BuildingMeta.save(name, meta.withCategory(BuildingCategorySettings.BUILDINGS_ID), EditorDevMode.isEnabled());
                moved++;
            }
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Moving buildings out of category {} failed", id, e);
            return fail(source, "Couldn't move its buildings: " + e.getMessage());
        }
        BuildingCategories.invalidateBuildings();
        int n = moved;
        return save(source, s.without(id), "Deleted " + c.name() + (n == 0 ? "." : "; " + n + " building"
            + (n == 1 ? "" : "s") + " moved to Buildings."));
    }

    private static int band(CommandSourceStack source, String id, String bandToken, boolean on) {
        BuildingCategorySettings s = BuildingCategories.settings();
        BuildingCategory c = s.find(id).orElse(null);
        if (c == null) return fail(source, "No category " + id + ".");
        TrainPhase band = hostable(bandToken);
        if (band == null) return fail(source, "Buildings can't stand in " + bandToken + ".");
        return save(source, s.with(c.withBand(band, on)),
            c.name() + (on ? " now builds in " : " no longer builds in ") + band.displayName() + ".");
    }

    private static int set(CommandSourceStack source, String building, String id) {
        if (!BuildingRegistry.contains(building)) return fail(source, "No building named " + building + ".");
        BuildingCategorySettings s = BuildingCategories.settings();
        if (BuildingCategorySettings.LOST_CITY_ID.equals(id)) {
            return fail(source, "The Lost City category holds the Lost Cities mod's buildings only.");
        }
        BuildingCategory c = s.find(id).orElse(null);
        if (c == null) return fail(source, "No category " + id + ".");
        try {
            BuildingMeta.save(building, BuildingMeta.load(building).withCategory(id), EditorDevMode.isEnabled());
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Moving building {} to category {} failed", building, id, e);
            return fail(source, "Couldn't move it: " + e.getMessage());
        }
        BuildingCategories.invalidateBuildings();
        source.sendSuccess(() -> Component.literal("'" + building + "' is in " + c.name() + "."), false);
        pushRoster(source);
        return 1;
    }

    private static int density(CommandSourceStack source, String bandToken, int step, String stepToken) {
        BuildingCategorySettings s = BuildingCategories.settings();
        TrainPhase band = hostable(bandToken);
        if (band == null) return fail(source, "Buildings can't stand in " + bandToken + ".");
        BuildingDensity now = s.densityOf(band);
        BuildingDensity next;
        if (stepToken != null) {
            next = BuildingDensity.byToken(stepToken);
            if (next == null) return fail(source, "Steps are sprinkle, scattered, village, town and city.");
        } else {
            next = step > 0 ? now.next() : now.previous();
        }
        return save(source, s.withDensity(band, next), band.displayName() + " density: "
            + next.token() + " (" + Math.round(next.share() * 1000) / 10.0 + "% of building spots).");
    }

    // ---- helpers ----

    private static TrainPhase hostable(String token) {
        TrainPhase band = TrainPhase.byToken(token);
        return band != null && BuildingCategorySettings.HOSTABLE.contains(band) ? band : null;
    }

    /** True when another category (not {@code exceptId}) already goes by {@code name}, case ignored. */
    static boolean nameTaken(BuildingCategorySettings s, String name, String exceptId) {
        String n = name.toLowerCase(Locale.ROOT);
        for (BuildingCategory c : s.categories()) {
            if (c.id().equals(exceptId)) continue;
            if (c.name().toLowerCase(Locale.ROOT).equals(n)) return true;
        }
        return false;
    }

    /** {@code base}, or {@code base_2}, {@code base_3}… whichever no category has. */
    static String freeId(BuildingCategorySettings s, String base) {
        if (s.find(base).isEmpty()) return base;
        for (int i = 2; ; i++) {
            String suffix = "_" + i;
            String id = (base.length() + suffix.length() > 32 ? base.substring(0, 32 - suffix.length()) : base) + suffix;
            if (s.find(id).isEmpty()) return id;
        }
    }

    private static int save(CommandSourceStack source, BuildingCategorySettings next, String message) {
        try {
            BuildingCategories.update(next, EditorDevMode.isEnabled());
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Building categories save failed", e);
            return fail(source, "Save failed: " + e.getMessage());
        }
        source.sendSuccess(() -> Component.literal(message), false);
        pushRoster(source);
        return 1;
    }

    /**
     * Send the caller the roster again, so an open category or Bands menu shows the change at once —
     * a band toggle or density step changes nothing the type menus' own refresh watches.
     */
    private static void pushRoster(CommandSourceStack source) {
        if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player
                && player.hasPermissions(2)) {
            games.brennan.dungeontrain.net.EditorRosterRequestPacket.sendRoster(player);
        }
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message).withStyle(ChatFormatting.RED));
        return 0;
    }
}
