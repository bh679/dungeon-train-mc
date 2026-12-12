package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.advancement.AdvancementReveal;
import games.brennan.dungeontrain.client.chat.ChatLineEditor;
import games.brennan.dungeontrain.mixin.client.ChatComponentAccessor;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * After an earn, tells the player in chat what it opened up, on the vanilla "has made the advancement"
 * line itself: a grey {@code [+N]}, N being the advancements now visible on tabs they already had (names
 * in its tooltip), and a {@code [+Tab]} per tab that appeared, naming it on hover and opening it on click.
 *
 * <p>Only tabs the advancements screen would show count — {@link AdvancementTabGate}, so by default
 * Dungeon Train's tabs and not Minecraft's or other mods' (Options → Dungeon Train). That setting is
 * client-side, which is why this reads the update packet here rather than the server deciding.</p>
 *
 * <p>The vanilla line is already in chat: the server broadcasts it inside {@code award}, before the end
 * of tick flush that sends this update. It is re-drawn in place with {@link ChatLineEditor}; when it can't
 * be found ({@code announceAdvancements} off, pushed out) nothing is shown.</p>
 *
 * <p>Fed by {@code ClientAdvancementsRevealMixin} after each update packet is applied. An update counts
 * as an earn when it carries a completed advancement; the login/reset packet never does.</p>
 */
public final class AdvancementRevealClient {

    private AdvancementRevealClient() {}

    /** Wire {@code [+Tab]}'s click ({@code DungeonTrainClient.clientSetup}). */
    public static void registerClicks() {
        ChatClickActions.register(AdvancementReveal.OPEN_TAB_ACTION, args -> {
            ResourceLocation root = AdvancementReveal.openTabRoot(args);
            if (root != null) DefaultAdvancementsTab.openOn(root);
        });
    }

    /** Called after {@code advancements} has applied {@code packet}. */
    public static void onUpdate(ClientAdvancements advancements, ClientboundUpdateAdvancementsPacket packet) {
        if (packet.shouldReset() || packet.getAdded().isEmpty()) return;
        Map<ResourceLocation, AdvancementProgress> progress = packet.getProgress();
        if (progress.values().stream().noneMatch(AdvancementProgress::isDone)) return;

        List<AdvancementReveal.TabRef> tabs = new ArrayList<>();
        List<AdvancementHolder> onShownTabs = new ArrayList<>();
        for (AdvancementHolder holder : packet.getAdded()) {
            AdvancementNode node = advancements.getTree().get(holder.id());
            if (node == null || AdvancementTabGate.shouldHideTab(node.root().holder().id())) continue;
            if (node.parent() == null) {
                holder.value().display().ifPresent(d -> tabs.add(
                    new AdvancementReveal.TabRef(holder.id(), AdvancementTabTitles.titleFor(holder.id(), d.getTitle()))));
            } else {
                onShownTabs.add(holder);
            }
        }
        List<AdvancementHolder> revealed = AdvancementReveal.select(onShownTabs,
            holder -> Optional.ofNullable(progress.get(holder.id())).map(AdvancementProgress::isDone).orElse(false),
            holder -> holder.value().display().map(DisplayInfo::getTitle).map(Component::getString));
        List<Component> titles = new ArrayList<>(revealed.size());
        for (AdvancementHolder holder : revealed) holder.value().display().map(DisplayInfo::getTitle).ifPresent(titles::add);

        List<Component> suffixes = new ArrayList<>(1 + tabs.size());
        AdvancementReveal.suffix(titles).ifPresent(suffixes::add);
        suffixes.addAll(AdvancementReveal.tabSuffixes(tabs));
        if (!suffixes.isEmpty()) appendToEarnLine(advancements, progress, suffixes);
    }

    /** How far back in chat history to look for the earn's vanilla line. */
    private static final int SEARCH_LINES = 20;

    /** Puts {@code suffixes} on the newest vanilla "you have made the advancement" line for this update's earns. */
    private static void appendToEarnLine(ClientAdvancements advancements, Map<ResourceLocation, AdvancementProgress> progress,
                                         List<Component> suffixes) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;
        Set<String> earned = new HashSet<>();
        progress.forEach((id, p) -> {
            if (!p.isDone()) return;
            AdvancementHolder holder = advancements.get(id);
            if (holder != null) holder.value().name().ifPresent(name -> earned.add(name.getString()));
        });
        if (earned.isEmpty()) return;
        String playerName = player.getDisplayName().getString();
        List<GuiMessage> history = ((ChatComponentAccessor) mc.gui.getChat()).dungeontrain$getAllMessages();
        int limit = Math.min(history.size(), SEARCH_LINES);
        for (int i = 0; i < limit; i++) { // newest first
            Component line = history.get(i).content();
            if (AdvancementReveal.isOwnAdvancementLine(line, playerName, earned)) {
                ChatLineEditor.replace(line, AdvancementReveal.withSuffix(line, suffixes));
                return;
            }
        }
    }
}
