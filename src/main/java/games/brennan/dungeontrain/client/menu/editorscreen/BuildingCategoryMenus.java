package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.building.BuildingCategory;
import games.brennan.dungeontrain.building.BuildingCategorySettings;
import games.brennan.dungeontrain.building.BuildingDensity;
import games.brennan.dungeontrain.client.menu.CommandMenuEntry;
import games.brennan.dungeontrain.client.menu.MenuScreen;
import games.brennan.dungeontrain.editor.PlotCategory;
import games.brennan.dungeontrain.net.EditorRosterPacket;
import games.brennan.dungeontrain.net.EditorTypeMenusPacket;
import games.brennan.dungeontrain.worldgen.TrainPhase;

import java.util.ArrayList;
import java.util.List;

/**
 * The editor screen's building-category menus: the "+ New" prompt, a category's own settings (name,
 * bands, delete), the Bands menu (each band's density and the categories in it) and the building
 * sheet's category picker.
 *
 * <p>Every screen reads {@link EditorRosterClient#buildingCategories()} each time it is drawn, so a
 * toggle or step shows its new state as soon as the roster the command triggers comes back.</p>
 */
public final class BuildingCategoryMenus {

    static final String ROOT = "dungeontrain editor buildings";
    private static final String BUILDINGS_TYPE_NAME = "Buildings";
    private static final String LOST_CITY_TYPE_NAME = "Lost City";

    private BuildingCategoryMenus() {}

    private static BuildingCategorySettings settings() {
        return EditorRosterClient.buildingCategories();
    }

    /** The category a Buildings-page type strip stands for, or null for any other strip. */
    static BuildingCategory forStrip(EditorRosterIndex.TypeStrip strip) {
        if (strip == null) return null;
        if (strip.category() == PlotCategory.LOST_CITY) {
            return settings().find(BuildingCategorySettings.LOST_CITY_ID).orElse(null);
        }
        if (strip.category() != PlotCategory.BUILDINGS) return null;
        return forTypeName(strip.typeName());
    }

    /** The category whose tab is called {@code typeName}. */
    public static BuildingCategory forTypeName(String typeName) {
        if (BUILDINGS_TYPE_NAME.equals(typeName)) return settings().find(BuildingCategorySettings.BUILDINGS_ID).orElse(null);
        if (LOST_CITY_TYPE_NAME.equals(typeName)) return settings().find(BuildingCategorySettings.LOST_CITY_ID).orElse(null);
        for (BuildingCategory c : settings().categories()) {
            if (!BuildingCategorySettings.isBuiltIn(c.id()) && c.name().equals(typeName)) return c;
        }
        return null;
    }

    /** The category building {@code name} sits in, read off the roster's tabs; Buildings when unknown. */
    static BuildingCategory ofBuilding(String name) {
        for (EditorRosterPacket.Group g : EditorRosterClient.index().groups()) {
            if (!PlotCategory.BUILDINGS.id().equals(g.categoryId())) continue;
            for (EditorRosterPacket.Entry e : g.entries()) {
                EditorTypeMenusPacket.Variant v = e.variant();
                if (v.name().equals(name)) {
                    BuildingCategory c = forTypeName(g.typeName());
                    if (c != null) return c;
                }
            }
        }
        return settings().find(BuildingCategorySettings.BUILDINGS_ID).orElse(null);
    }

    /** The prompt that names a new category. */
    static CommandMenuEntry newCategoryPrompt() {
        return new CommandMenuEntry.TypeArg(EditorScreenLang.text(EditorScreenLang.BCAT_NEW),
            EditorScreenLang.text(EditorScreenLang.BCAT_NAME_ARG), ROOT + " category new", "", "");
    }

    /** The world-space "+ Category" pop-up: one row that takes the new category's name. */
    public static MenuScreen newCategoryScreen() {
        return new MenuScreen() {
            @Override public String title() {
                return EditorScreenLang.text(EditorScreenLang.BCAT_NEW);
            }

            @Override public List<CommandMenuEntry> entries() {
                return List.of(newCategoryPrompt());
            }
        };
    }

    /** A band's name as the sheets write it. */
    static String bandName(TrainPhase band) {
        return TemplateDataSheet.phaseName(band);
    }

    static String densityName(BuildingDensity d) {
        return EditorScreenLang.text("gui.dungeontrain.editor_screen.building_category.density." + d.token());
    }

