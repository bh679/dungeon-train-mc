package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The Mods tab's "Mod settings" list: one button per bundled client-side mod that registers its own
 * settings screen with NeoForge (the same lookup {@code LagTips} uses for Distant Horizons).
 *
 * <p>The list is curated on purpose. Only mods whose settings change what the player sees or how the
 * controls feel are offered: never a Dungeon Train sibling, a world-gen mod, or any mod whose config DT
 * reads for Free Play ({@code cheat/*Integrity}), so no button here can put a run into Free Play.</p>
 */
public final class ModSettingsButtons {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Mod ids offered, in display order. A mod that is absent or has no settings screen is skipped. */
    static final List<String> MOD_IDS = List.of(
            "appleskin", "jade", "iris", "sodium", "betteradvancements", "advancementplaques", "ambientsounds",
            "equipmentcompare", "highlighter", "pickupnotifier", "overloadedarmorbar", "shulkerboxtooltip",
            "durabilitytooltip", "enchdesc", "searchables", "particle_effects", "watut", "scribble", "trashslot",
            "mousetweaks", "nemos_inventory_sorting", "smoothswapping", "distanthorizons");

    /** One installed mod with a settings screen. */
    public record Entry(String modId, String name, ModContainer mod, IConfigScreenFactory factory) {
        public void open(Screen parent) {
            try {
                Minecraft.getInstance().setScreen(factory.createScreen(mod, parent));
            } catch (Throwable t) {
                LOGGER.warn("[DungeonTrain] Could not open {}'s settings", modId, t);
            }
        }
    }

    private ModSettingsButtons() {}

    /** The offered mods that are installed and have a settings screen. */
    public static List<Entry> available() {
        List<Entry> out = new ArrayList<>();
        ModList list = ModList.get();
        if (list == null) return out;
        for (String id : MOD_IDS) {
            try {
                Optional<? extends ModContainer> container = list.getModContainerById(id);
                if (container.isEmpty()) continue;
                ModContainer mod = container.get();
                mod.getCustomExtension(IConfigScreenFactory.class).ifPresent(factory ->
                        out.add(new Entry(id, mod.getModInfo().getDisplayName(), mod, factory)));
            } catch (Throwable t) {
                LOGGER.debug("[DungeonTrain] Skipping {} in Mod settings", id, t);
            }
        }
        return out;
    }
}
