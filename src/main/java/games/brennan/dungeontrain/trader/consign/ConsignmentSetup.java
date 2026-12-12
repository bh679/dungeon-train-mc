package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import games.brennan.dungeontrain.trader.broker.ConsignmentScreens;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;

/**
 * Plugs the consignment window into the broker ({@link ConsignmentScreens}): right clicking any broker
 * opens it, and his news cue asks the market. Only where the market runs (every build, unless the server
 * starts with {@code -Ddungeontrain.market=false}) and only for players who allow network access; anyone
 * else gets the broker's "no business" line.
 */
public final class ConsignmentSetup {

    private ConsignmentSetup() {}

    public static void register() {
        if (!MarketService.enabled()) return;
        ConsignmentScreens.setGate(NetworkConsentMirror::isGranted);
        ConsignmentScreens.setOpener(ConsignmentSetup::open);
        ConsignmentScreens.setNewsSource(MarketService::hasNewsFor);
        ConsignmentScreens.setWaitingItemSource(MarketService::waitingItemFor);
    }

    static void open(ServerPlayer player, BrokerEntity broker) {
        String name = broker.brokerName();
        player.openMenu(new SimpleMenuProvider(
                (id, inventory, p) -> {
                    ConsignmentMenu menu = new ConsignmentMenu(id, inventory, name, ConsignmentPane.BUY_VIEW, broker, player);
                    ConsignmentSession session = menu.session();
                    if (session != null) session.start();
                    return menu;
                },
                Component.literal(name)),
            buf -> ConsignmentMenu.writeExtra(buf, name, ConsignmentPane.BUY_VIEW));
        // Trades the trader read before the window opened go out right behind the open packet.
        if (player.containerMenu instanceof ConsignmentMenu menu && menu.session() != null) menu.session().sendNow();
    }
}
