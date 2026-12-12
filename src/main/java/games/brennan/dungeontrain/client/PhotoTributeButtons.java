package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import com.mojang.blaze3d.systems.RenderSystem;
import games.brennan.dungeontrain.compat.photo.PhotoAdvancementBadges;
import games.brennan.dungeontrain.mixin.client.ClientAdvancementsAccessor;
import io.github.mortuusars.exposure.Exposure;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import games.brennan.dungeontrain.compat.DisposableCamera;
import games.brennan.dungeontrain.compat.photo.OwnPhotoTribute;
import games.brennan.dungeontrain.compat.photo.SharedPhotos;
import games.brennan.dungeontrain.compat.photo.TributePayment;
import games.brennan.dungeontrain.compat.photo.ViewOrdinal;
import games.brennan.dungeontrain.client.menu.editorscreen.EditorIcons;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.OwnPhotoTrashPacket;
import games.brennan.dungeontrain.net.OwnPhotoTributePacket;
import games.brennan.dungeontrain.net.PhotoTributePacket;
import io.github.mortuusars.exposure.client.gui.screen.PhotographScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.archivist.ArchivistPerks;
import games.brennan.dungeontrain.perks.effects.archivist.follow.FollowRequestPacket;
import games.brennan.dungeontrain.perks.effects.archivist.follow.FollowsClientState;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;

