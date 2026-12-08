package games.brennan.dungeontrain.compat.jei;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * Dungeon Train's on/off switch for Just Enough Items ({@link ClientDisplayConfig#isJeiEnabled()}, off by
 * default; Options &gt; Dungeon Train &gt; Mods). While off, JEI still loads but shows nothing: its item list
 * and bookmarks are kept off (re-applied on every screen and every tick one is open, so its own Ctrl+O can't
 * bring them back) and its
 * recipe screen is never allowed to open, which covers the R/U lookup keys and the "show recipes" areas.
 *
 * <p>Names no JEI class, so it is safe without JEI; the JEI-only work is in {@link JeiToggle}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class JeiGate {

    static final String MOD_ID = "jei";
    /** JEI's recipe screen, matched by name so this class never links against it. */
    static final String RECIPES_SCREEN = "mezz.jei.gui.recipes.RecipesGui";

    private JeiGate() {}

    public static boolean isJeiInstalled() {
        ModList list = ModList.get();
        return list != null && list.isLoaded(MOD_ID);
    }

    /** Persist the setting and apply it straight away, no relog. */
    public static void setEnabled(boolean on) {
        ClientDisplayConfig.setJeiEnabled(on);
        applySetting();
    }

    /** Push the current setting into JEI. No-op without JEI. */
    public static void applySetting() {
        if (isJeiInstalled()) JeiToggle.apply(ClientDisplayConfig.isJeiEnabled());
    }

    static boolean isJeiRecipeScreen(String className) {
        return RECIPES_SCREEN.equals(className);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (ClientDisplayConfig.isJeiEnabled()) return;
        Screen next = event.getNewScreen();
        if (next != null && isJeiRecipeScreen(next.getClass().getName())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Pre event) {
        if (!ClientDisplayConfig.isJeiEnabled() && isJeiInstalled()) JeiToggle.apply(false);
    }

    /** Ctrl+O flips JEI's overlay inside an open screen; switch it straight back while the setting is off. */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().screen == null || ClientDisplayConfig.isJeiEnabled() || !isJeiInstalled()) return;
        JeiToggle.apply(false);
    }
}
