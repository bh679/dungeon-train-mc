package games.brennan.dungeontrain.client.trainperks.host;

import games.brennan.dungeontrain.client.CreativeTabRefresh;
import games.brennan.dungeontrain.client.DeathStatsCache;
import games.brennan.dungeontrain.client.DefaultAdvancementsTab;
import games.brennan.dungeontrain.client.HudText;
import games.brennan.dungeontrain.client.LoadingScreenTheme;
import games.brennan.dungeontrain.client.LoadingStories;
import games.brennan.dungeontrain.client.RefocusClickGuard;
import games.brennan.dungeontrain.client.SeenOnceMarker;
import games.brennan.dungeontrain.client.TemplateBlocksHotkeyClient;
import games.brennan.dungeonperks.client.perks.DetailChip;
import games.brennan.dungeonperks.client.perks.host.PerksClientHost;
import games.brennan.dungeonperks.client.perks.host.SeenOnce;
import games.brennan.dungeontrain.client.trainperks.FollowingChip;
import games.brennan.dungeontrain.client.tributeroom.TributeTvVisit;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.narrative.PluralRules;
import games.brennan.dungeontrain.net.DeathStatsPacket;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Dungeon Train's answers for perk screens. */
public final class TrainPerksClientHost implements PerksClientHost {

    @Override
    public String perkEffectsView() {
        return ClientDisplayConfig.getPerkEffects();
    }

    @Override
    public String starLayout() {
        return ClientDisplayConfig.getStarLayout();
    }

    @Override
    public boolean solidSkyEdge() {
        return ClientDisplayConfig.isSolidSkyEdge();
    }

    @Override
    public boolean fasterSky() {
        return ClientDisplayConfig.isFasterSky();
    }

    @Override
    public String keyCategory() {
        return TemplateBlocksHotkeyClient.CATEGORY;
    }

    @Override
    public MutableComponent plural(String locale, String key, long n) {
        return PluralRules.clause(locale, key, n);
    }

    @Override
    public int hudTextWidth(Font font, Component text) {
        return HudText.scaledWidth(font, text);
    }

    @Override
    public int hudTextHeight(Font font) {
        return HudText.scaledLineHeight(font);
    }

    @Override
    public void drawHudText(GuiGraphics g, Font font, Component text, int x, int y, int colour) {
        HudText.drawScaled(g, font, text, x, y, colour, true);
    }

    @Override
    public void drawTip(GuiGraphics g, Font font, Component tip, int centreX, int y, int maxWidth, float alpha) {
        LoadingScreenTheme.drawTip(g, font, tip, centreX, y, maxWidth, alpha);
    }

    @Override
    public long storyLineMs(String text) {
        return LoadingStories.lineMs(text);
    }

    @Override
    public long minStoryLineMs() {
        return LoadingStories.minLineMs();
    }

    @Override
    public boolean isAdvancementsScreen(Screen screen) {
        return DefaultAdvancementsTab.isAdvancementsScreen(screen);
    }

    @Override
    public boolean swallowRefocusClick() {
        return RefocusClickGuard.swallow();
    }

    /** The first world with perks on unlocks the perk items in the creative tab, from then on. */
    @Override
    public void onPerksWorld() {
        SeenOnceMarker marker = SeenOnceMarker.perksWorld();
        if (!marker.isFirstEver()) return;
        marker.markSeen();
        CreativeTabRefresh.rebuild();
    }

    @Override
    public SeenOnce firstActivation() {
        return SeenOnceMarker.firstPerkActivation();
    }

    @Override
    public SeenOnce deathStory() {
        return SeenOnceMarker.deathPerksStory();
    }

    @Override
    public int[] lifeEarnings() {
        DeathStatsPacket stats = DeathStatsCache.get();
        return stats == null ? null : new int[] {stats.lifeUnlockAdvancements(), stats.lifeUnlockPoints()};
    }

    @Override
    public int[] pastEarnings() {
        DeathStatsPacket stats = DeathStatsCache.get();
        return stats == null ? null : new int[] {stats.pastUnlockAdvancements(), stats.pastUnlockPoints()};
    }

    /** The tribute room stands behind the menu while it plays, so Next Screen moves straight in. */
    @Override
    public void prepareAfterDeath() {
        TributeTvVisit.prepare();
    }

    @Override
    public boolean showNextInDeathRoom(Screen menu) {
        return TributeTvVisit.showRecap(menu);
    }

    @Override
    public void beginAfterDeath(Screen menu, Supplier<Screen> next) {
        TributeTvVisit.holdPerks(menu);
        games.brennan.dungeonperks.client.perks.PerksHud.onMenuClosed();
        net.minecraft.client.Minecraft.getInstance().setScreen(next.get());
    }

    @Override
    public boolean leaveDeathRoomZoom(Screen menu) {
        return TributeTvVisit.leaveZoom(menu);
    }

    @Override
    public boolean showsCardButton(String perkId, int unlockLevel) {
        return FollowingChip.shows(perkId, unlockLevel);
    }

    @Override
    public DetailChip.Hit drawCardButton(GuiGraphics g, Font font, int x, int y, int right, int h, int pad, int a,
                                         double mouseX, double mouseY) {
        return DetailChip.draw(g, font, FollowingChip.label(), x, y, right, h, pad, a, mouseX, mouseY);
    }

    @Override
    public void openCardButton() {
        FollowingChip.open();
    }
}
