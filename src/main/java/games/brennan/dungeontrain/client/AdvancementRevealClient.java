package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.AdvancementReveal;
import games.brennan.dungeontrain.client.chat.ChatLineEditor;
import games.brennan.dungeontrain.mixin.client.ChatComponentAccessor;
import net.minecraft.ChatFormatting;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * After an earn, tells the player in chat what it opened up: the vanilla "has made the advancement" line
 * gets a grey {@code [+N]} at once, N being the advancements now visible on tabs they already had (names
 * in its tooltip), and {@link #DELAY_TICKS} later an aqua line for each advancement tab that just appeared.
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
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class AdvancementRevealClient {

    /** Three seconds after the earn. */
    static final int DELAY_TICKS = 60;

    private record Pending(int dueTick, List<Component> tabs) {}

    /** Client thread only (packet handling and client tick both run there). */
    private static final List<Pending> PENDING = new ArrayList<>();
    private static int ticks;

    private AdvancementRevealClient() {}

    /** Called after {@code advancements} has applied {@code packet}. */
    public static void onUpdate(ClientAdvancements advancements, ClientboundUpdateAdvancementsPacket packet) {
        if (packet.shouldReset() || packet.getAdded().isEmpty()) return;
        Map<ResourceLocation, AdvancementProgress> progress = packet.getProgress();
        if (progress.values().stream().noneMatch(AdvancementProgress::isDone)) return;

        List<Component> tabs = new ArrayList<>();
        List<AdvancementHolder> onShownTabs = new ArrayList<>();
        for (AdvancementHolder holder : packet.getAdded()) {
            AdvancementNode node = advancements.getTree().get(holder.id());
            if (node == null || AdvancementTabGate.shouldHideTab(node.root().holder().id())) continue;
            if (node.parent() == null) {
                holder.value().display().ifPresent(d -> tabs.add(AdvancementTabTitles.titleFor(holder.id(), d.getTitle())));
            } else {
                onShownTabs.add(holder);
            }
        }
        List<AdvancementHolder> revealed = AdvancementReveal.select(onShownTabs,
            holder -> Optional.ofNullable(progress.get(holder.id())).map(AdvancementProgress::isDone).orElse(false),
            holder -> holder.value().display().map(DisplayInfo::getTitle).map(Component::getString));
        List<Component> titles = new ArrayList<>(revealed.size());
        for (AdvancementHolder holder : revealed) holder.value().display().map(DisplayInfo::getTitle).ifPresent(titles::add);

        AdvancementReveal.suffix(titles).ifPresent(suffix -> appendToEarnLine(advancements, progress, suffix));
        if (!tabs.isEmpty()) PENDING.add(new Pending(ticks + DELAY_TICKS, List.copyOf(tabs)));
    }

    /** How far back in chat history to look for the earn's vanilla line. */
    private static final int SEARCH_LINES = 20;

    /** Puts {@code suffix} on the newest vanilla "you have made the advancement" line for this update's earns. */
    private static void appendToEarnLine(ClientAdvancements advancements, Map<ResourceLocation, AdvancementProgress> progress,
                                         Component suffix) {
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
                ChatLineEditor.replace(line, AdvancementReveal.withSuffix(line, suffix));
                return;
            }
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ticks++;
        if (PENDING.isEmpty()) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            PENDING.clear();
            return;
        }
        while (!PENDING.isEmpty() && PENDING.get(0).dueTick() <= ticks) {
            Pending due = PENDING.remove(0);
            due.tabs().forEach(tab -> announceTab(player, tab));
        }
    }

    /** The aqua chat line pointing at the L key. */
    private static void announceTab(LocalPlayer player, Component tab) {
        Component name = tab.copy().withStyle(ChatFormatting.WHITE);
        Component key = Minecraft.getInstance().options.keyAdvancements.getTranslatedKeyMessage();
        player.displayClientMessage(AdvancementReveal.tabUnlocked(name, key), false);
    }
}