import java.util.List;
import java.util.function.IntFunction;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Adds two buttons under a found player photo while it is open in Exposure's viewer:
 * how many views it has left, the Tribute cost beside an emerald — pay it to keep the photo
 * travelling — and {@code X} to close. Either way the photo burns afterwards. A player's own fresh
 * print, which burns after viewing too, gets the {@code X}; when offered, a Tribute that
 * posts it to the passenger log; and a trash icon that burns it and, if it was sent to be shared,
 * takes it back so no one else finds it. Space closes either. Each button is only as wide as what is drawn on it.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PhotoTributeButtons {

    private static final int HEIGHT = 20;
    private static final int PADDING = 6;
    private static final int GAP = 6;
    private static final int ICON_SIZE = 16;
    private static final int CAN_AFFORD_COLOUR = 0x55AAFF;
    private static final int CANNOT_AFFORD_COLOUR = 0xFF5555;
    private static final String CLOSE_MARK = "X";
    private static final int BADGE_GAP = 4;
    /** Exposure's {@code PhotographScreen} draws the photo this fraction of the screen height square, centred. */
    private static final float PHOTO_FRACTION = 0.8f;
    /** Space kept between the photo's edge and what DT draws beside it. */
    private static final int PHOTO_CLEARANCE = 2;

    /** The viewer the buttons were last added to, and those buttons. Render thread only. */
    private static Screen shownOn;
    private static List<Button> shown = List.of();
    private static ViewCounter viewsShown;
    /** The photo's advancement badges, drawn above the buttons (see {@link PhotoAdvancementBadges}). */
    private static List<AdvancementBadge> badgesShown = List.of();

    private PhotoTributeButtons() {}

    /** Photos whose photographer was followed from here this session, so the button stays "Following". */
    private static final java.util.Set<Integer> FOLLOWED_PHOTOS = new java.util.HashSet<>();

    /**
     * Favourite Author's Follow, on somebody else's photo: with a point free for one more follow, or the
     * photographer already followed (it reads "Following").
     */
    private static boolean showsFollow(LocalPlayer player, String photographer, int photoId) {
        if (photographer.isBlank() || photographer.equalsIgnoreCase(player.getGameProfile().getName())) return false;
        if (!Perks.isUnlocked(player, ArchivistPerks.FAV_AUTHOR)) return false;
        return FOLLOWED_PHOTOS.contains(photoId) || FollowsClientState.followsName(photographer)
            || FollowsClientState.canFollowMore(Perks.rank(player, ArchivistPerks.FAV_AUTHOR));
    }

    /** The found photo the player is holding, or an empty stack. */
    private static ItemStack heldFoundPhoto(LocalPlayer player) {
        if (SharedPhotos.sharedId(player.getMainHandItem()) > 0) return player.getMainHandItem();
        return SharedPhotos.sharedId(player.getOffhandItem()) > 0 ? player.getOffhandItem() : ItemStack.EMPTY;
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PhotographScreen screen)) return;
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) return;
        addBadges(event, screen, player);
        ItemStack photo = heldFoundPhoto(player);
        Font font = minecraft.font;
        Component closeLabel = Component.translatable("gui.dungeontrain.photo_tribute.close");
        int closeWidth = font.width(CLOSE_MARK) + 2 * PADDING;
        int y = buttonRowY(screen);
        if (photo.isEmpty()) {
            if (!DisposableCamera.holdsBurnAfterViewing(player.getMainHandItem())
                && !DisposableCamera.holdsBurnAfterViewing(player.getOffhandItem())) return;
            addOwnPrintButtons(event, screen, player, font, closeLabel, closeWidth, y);
            return;
        }

        int cost = SharedPhotos.tributeCost(photo);
        int viewsLeft = SharedPhotos.viewsLeft(photo);
        int seen = SharedPhotos.viewsSeen(photo);
        // This viewer's own place: 1 / 10 for the first to open it, 10 / 10 for the last.
        ViewCounter views = new ViewCounter(font, seen + 1, seen + viewsLeft);
        int viewsWidth = views.getWidth();
        int tributeWidth = TributeButton.widthFor(font, cost);
        // Favourite Author: Follow the photographer, beside Tribute (with a point free, see showsFollow).
        int photoId = SharedPhotos.sharedId(photo);
        String photographer = SharedPhotos.authorOf(photo);
        boolean followShown = showsFollow(player, photographer, photoId);
        boolean following = followShown && (FOLLOWED_PHOTOS.contains(photoId) || FollowsClientState.followsName(photographer));
        Component followLabel = Component.translatable(following
            ? "gui.dungeontrain.follows.following" : "gui.dungeontrain.follows.follow");
        // wide enough for either label, so it does not clip when the click turns it to "Following"
        int followWidth = followShown ? Math.max(font.width(Component.translatable("gui.dungeontrain.follows.follow")),
            font.width(Component.translatable("gui.dungeontrain.follows.following"))) + 2 * PADDING + GAP : 0;
        int left = (screen.width - viewsWidth - GAP - tributeWidth - GAP - followWidth - closeWidth
            - GAP - PhotoReportOverlay.FLAG_SIZE) / 2;

        views.setPosition(left, y);
        views.setTooltip(Tooltip.create(viewerLine(seen + 1).append("\n").append(remainingLine(viewsLeft - 1))));
        left += viewsWidth + GAP;
        TributeButton tribute = new TributeButton(left, y, tributeWidth, cost, button -> {
            DungeonTrainNet.sendToServer(new PhotoTributePacket());
            screen.onClose();
        }, emeralds -> Tooltip.create(Component.translatable("gui.dungeontrain.photo_tribute.offer")
            .append("\n").append(Component.translatable("gui.dungeontrain.photo_tribute.have", emeralds))));
        Button follow = null;
        if (followShown) {
            follow = Button.builder(followLabel, button -> {
                    FOLLOWED_PHOTOS.add(photoId);
                    DungeonTrainNet.sendToServer(new FollowRequestPacket(FollowRequestPacket.Op.FOLLOW_PHOTO,
                        Integer.toString(photoId)));
                    button.setMessage(Component.translatable("gui.dungeontrain.follows.following"));
                    button.active = false;
                })
                .bounds(left + tributeWidth + GAP, y, followWidth - GAP, HEIGHT).build();
            follow.active = !following;
        }
        Button close = Button.builder(Component.literal(CLOSE_MARK), button -> screen.onClose())
            .bounds(left + tributeWidth + GAP + followWidth, y, closeWidth, HEIGHT)
            .tooltip(Tooltip.create(closeLabel))
            .createNarration(message -> Component.translatable("gui.narrate.button", closeLabel)).build();
        event.addListener(views);
        event.addListener(tribute);
        if (follow != null) event.addListener(follow);
        event.addListener(close);
        // The report flag, faded, after X (PhotoReportOverlay draws it and its reason picker).
        PhotoReportOverlay.attach(event, screen, left + tributeWidth + GAP + followWidth + closeWidth + GAP, y);
        shownOn = screen;
        shown = follow != null ? List.of(tribute, follow, close) : List.of(tribute, close);
        viewsShown = views;
    }

    /**
     * A player's own fresh print: {@code X}, and — when the server offers it — a Tribute that posts the
     * photo to the passenger log, its cost tripling with each one this life.
     */
    private static void addOwnPrintButtons(ScreenEvent.Init.Post event, Screen screen, LocalPlayer player, Font font,
                                           Component closeLabel, int closeWidth, int y) {
        String name = player.getGameProfile().getName();
        boolean own = OwnPhotoTribute.isOwnPrint(player.getMainHandItem(), name)
            || OwnPhotoTribute.isOwnPrint(player.getOffhandItem(), name);
        int cost = own ? OwnPhotoTributeClientState.cost() : 0;
        int tributeWidth = cost > 0 ? TributeButton.widthFor(font, cost) + GAP : 0;
        int trashWidth = own ? GAP + TrashButton.SIZE : 0;
        int left = (screen.width - tributeWidth - closeWidth - trashWidth) / 2;
        List<Button> buttons = new java.util.ArrayList<>();
        if (cost > 0) {
            TributeButton tribute = new TributeButton(left, y, tributeWidth - GAP, cost, button -> {
                DungeonTrainNet.sendToServer(new OwnPhotoTributePacket());
                screen.onClose();
            }, null);
            tribute.setTooltip(Tooltip.create(TributeButton.LABEL));
            event.addListener(tribute);
            buttons.add(tribute);
        }
        Button close = Button.builder(Component.literal(CLOSE_MARK), button -> screen.onClose())
            .bounds(left + tributeWidth, y, closeWidth, HEIGHT)
            .tooltip(Tooltip.create(closeLabel))
            .createNarration(message -> Component.translatable("gui.narrate.button", closeLabel)).build();
        event.addListener(close);
        buttons.add(close);
        if (own) {
            TrashButton trash = new TrashButton(left + tributeWidth + closeWidth + GAP, y, button -> {
                DungeonTrainNet.sendToServer(new OwnPhotoTrashPacket());
                screen.onClose();
            });
            event.addListener(trash);
            buttons.add(trash);
        }
        shownOn = screen;
        shown = List.copyOf(buttons);
    }

    /** Exposure's viewer draws only the photo, never its widgets, so the buttons are drawn here. */
    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Post event) {
        if (event.getScreen() != shownOn) return;
        if (viewsShown != null) viewsShown.render(event.getGuiGraphics(), event.getMouseX(), event.getMouseY(), event.getPartialTick());
        for (AdvancementBadge badge : badgesShown) {
            badge.render(event.getGuiGraphics(), event.getMouseX(), event.getMouseY(), event.getPartialTick());
        }
        for (Button button : shown) {
            button.render(event.getGuiGraphics(), event.getMouseX(), event.getMouseY(), event.getPartialTick());
        }
    }

    /** Space closes the photo, like the X. */
    @SubscribeEvent
    public static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (event.getScreen() != shownOn || event.getKeyCode() != GLFW.GLFW_KEY_SPACE) return;
        event.getScreen().onClose();
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (event.getScreen() != shownOn) return;
        shownOn = null;
        shown = List.of();
        viewsShown = null;
        badgesShown = List.of();
    }

    /** The photograph in hand (main hand first), or an empty stack. */
    private static ItemStack heldPhotograph(LocalPlayer player) {
        if (player.getMainHandItem().has(Exposure.DataComponents.PHOTOGRAPH_FRAME)) return player.getMainHandItem();
        return player.getOffhandItem().has(Exposure.DataComponents.PHOTOGRAPH_FRAME) ? player.getOffhandItem() : ItemStack.EMPTY;
    }

    /** The photo's bottom edge at Exposure's default zoom. */
    private static int photoBottom(Screen screen) {
        return (int) Math.ceil(screen.height * (0.5f + PHOTO_FRACTION / 2));
    }

    /** The button row: just below the photo so it never covers it, but always on screen. */
    private static int buttonRowY(Screen screen) {
        return Math.min(screen.height - HEIGHT - 1, photoBottom(screen) + PHOTO_CLEARANCE);
    }

    /**
     * The advancements the held photo earned its photographer, as a column down the photo's left side
     * (more columns further left when they don't fit). Spoiler-safe: see {@link AdvancementBadge#tooltip}.
     */
    private static void addBadges(ScreenEvent.Init.Post event, Screen screen, LocalPlayer player) {
        ItemStack held = heldPhotograph(player);
        Frame frame = held.isEmpty() ? null : held.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        List<PhotoAdvancementBadges.Badge> badges = frame == null ? List.of() : PhotoAdvancementBadges.read(frame.extraData());
        if (badges.isEmpty()) return;
        int pitch = AdvancementBadge.SIZE + BADGE_GAP;
        int photoSize = Math.round(screen.height * PHOTO_FRACTION);
        int photoTop = (screen.height - photoSize) / 2;
        int photoLeft = (screen.width - photoSize) / 2;
        int perColumn = Math.max(1, (photoSize + BADGE_GAP) / pitch);
        List<AdvancementBadge> widgets = new java.util.ArrayList<>();
        for (int i = 0; i < badges.size(); i++) {
            int column = i / perColumn;
            int x = photoLeft - PHOTO_CLEARANCE - BADGE_GAP - AdvancementBadge.SIZE - column * pitch;
            int y = photoTop + (i % perColumn) * pitch;
            AdvancementBadge badge = new AdvancementBadge(badges.get(i), Math.max(0, x), y);
            event.addListener(badge);
            widgets.add(badge);
        }
        shownOn = screen;
        badgesShown = List.copyOf(widgets);
    }

    /** "You're the First." / "You're the 4th." — where this viewer comes in the photo's life. */
    private static MutableComponent viewerLine(int place) {
        return place == 1
            ? Component.translatable("gui.dungeontrain.photo_tribute.viewer.first")
            : Component.translatable("gui.dungeontrain.photo_tribute.viewer." + ViewOrdinal.ending(place), place);
    }

    /** How many people can still see the photo after this viewer. */
    private static MutableComponent remainingLine(int after) {
        if (after <= 0) return Component.translatable("gui.dungeontrain.photo_tribute.views_left.none");
        return after == 1
            ? Component.translatable("gui.dungeontrain.photo_tribute.views_left.one")
            : Component.translatable("gui.dungeontrain.photo_tribute.views_left", after);
    }

    /**
     * {@code place / total} as plain text: which viewer of the photo this player is, over how many
     * will ever get to see it. The count is full size; {@code / total} is smaller, at its bottom right.
     */
    private static final class ViewCounter extends AbstractWidget {

        private static final float SMALL = 0.6f;
        private static final int TEXT_COLOUR = 0xFFFFFF;
        private static final int SMALL_COLOUR = 0xC8C8C8;

        private final Font font;
        private final String seen;
        private final String total;

        ViewCounter(Font font, int seen, int total) {
            super(0, 0, widthFor(font, seen, total), HEIGHT, Component.literal(seen + " / " + total));
            this.font = font;
            this.seen = String.valueOf(seen);
            this.total = "/ " + total;
        }

        private static int widthFor(Font font, int seen, int total) {
            return PADDING + font.width(String.valueOf(seen)) + 2 + Math.round(font.width("/ " + total) * SMALL) + PADDING;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int textY = getY() + (height - font.lineHeight) / 2 + 1;
            int x = getX() + PADDING;
            graphics.drawString(font, seen, x, textY, TEXT_COLOUR);
            float smallX = x + font.width(seen) + 2;
            float smallY = textY + font.lineHeight - font.lineHeight * SMALL;
            graphics.pose().pushPose();
            graphics.pose().translate(smallX, smallY, 0);
            graphics.pose().scale(SMALL, SMALL, 1);
            graphics.drawString(font, total, 0, 0, SMALL_COLOUR);
            graphics.pose().popPose();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            return false; // text, not a control
        }
    }

    /**
     * The square trash icon, set apart by shape from Tribute and {@code X} — the same
     * {@link EditorIcons#TRASH} glyph as My Builds' delete. The tooltip carries the words.
     */
    private static final class TrashButton extends Button {

        static final int SIZE = HEIGHT;
        private static final Component LABEL = Component.translatable("gui.dungeontrain.own_photo_trash.tooltip");

        TrashButton(int x, int y, OnPress onPress) {
            super(x, y, SIZE, SIZE, LABEL, onPress, DEFAULT_NARRATION);
            setTooltip(Tooltip.create(LABEL));
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            Component message = getMessage();
            setMessage(Component.empty());
            super.renderWidget(graphics, mouseX, mouseY, partialTick);
            setMessage(message);
            int inset = (SIZE - ICON_SIZE) / 2;
            graphics.blitSprite(EditorIcons.TRASH, getX() + inset, getY() + inset, ICON_SIZE, ICON_SIZE);
        }
    }

    /**
     * {@code <cost> <emerald>}: the cost is blue when the player carries enough emeralds, red when not.
     * Re-checked every frame, so emeralds gifted while the photo is open make it payable at once.
     */
    private static final class TributeButton extends Button {

        private static final Component LABEL = Component.translatable("gui.dungeontrain.photo_tribute.tribute");
        private static final ItemStack ICON = new ItemStack(Items.EMERALD);

        private final int price;
        private final String cost;
        /** Builds the tooltip from the emeralds the player has, or null for a fixed tooltip. */
        private final IntFunction<Tooltip> tooltipFor;
        private boolean canAfford;
        private int worthShown = -1;

        TributeButton(int x, int y, int width, int cost, OnPress onPress, IntFunction<Tooltip> tooltipFor) {
            super(x, y, width, HEIGHT, Component.empty(), onPress, DEFAULT_NARRATION);
            this.price = cost;
            this.cost = String.valueOf(cost);
            this.tooltipFor = tooltipFor;
            refresh();
        }

        static int widthFor(Font font, int cost) {
            return PADDING + font.width(String.valueOf(cost)) + 2 + ICON_SIZE + PADDING / 2;
        }

        /** Reads what the player can pay with now; the tooltip is rebuilt only when that changes. */
        private void refresh() {
            LocalPlayer player = Minecraft.getInstance().player;
            canAfford = player != null && TributePayment.canPay(player, price);
            active = canAfford;
            if (tooltipFor == null || player == null) return;
            int worth = TributePayment.worth(player);
            if (worth == worthShown) return;
            worthShown = worth;
            setTooltip(tooltipFor.apply(worth));
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            refresh();
            super.renderWidget(graphics, mouseX, mouseY, partialTick);
            Font font = Minecraft.getInstance().font;
            int textY = getY() + (height - font.lineHeight) / 2 + 1;
            int x = getX() + PADDING;
            graphics.drawString(font, cost, x, textY, canAfford ? CAN_AFFORD_COLOUR : CANNOT_AFFORD_COLOUR);
            x += font.width(cost) + 2;
            graphics.renderItem(ICON, x, getY() + (height - ICON_SIZE) / 2);
        }

        @Override
        protected MutableComponent createNarrationMessage() {
            return Component.translatable("gui.narrate.button", Component.empty().append(LABEL).append(" " + cost));
        }
    }

    /**
     * One advancement the photo earned its photographer: its tier frame with the icon inside (resolved on
     * the server when the photo was made, so it draws even for advancements this player hasn't been
     * sent). The tooltip keeps the photo advancements' secrets — see {@link #tooltip}.
     */
    private static final class AdvancementBadge extends AbstractWidget {

        static final int SIZE = 26;
        private static final int ICON_INSET = 5;
        private static final String UNKNOWN = "?";
        private static final int TITLE_COLOUR = 0x55FF55;
        private static final int CHALLENGE_TITLE_COLOUR = 0xFF55FF;

        private final ItemStack icon;
        private final AdvancementType type;
        private final boolean earned;

        AdvancementBadge(PhotoAdvancementBadges.Badge badge, int x, int y) {
            super(x, y, SIZE, SIZE, Component.literal(badge.id()));
            ResourceLocation iconId = ResourceLocation.tryParse(badge.icon());
            Item item = iconId == null ? Items.AIR : BuiltInRegistries.ITEM.get(iconId);
            this.icon = new ItemStack(item);
            this.type = typeOf(badge.frame());
            ResourceLocation id = ResourceLocation.tryParse(badge.id());
            Visibility seen = visibility(id);
            this.earned = seen == Visibility.EARNED;
            setTooltip(Tooltip.create(tooltip(id, seen, type, seen == Visibility.HIDDEN ? null : display(id))));
        }

        /** The advancement's own display, as the server sent it; null when this player hasn't been sent it. */
        static DisplayInfo display(ResourceLocation id) {
            var connection = Minecraft.getInstance().getConnection();
            if (id == null || connection == null) return null;
            AdvancementHolder holder = connection.getAdvancements().get(id);
            return holder == null ? null : holder.value().display().orElse(null);
        }

        /** What this player knows of an advancement: earned it, can see it (their next step), or neither. */
        enum Visibility { EARNED, VISIBLE, HIDDEN }

        static Visibility visibility(ResourceLocation id) {
            var connection = Minecraft.getInstance().getConnection();
            if (id == null || connection == null) return Visibility.HIDDEN;
            AdvancementHolder holder = connection.getAdvancements().get(id);
            if (holder == null) return Visibility.HIDDEN; // not sent: still hidden from this player
            AdvancementProgress progress = ((ClientAdvancementsAccessor) connection.getAdvancements()).dungeontrain$progress().get(holder);
            return progress != null && progress.isDone() ? Visibility.EARNED : Visibility.VISIBLE;
        }

        /**
         * Earned: title + description. Visible but not earned: title + its hint (or "?"). Not yet
         * visible to this player: "?" + "?" — the icon alone says what kind of thing it was.
         * Title and description come from the advancement's own display ({@code display}), not keys
         * guessed from its id: the photo-count tiers share one description key with the count as an
         * argument, so a guessed {@code <id>.description} key does not exist. The guess is only a
         * fallback for when the display isn't known.
         */
        static Component tooltip(ResourceLocation id, Visibility seen, AdvancementType type, DisplayInfo display) {
            String base = id == null ? "" : "advancements." + id.getNamespace() + "." + id.getPath().replace('/', '.');
            int titleColour = type == AdvancementType.CHALLENGE ? CHALLENGE_TITLE_COLOUR : TITLE_COLOUR;
            MutableComponent title = seen == Visibility.HIDDEN
                    ? Component.literal(UNKNOWN)
                    : display != null ? display.getTitle().copy() : Component.translatable(base + ".title");
            Component detail = switch (seen) {
                case EARNED -> display != null ? display.getDescription() : Component.translatable(base + ".description");
                case VISIBLE -> I18n.exists(base + ".hint") ? Component.translatable(base + ".hint") : Component.literal(UNKNOWN);
                case HIDDEN -> Component.literal(UNKNOWN);
            };
            return title.withStyle(Style.EMPTY.withColor(titleColour))
                    .append("\n").append(detail.copy().withStyle(ChatFormatting.GRAY));
        }

        private static AdvancementType typeOf(String frame) {
            for (AdvancementType t : AdvancementType.values()) if (t.getSerializedName().equals(frame)) return t;
            return AdvancementType.TASK;
        }

        private ResourceLocation frameTexture() {
            String tier = switch (type) {
                case CHALLENGE -> "challenge";
                case GOAL -> "goal";
                default -> "task";
            };
            return ResourceLocation.withDefaultNamespace("textures/gui/sprites/advancements/" + tier
                    + (earned ? "_frame_obtained" : "_frame_unobtained") + ".png");
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            RenderSystem.enableBlend();
            graphics.blit(frameTexture(), getX(), getY(), 0.0f, 0.0f, SIZE, SIZE, SIZE, SIZE);
            if (!icon.isEmpty()) graphics.renderFakeItem(icon, getX() + ICON_INSET, getY() + ICON_INSET);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
