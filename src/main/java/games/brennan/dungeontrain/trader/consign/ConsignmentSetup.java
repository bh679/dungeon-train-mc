package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import games.brennan.dungeontrain.trader.broker.ConsignmentScreens;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;

/**
 * Plugs the consignment window into the broker ({@link ConsignmentScreens}): right clicking any broker
 * opens it, and his news cue asks the market. Only where the market runs (dev builds, or release jars
 * started with {@code -Ddungeontrain.market=true}); elsewhere a broker keeps his "no business" line.
 */
public final class ConsignmentSetup {

    private ConsignmentSetup() {}

    public static void register() {
        if (!MarketService.enabled()) return;
        ConsignmentScreens.setOpener(ConsignmentSetup::open);
        ConsignmentScreens.setNewsSource(MarketService::hasNewsFor);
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
    }
}
