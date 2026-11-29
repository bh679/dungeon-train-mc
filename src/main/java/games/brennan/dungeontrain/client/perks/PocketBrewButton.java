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
    /** Nemo's Inventory Sorting's three 11 by 11 buttons on the survival inventory, all at window y 65. */
    static final int NEMO_Y = 65;
    static final int NEMO_SIZE = 11;
    static final int NEMO_DROP_ALL_X = 127;
    static final int NEMO_SORT_X = 142;
    static final int NEMO_SORT_DESC_X = 157;
    /** While the Brew button shows, Nemo's buttons keep an even gap to it and to each other: the two sort
     *  buttons in a row right of Brew, Drop All just above the first of them. */
    static final int NEMO_GAP = 2;
    static final int NEMO_SORT_SHOWN_X = X + WIDTH + NEMO_GAP;
    static final int NEMO_SORT_DESC_SHOWN_X = NEMO_SORT_SHOWN_X + NEMO_SIZE + NEMO_GAP;
    static final int NEMO_DROP_ALL_SHOWN_Y = NEMO_Y - NEMO_SIZE - NEMO_GAP;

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

    /** Nemo's inventory buttons, by class simple name. */
    public enum NemoButton { DROP_ALL, SORT, SORT_DESC }

    /**
     * Where Nemo's button, drawn at screen {@code (x, y)}, goes while the Brew button shows, so the two don't
     * overlap. Null when the Brew button is hidden, or the button isn't at Nemo's own spot (a player who moved
     * it in Nemo's config keeps their layout), so it stays where Nemo put it.
     */
    public static int[] nemoSpot(InventoryScreen screen, Player player, NemoButton button, int x, int y) {
        if (!shown(player)) return null;
        int left = screen.getGuiLeft();
        int top = screen.getGuiTop();
        if (y - top != NEMO_Y) return null;
        return switch (button) {
            case DROP_ALL -> x - left == NEMO_DROP_ALL_X
                ? new int[] {left + NEMO_SORT_SHOWN_X, top + NEMO_DROP_ALL_SHOWN_Y} : null;
            case SORT -> x - left == NEMO_SORT_X ? new int[] {left + NEMO_SORT_SHOWN_X, y} : null;
            case SORT_DESC -> x - left == NEMO_SORT_DESC_X ? new int[] {left + NEMO_SORT_DESC_SHOWN_X, y} : null;
        };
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
