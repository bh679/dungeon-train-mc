package games.brennan.dungeontrain.client.live;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.archivebot.ArchiveBotScreen;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import games.brennan.dungeontrain.mixin.client.AnvilScreenNameAccessor;
import games.brennan.dungeontrain.mixin.client.CreativeModeInventoryScreenAccessor;
import games.brennan.dungeontrain.moderation.CompiledWords;
import games.brennan.dungeontrain.moderation.LiveWordList;
import games.brennan.dungeontrain.moderation.PatternCensor;
import games.brennan.dungeontrain.moderation.TextCensor;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.world.item.CreativeModeTab;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The menus a Live Eye stream may show while Show GUI to viewers is on: inventories and containers,
 * the pause menu, advancements, the perks menu, books and lecterns, Exposure's photos and albums, the
 * Archive Bot's menu, and the death screens. Anything else — the chat box, signs, command blocks, album
 * signing, other mods' screens — is read before it draws ({@link StreamCapture}), and so is a listed
 * menu while the player is typing into it (a focused text box, an album note, the creative search tab,
 * a recipe book search, the Archive Bot's "Other" answer). What the player types never goes out —
 * except into a book, which the Live Eye word filter masks as it is typed
 * ({@link LiveTextCensorClient#bookFiltered}); where it does not, the book stays off the stream too —
 * and into an anvil's name box, which is always focused: the anvil shows unless the name holds a word or
 * link the filter would mask ({@link #cleanName}).
 *
 * <p>Matched by class name, superclasses included, so Better Advancements and Exposure need no
 * compile-time link. NeoForge runs with Mojang names, so vanilla names match in production too.</p>
 */
public final class StreamableScreens {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String BOOK_EDIT = "net.minecraft.client.gui.screens.inventory.BookEditScreen";

    /** A screen that is, or extends, one of these is a listed menu. */
    static final Set<String> LISTED = Set.of(
        "net.minecraft.client.gui.screens.inventory.AbstractContainerScreen",
        "net.minecraft.client.gui.screens.PauseScreen",
        "net.minecraft.client.gui.screens.advancements.AdvancementsScreen",
        "betteradvancements.common.gui.BetterAdvancementsScreen",
        // Reading a book or a lectern (LecternScreen), and writing one while the word filter is on
        "net.minecraft.client.gui.screens.inventory.BookViewScreen",
        BOOK_EDIT,
        // The perks constellation, opened in play or after death
        "games.brennan.dungeonperks.client.perks.PerksScreen",
        // A photograph held up to view, or one opened full size from an album (ChildPhotographScreen)
        "io.github.mortuusars.exposure.client.gui.screen.PhotographScreen",
        // A signed album, or one on a lectern (LecternAlbumScreen); the album itself is a container
        "io.github.mortuusars.exposure.client.gui.screen.album.AlbumViewScreen",
        // The Archive Bot's menu, except while its "Other" answer is typed (ArchiveBotScreen#typing)
        "games.brennan.dungeontrain.client.archivebot.ArchiveBotScreen",
        // The death screens, for a stream that carries on after death (LivePostMortem): the moment,
        // the recap pages and their ride photos. The recap's feedback and mod-recommendation boxes
        // fall under the typing rule like any other text box.
        "games.brennan.dungeontrain.client.DeathMomentScreen",
        "games.brennan.dungeontrain.client.NarrativeDeathScreen",
        "games.brennan.dungeontrain.client.snapshot.RideGalleryScreen");

    /** Exposure's album note box: its own widget, not an {@link EditBox}, and not word-filtered. */
    static final String EXPOSURE_TEXT_BOX = "io.github.mortuusars.exposure.client.gui.screen.element.textbox.TextBox";

    /** {@code RecipeBookComponent.searchBox}; null once it could not be read (then: fail closed). */
    @Nullable
    private static Field recipeSearchField;
    private static boolean recipeSearchResolved;

    /** The last name {@link #cleanName} judged: asked several times a frame while an anvil is open. */
    @Nullable
    private static volatile NameVerdict lastName;

    /** A name's verdict, and the two word lists that gave it. */
    private record NameVerdict(String name, CompiledWords strike, CompiledWords mild, boolean clean) {
        /** The same name against the same lists; a new list from the relay is always a new object. */
        boolean answers(String asked, CompiledWords strikeNow, CompiledWords mildNow) {
            return strike == strikeNow && mild == mildNow && name.equals(asked);
        }
    }

    private StreamableScreens() {}

    /** True when {@code screen} may be broadcast. */
    public static boolean shown(@Nullable Screen screen) {
        if (screen == null) return false;
        return shown(lineage(screen.getClass()), typing(screen));
    }

    /**
     * @param lineage the screen's class name and every superclass name
     * @param typing  the player is typing into it, or it shows what they typed
     */
    static boolean shown(Set<String> lineage, boolean typing) {
        if (typing) return false;
        for (String name : lineage) if (LISTED.contains(name)) return true;
        return false;
    }

    static Set<String> lineage(Class<?> type) {
        Set<String> names = new LinkedHashSet<>();
        for (Class<?> c = type; c != null; c = c.getSuperclass()) names.add(c.getName());
        return names;
    }

    /** The player is typing into {@code screen}, or it shows what they typed. */
    static boolean typing(Screen screen) {
        GuiEventListener focused = screen.getFocused();
        if (screen instanceof AnvilScreen) {
            EditBox name = ((AnvilScreenNameAccessor) screen).dungeontrain$getName();
            if (name == null || !cleanName(name.getValue())) return true;
            if (focused == name) return false;
        }
        if (focused instanceof EditBox) return true;
        if (focused != null && lineage(focused.getClass()).contains(EXPOSURE_TEXT_BOX)) return true;
        if (lineage(screen.getClass()).contains(BOOK_EDIT) && !LiveTextCensorClient.bookFiltered()) return true;
        if (screen instanceof ArchiveBotScreen bot && bot.typing()) return true;
        if (screen instanceof CreativeModeInventoryScreen && creativeSearchTab()) return true;
        if (screen instanceof RecipeUpdateListener listener) return recipeSearchInUse(listener.getRecipeBookComponent());
        return false;
    }

    /**
     * True when the word filter would leave an anvil's item name alone. Checked as a finished line, not as
     * one still being typed: a name is often a single word, which the as-you-type check waits on. The name
     * is never rewritten and earns no strike. A filter fault keeps the anvil off the stream.
     */
    static boolean cleanName(String name) {
        try {
            return cleanName(name, LiveWordList.effective(), LiveWordList.mild());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** {@link #cleanName(String)} against these lists, from memory when neither they nor the name changed. */
    static boolean cleanName(String name, CompiledWords strike, CompiledWords mild) {
        NameVerdict last = lastName;
        if (last != null && last.answers(name, strike, mild)) return last.clean();
        boolean clean = !TextCensor.censor(name, strike, mild).changed() && !PatternCensor.censor(name).changed();
        lastName = new NameVerdict(name, strike, mild, clean);
        return clean;
    }

    /** The creative tab on show has a search box (vanilla's search tab, or a mod tab with one). */
    private static boolean creativeSearchTab() {
        CreativeModeTab tab = CreativeModeInventoryScreenAccessor.dungeontrain$getSelectedTab();
        return tab == null || tab.hasSearchBar();
    }

    /**
     * The recipe book's search box reports no focus through the screen ({@code isFocused} is always
     * false), so it is read directly: open with the box focused or holding text counts as typing.
     */
    private static boolean recipeSearchInUse(@Nullable RecipeBookComponent book) {
        if (book == null || !book.isVisible()) return false;
        EditBox box = recipeSearchBox(book);
        if (box == null) return true; // could not read it: keep the menu off the stream
        return box.isFocused() || !box.getValue().isEmpty();
    }

    @Nullable
    private static EditBox recipeSearchBox(RecipeBookComponent book) {
        if (!recipeSearchResolved) {
            recipeSearchResolved = true;
            try {
                Field f = RecipeBookComponent.class.getDeclaredField("searchBox");
                f.setAccessible(true);
                recipeSearchField = f;
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOGGER.warn("[DungeonTrain] live: recipe book search box not readable; menus with a recipe book open stay off stream", e);
            }
        }
        if (recipeSearchField == null) return null;
        try {
            return (EditBox) recipeSearchField.get(book);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
