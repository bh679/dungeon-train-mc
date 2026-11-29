package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.alchemist.AlchemistPerks;
import games.brennan.dungeontrain.perks.effects.alchemist.PocketBrewOpenPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Standless Brewing's Brew button on the survival inventory: a brewing stand icon just right of the recipe
 * book button, "Brew" on hover. It follows the window when the recipe book moves it, and shows only while
 * the player has the perk. The server checks the perk again before opening the stand.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PocketBrewButton {

    public static final String KEY_LABEL = "gui.dungeontrain.pocket_brewing.button";
    /** Vanilla's recipe book button sits at x 104, y 61 of the window, 20 by 18; this one sits beside it. */
    static final int X = 126;
    static final int Y = 61;
    static final int WIDTH = 20;
    static final int HEIGHT = 18;
    /** Where another mod's small button that would sit under this one moves to: above Nemo's Sort A-Z
     *  button (window x 142, y 65, 11 by 11), with Nemo's 4 pixel gap. */
    static final int CLEAR_X = 142;
    static final int CLEAR_GAP = 4;

    private PocketBrewButton() {}

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof InventoryScreen screen)) return;
        BrewButton button = new BrewButton(screen);
        button.refresh();
        event.addListener(button);
    }

    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof InventoryScreen screen)) return;
        for (var child : screen.children()) {
            if (child instanceof BrewButton button) button.refresh();
        }
    }

    /** True while the Brew button shows: the player has Standless Brewing. */
    public static boolean shown(Player player) {
        return player != null && Perks.rank(player, AlchemistPerks.STANDLESS_BREWING) > 0;
    }

    /**
     * Where a small button another mod draws at screen {@code (x, y)}, {@code w} by {@code h}, should go so the
     * Brew button doesn't cover it: above x 142 of the window, clear of the Brew button's top. Null when the
     * Brew button is hidden or the two don't overlap, so it stays where its mod put it.
     */
    public static int[] clearSpot(InventoryScreen screen, Player player, int x, int y, int w, int h) {
        if (!shown(player)) return null;
        int bx = screen.getGuiLeft() + X;
        int by = screen.getGuiTop() + Y;
        boolean overlaps = x < bx + WIDTH && x + w > bx && y < by + HEIGHT && y + h > by;
        if (!overlaps) return null;
        return new int[] {screen.getGuiLeft() + CLEAR_X, by - CLEAR_GAP - h};
    }

    private static final class BrewButton extends Button {
        private static final ItemStack ICON = new ItemStack(Items.BREWING_STAND);
        private final InventoryScreen screen;

        BrewButton(InventoryScreen screen) {
            super(screen.getGuiLeft() + X, screen.getGuiTop() + Y, WIDTH, HEIGHT, Component.translatable(KEY_LABEL),
                b -> PacketDistributor.sendToServer(new PocketBrewOpenPacket()), DEFAULT_NARRATION);
            this.screen = screen;
            setTooltip(Tooltip.create(Component.translatable(KEY_LABEL)));
        }

        /** Shown only with the perk; placed every frame, since the recipe book moves the window. */
        void refresh() {
            Minecraft mc = Minecraft.getInstance();
            visible = shown(mc.player);
            setPosition(screen.getGuiLeft() + X, screen.getGuiTop() + Y);
        }

        /** The button's frame without its label, then the brewing stand icon. */
        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Component label = getMessage();
            setMessage(Component.empty());
            super.renderWidget(g, mouseX, mouseY, partialTick);
            setMessage(label);
            g.renderItem(ICON, getX() + (WIDTH - 16) / 2, getY() + (HEIGHT - 16) / 2);
        }
    }
}
