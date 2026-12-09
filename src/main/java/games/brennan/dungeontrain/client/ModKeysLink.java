package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.mixin.client.AbstractSelectionListInvoker;
import games.brennan.dungeontrain.mixin.client.KeyBindsKeyEntryAccessor;
import games.brennan.dungeontrain.mixin.client.KeyBindsScreenAccessor;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * The Mods tab's links to other mods' keys that Dungeon Train ships unassigned
 * ({@link TrashSlotKeybindDefault}, {@link WeaponMasterKeybindDefault}): opens vanilla Controls
 * scrolled to that mod's keys, with them outlined in the options screen's highlight colour while
 * Controls stays open. The player assigns the key there; nothing here changes a key.
 *
 * <p>Keys are found by {@link KeyMapping} name, never by class, so every target stays a soft
 * reference: with the mod absent, nothing matches and the row is greyed out.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ModKeysLink {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Same orange as the options screen's focused-row outline ({@code SettingsRowList}). */
    private static final int OUTLINE = 0xFFFFAA00;
    /** Half of a Controls row (vanilla's {@code KeyBindsList} rows are 20 high). */
    private static final int ROW_HALF = 10;

    /** One mod's keys, by name. */
    public enum Target {
        /** All four of TrashSlot's keys: Show/Hide, Lock/Unlock, Delete Item, Delete All. */
        TRASH_SLOT("key.trashslot.", true),
        /** YDM's Weapon Master's settings-screen key; still held back in Creative. */
        WEAPON_MASTER(WeaponMasterCreativeKeyGate.KEY_NAME, false);

        private final String name;
        private final boolean prefix;

        Target(String name, boolean prefix) {
            this.name = name;
            this.prefix = prefix;
        }

        /** Whether {@code mappingName} is one of this target's keys. */
        public boolean matches(String mappingName) {
            return mappingName != null && (prefix ? mappingName.startsWith(name) : mappingName.equals(name));
        }
    }

    /** Set between {@link #open} and the Controls screen's first init. */
    @Nullable private static Target pending;
    /** The Controls screen opened by {@link #open}, and whose keys it outlines. */
    private static WeakReference<Screen> outlinedScreen = new WeakReference<>(null);
    @Nullable private static Target outlined;
    private static boolean failureLogged;

    private ModKeysLink() {}

    /** Whether the mod's keys exist at all, i.e. the mod is installed. */
    public static boolean isInstalled(Target target) {
        for (KeyMapping mapping : Minecraft.getInstance().options.keyMappings) {
            if (target.matches(mapping.getName())) return true;
        }
        return false;
    }

    /** Open Controls on top of {@code parent}, scrolled to {@code target}'s keys. */
    public static void open(Screen parent, Target target) {
        Minecraft mc = Minecraft.getInstance();
        pending = target;
        mc.setScreen(new KeyBindsScreen(parent, mc.options));
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof KeyBindsScreen screen) || pending == null) return;
        Target target = pending;
        pending = null;
        try {
            KeyBindsList list = ((KeyBindsScreenAccessor) screen).dungeontrain$getKeyBindsList();
            List<KeyBindsList.KeyEntry> rows = matchingRows(list, target);
            if (rows.isEmpty()) return;
            KeyBindsList.KeyEntry first = rows.get(0);
            centerOn(list, list.children().indexOf(first));
            screen.setFocused(list);
            list.setFocused(first);
            first.setFocused(((KeyBindsKeyEntryAccessor) first).dungeontrain$getChangeButton());
            outlinedScreen = new WeakReference<>(screen);
            outlined = target;
        } catch (RuntimeException e) {
            logOnce("scroll Controls to " + target, e);
        }
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        if (outlined == null || screen != outlinedScreen.get()) return;
        try {
            KeyBindsList list = ((KeyBindsScreenAccessor) screen).dungeontrain$getKeyBindsList();
            outlineRows(event.getGuiGraphics(), list, outlined);
        } catch (RuntimeException e) {
            outlined = null;
            logOnce("outline keys in Controls", e);
        }
    }

    /** One box around each run of the target's rows (TrashSlot's four keys sit together). */
    private static void outlineRows(GuiGraphics g, KeyBindsList list, Target target) {
        List<KeyBindsList.Entry> entries = list.children();
        AbstractSelectionListInvoker rows = (AbstractSelectionListInvoker) list;
        int left = list.getRowLeft() - 4;
        int width = list.getRowWidth() + 8;
        g.enableScissor(list.getX(), list.getY(), list.getRight(), list.getBottom());
        int runStart = -1;
        for (int i = 0; i <= entries.size(); i++) {
            boolean match = i < entries.size() && isTargetRow(entries.get(i), target);
            if (match && runStart < 0) runStart = i;
            if (!match && runStart >= 0) {
                int top = rows.dungeontrain$getRowTop(runStart) - 2;
                int bottom = rows.dungeontrain$getRowTop(i - 1) + ROW_HALF * 2;
                g.renderOutline(left, top, width, bottom - top, OUTLINE);
                runStart = -1;
            }
        }
        g.disableScissor();
    }

    private static boolean isTargetRow(KeyBindsList.Entry entry, Target target) {
        return entry instanceof KeyBindsList.KeyEntry row
                && target.matches(((KeyBindsKeyEntryAccessor) row).dungeontrain$getKey().getName());
    }

    /** Scroll so row {@code index} sits mid-list (vanilla's {@code centerScrollOn}, which is protected). */
    private static void centerOn(KeyBindsList list, int index) {
        int rowTop = ((AbstractSelectionListInvoker) list).dungeontrain$getRowTop(index);
        int rowMiddle = rowTop + ROW_HALF;
        int listMiddle = list.getY() + list.getHeight() / 2;
        list.setClampedScrollAmount(list.getScrollAmount() + rowMiddle - listMiddle);
    }

    private static List<KeyBindsList.KeyEntry> matchingRows(KeyBindsList list, Target target) {
        List<KeyBindsList.KeyEntry> out = new ArrayList<>();
        for (KeyBindsList.Entry entry : list.children()) {
            if (isTargetRow(entry, target)) out.add((KeyBindsList.KeyEntry) entry);
        }
        return out;
    }

    private static void logOnce(String what, RuntimeException e) {
        if (failureLogged) return;
        failureLogged = true;
        LOGGER.warn("[DungeonTrain] Could not {}; Controls opens unscrolled", what, e);
    }
}
