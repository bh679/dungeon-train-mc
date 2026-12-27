package games.brennan.dungeontrain.client;

import com.mojang.blaze3d.systems.RenderSystem;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.social.PublicPostsRelay;
import games.brennan.dungeontrain.client.social.SocialPlatform;
import games.brennan.dungeontrain.client.social.SocialPlatform.Kind;
import games.brennan.dungeontrain.client.social.SocialSwitches;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * One platform of the Account tab's Socials section, read left to right: its mark, which opens our page there; its
 * name and what we put there; then its Streams and Posts switches, each in its own column ({@link Columns}), with a
 * gap where the platform has no such switch.
 *
 * <p>When nothing of the player goes there any more ({@link SocialSwitches#allOff}) the mark, name and line fade.
 * The switches never do, and the mark still works.</p>
 */
@OnlyIn(Dist.CLIENT)
final class SocialPlatformRow extends SettingsRowList.Entry {

    private static final String KEY = "gui.dungeontrain.options.socials.";
    /** Two switches and the gap between them are about as wide as any other row's one control. */
    private static final int SWITCH_W = 48;
    private static final int COLUMN_STEP = SWITCH_W + SettingsRowList.CONTROLS_GAP;
    /** How strongly a faded row's mark and words are drawn. */
    private static final float FADED = 0.4f;

    private final Font font;
    private final SocialPlatform platform;
    private final Runnable onChange;
    private final Component name;
    private final Component hint;
    private final Tooltip hintTip;
    private final MarkButton mark;
    @Nullable private final CycleButton<Boolean> streams;
    @Nullable private final CycleButton<Boolean> posts;
    private final List<AbstractWidget> widgets;
    /** The tooltips the switches carry now, so one is made only when it changes. */
    @Nullable private Boolean shownWaiting;
    @Nullable private Boolean shownMasterOff;

    /** {@code onChange} runs after a switch of this row changed. */
    SocialPlatformRow(Font font, Screen screen, SocialPlatform platform, Runnable onChange) {
        this.font = font;
        this.platform = platform;
        this.onChange = onChange;
        this.name = Component.literal(platform.displayName());
        this.hint = Component.translatable(platform.hintKey());
        this.hintTip = Tooltip.create(this.hint);
        this.mark = new MarkButton(platform, b -> open(screen, platform));
        this.streams = toggle(Kind.STREAM);
        this.posts = toggle(Kind.POST);
        this.widgets = Stream.of(this.mark, this.streams, this.posts).filter(Objects::nonNull).map(AbstractWidget.class::cast).toList();
    }

    @Nullable
    private CycleButton<Boolean> toggle(Kind kind) {
        if (!platform.has(kind)) return null;
        // "Twitch, Streams" to a screen reader; on screen the column says which it is.
        Component spoken = Component.literal(platform.displayName() + ", ").append(Component.translatable(columnKey(kind)));
        return CycleButton.onOffBuilder(SocialSwitches.isOn(ClientDisplayConfig.socialsOff(), platform, kind))
                .displayOnlyValue()
                .create(0, 0, SWITCH_W, SettingsRowList.CONTROL_H, spoken, (btn, on) -> {
                    ClientDisplayConfig.setSocialsOff(SocialSwitches.with(ClientDisplayConfig.socialsOff(), platform, kind, on));
                    PublicPostsRelay.platformSwitched(platform.key(kind), on);
                    onChange.run();
                });
    }

    @Override
    String searchText() {
        return name.getString() + "\n" + hint.getString();
    }

    private static String columnKey(Kind kind) {
        return KEY + (kind == Kind.STREAM ? "streams" : "posts");
    }

    @Override
    public void render(GuiGraphics g, int index, int top, int left, int width, int height,
                       int mouseX, int mouseY, boolean hovered, float partialTick) {
        List<String> off = ClientDisplayConfig.socialsOff();
        boolean faded = SocialSwitches.allOff(off, ClientDisplayConfig.isPublicPosts(), platform);
        syncValue(off, streams, Kind.STREAM);
        syncValue(off, posts, Kind.POST);
        syncTooltips();
        int y = top + (height - SettingsRowList.CONTROL_H) / 2;
        if (streams != null) streams.setPosition(left + width - SWITCH_W - COLUMN_STEP, y);
        if (posts != null) posts.setPosition(left + width - SWITCH_W, y);
        mark.setPosition(left, top + (height - SettingsRowList.ICON) / 2);
        mark.strength = faded ? FADED : 1f;

        int textX = left + SettingsRowList.ICON + SettingsRowList.ICON_GAP;
        // A row without a Streams switch leaves its column empty, so every line is cut at the same place.
        int textEnd = left + width - SWITCH_W - COLUMN_STEP - SettingsRowList.TEXT_GAP;
        int nameY = top + (height - 2 * font.lineHeight - 1) / 2;
        g.drawString(font, SettingsRowList.oneLine(font, name, textEnd - textX), textX, nameY, fade(SettingsRowList.NAME_COLOR, faded), true);
        g.drawString(font, SettingsRowList.oneLine(font, hint, textEnd - textX), textX, nameY + font.lineHeight + 1,
                fade(SettingsRowList.HINT_COLOR, faded), false);

        for (AbstractWidget w : widgets) w.render(g, mouseX, mouseY, partialTick);

        if (hovered && mouseX >= textX && mouseX < textEnd) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen != null) mc.screen.setTooltipForNextRenderPass(hintTip.toCharSequence(mc));
        }
    }

    /** Follow a switch the relay had off (turned off on another computer), or wouldn't turn back on. */
    private void syncValue(List<String> off, @Nullable CycleButton<Boolean> button, Kind kind) {
        if (button == null) return;
        boolean on = SocialSwitches.isOn(off, platform, kind);
        if (button.getValue() == on) return;
        button.setValue(on);
        onChange.run();
    }

    /** Why a switch that says ON does nothing yet: no followers there, or Public posts is off. */
    private void syncTooltips() {
        boolean waiting = SocialSwitches.isWaiting(platform);
        if (streams != null && !Objects.equals(shownWaiting, waiting)) {
            shownWaiting = waiting;
            streams.setTooltip(waiting ? Tooltip.create(Component.translatable(KEY + "waiting")) : null);
        }
        boolean masterOff = !ClientDisplayConfig.isPublicPosts();
        if (posts != null && !Objects.equals(shownMasterOff, masterOff)) {
            shownMasterOff = masterOff;
            posts.setTooltip(masterOff ? Tooltip.create(Component.translatable(KEY + "posts_master_off")) : null);
        }
    }

    private static int fade(int argb, boolean faded) {
        return faded ? (Math.round(0xFF * FADED) << 24) | (argb & 0xFFFFFF) : argb;
    }

    /** Our page there, through the game's own confirm screen, then back here. */
    private static void open(Screen screen, SocialPlatform platform) {
        String url = platform.url();
        Minecraft.getInstance().setScreen(new ConfirmLinkScreen(yes -> {
            if (yes) Util.getPlatform().openUri(URI.create(url));
            Minecraft.getInstance().setScreen(screen);
        }, url, true));
    }

    @Override
    public List<? extends GuiEventListener> children() {
        return widgets;
    }

    @Override
    public List<? extends NarratableEntry> narratables() {
        return widgets;
    }

    /** The small line over the switches that names their columns. */
    static final class Columns extends SettingsRowList.Entry {

        private static final Component STREAMS = Component.translatable(columnKey(Kind.STREAM));
        private static final Component POSTS = Component.translatable(columnKey(Kind.POST));

        private final Font font;

        Columns(Font font) {
            this.font = font;
        }

        @Override
        public void render(GuiGraphics g, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovered, float partialTick) {
            int y = top + height - font.lineHeight;
            int posts = left + width - SWITCH_W / 2;
            g.drawCenteredString(font, STREAMS, posts - COLUMN_STEP, y, SettingsRowList.HINT_COLOR);
            g.drawCenteredString(font, POSTS, posts, y, SettingsRowList.HINT_COLOR);
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of();
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return List.of();
        }
    }

    /** A platform's white mark in the settings list's icon box. */
    record Mark(SocialPlatform platform, ResourceLocation sprite) implements SettingsRowList.Icon {

        /** The sprites' size; Discord's is drawn by hand, pixel for pixel. */
        private static final int SPRITE = 64;

        Mark(SocialPlatform platform) {
            this(platform, ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID,
                    "textures/gui/social/mark/" + platform.id() + ".png"));
        }

        @Override
        public void draw(GuiGraphics g, int x, int y) {
            draw(g, x, y, 1f);
        }

        void draw(GuiGraphics g, int x, int y, float strength) {
            int size = platform == SocialPlatform.DISCORD ? SettingsRowList.ICON : SPRITE;
            RenderSystem.enableBlend();
            g.setColor(1f, 1f, 1f, strength);
            g.blit(sprite, x, y, SettingsRowList.ICON, SettingsRowList.ICON, 0f, 0f, size, size, size, size);
            g.setColor(1f, 1f, 1f, 1f);
            RenderSystem.disableBlend();
        }
    }

    /** {@link Mark} as a link: a light box behind it while the mouse is on it. */
    private static final class MarkButton extends Button {

        private static final int HOVER = 0x40FFFFFF;

        private final Mark mark;
        private float strength = 1f;

        MarkButton(SocialPlatform platform, OnPress onPress) {
            super(0, 0, SettingsRowList.ICON, SettingsRowList.ICON, Component.literal(platform.label()), onPress, DEFAULT_NARRATION);
            this.mark = new Mark(platform);
            setTooltip(Tooltip.create(getMessage()));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            if (isHoveredOrFocused()) g.fill(getX() - 2, getY() - 2, getX() + getWidth() + 2, getY() + getHeight() + 2, HOVER);
            mark.draw(g, getX(), getY(), strength);
        }
    }
}