    /** One category's settings: its name, the bands it spawns in, and Delete for one the player made. */
    public static MenuScreen categoryScreen(String id) {
        return new MenuScreen() {
            @Override public String title() {
                return settings().find(id).map(BuildingCategory::name).orElse(id);
            }

            @Override public List<CommandMenuEntry> entries() {
                BuildingCategory c = settings().find(id).orElse(null);
                List<CommandMenuEntry> out = new ArrayList<>();
                if (c == null) {
                    out.add(new CommandMenuEntry.Label("-"));
                    return out;
                }
                boolean builtIn = BuildingCategorySettings.isBuiltIn(id);
                if (builtIn) {
                    out.add(new CommandMenuEntry.Label(EditorScreenLang.text(EditorScreenLang.BCAT_BUILT_IN)));
                } else {
                    out.add(new CommandMenuEntry.TypeArg(EditorScreenLang.text(EditorScreenLang.BCAT_RENAME),
                        EditorScreenLang.text(EditorScreenLang.BCAT_NAME_ARG), ROOT + " category rename " + id, "", c.name()));
                }
                out.add(new CommandMenuEntry.Label(EditorScreenLang.text(EditorScreenLang.BCAT_SPAWNS_IN)));
                for (TrainPhase band : BuildingCategorySettings.HOSTABLE) {
                    String prefix = ROOT + " category band " + id + " " + band.token();
                    out.add(new CommandMenuEntry.Toggle(bandName(band), c.uses(band), prefix + " on", prefix + " off",
                        true, null));
                }
                if (!builtIn) {
                    out.add(new CommandMenuEntry.Run(EditorScreenLang.text(EditorScreenLang.BCAT_DELETE),
                        ROOT + " category delete " + id));
                }
                return out;
            }
        };
    }

    /** Every band a building can stand in: its density step, the categories in it, and a way into each. */
    public static MenuScreen bandsScreen() {
        return new MenuScreen() {
            @Override public String title() {
                return EditorScreenLang.text(EditorScreenLang.BCAT_BANDS);
            }

            @Override public List<CommandMenuEntry> entries() {
                BuildingCategorySettings s = settings();
                List<CommandMenuEntry> out = new ArrayList<>();
                for (TrainPhase band : BuildingCategorySettings.HOSTABLE) {
                    String prefix = ROOT + " band " + band.token();
                    out.add(new CommandMenuEntry.Cells(List.of(
                        new CommandMenuEntry.Label(bandName(band)),
                        new CommandMenuEntry.Stay("<", prefix + " dec"),
                        new CommandMenuEntry.Label(densityName(s.densityOf(band))),
                        new CommandMenuEntry.Stay(">", prefix + " inc")),
                        List.of(0.40D, 0.50D, 0.90D)));
                    List<String> users = new ArrayList<>();
                    for (BuildingCategory c : s.categories()) {
                        if (c.uses(band)) users.add(c.name());
                    }
                    out.add(new CommandMenuEntry.Label(users.isEmpty()
                        ? EditorScreenLang.text(EditorScreenLang.BCAT_UNUSED)
                        : EditorScreenLang.text(EditorScreenLang.BCAT_USED_BY, String.join(", ", users))));
                }
                for (BuildingCategory c : s.categories()) {
                    out.add(new CommandMenuEntry.DrillIn(EditorScreenLang.text(EditorScreenLang.BCAT_EDIT, c.name()),
                        categoryScreen(c.id())));
                }
                return out;
            }
        };
    }

    /** The building sheet's picker: every category but Lost City, the building's own lit. */
    public static MenuScreen pickerScreen(String building) {
        return new MenuScreen() {
            @Override public String title() {
                return EditorScreenLang.text(EditorScreenLang.BCAT_CATEGORY);
            }

            @Override public List<CommandMenuEntry> entries() {
                BuildingCategory current = ofBuilding(building);
                List<CommandMenuEntry> out = new ArrayList<>();
                for (BuildingCategory c : settings().categories()) {
                    if (BuildingCategorySettings.LOST_CITY_ID.equals(c.id())) continue;
                    out.add(new CommandMenuEntry.Stay(c.name(), ROOT + " category set " + building + " " + c.id(),
                        current != null && current.id().equals(c.id())));
                }
                return out;
            }
        };
    }
}
