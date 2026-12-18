package games.brennan.dungeontrain.perks.net;

import games.brennan.dungeontrain.perks.aura.AuraSyncPacket;
import games.brennan.dungeontrain.perks.aura.AuraTogglePacket;
import games.brennan.dungeontrain.perks.effects.alchemist.PocketBrewOpenPacket;
import games.brennan.dungeontrain.perks.effects.hoarder.ChestSensePacket;
import games.brennan.dungeontrain.perks.effects.trader.RerollTradesRequestPacket;
import games.brennan.dungeontrain.perks.effects.trader.RerollTradesStatusPacket;
import games.brennan.dungeontrain.perks.effects.trader.RestockVillagerRequestPacket;
import games.brennan.dungeontrain.perks.effects.trader.RestockVillagerStatusPacket;
import games.brennan.dungeontrain.perks.effects.warlock.SacrificialBoltPacket;
import games.brennan.dungeontrain.perks.effects.warlock.SummonLightningPacket;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Every packet perks send. The server judges each request again. */
public final class PerkPackets {

    private PerkPackets() {}

    public static void register(PayloadRegistrar registrar) {
        // State: perks held, points, past lives (the nap sky's paths) and lifetime throws.
        registrar.playToClient(PerkStatePacket.TYPE, PerkStatePacket.STREAM_CODEC, PerkStatePacket::handle);
        registrar.playToClient(PerkBalancesPacket.TYPE, PerkBalancesPacket.STREAM_CODEC, PerkBalancesPacket::handle);
        registrar.playToClient(PerkLivesPacket.TYPE, PerkLivesPacket.STREAM_CODEC, PerkLivesPacket::handle);
        registrar.playToClient(ThrowsSeenSyncPacket.TYPE, ThrowsSeenSyncPacket.STREAM_CODEC, ThrowsSeenSyncPacket::handle);
        registrar.playToClient(CraftLevelTierPacket.TYPE, CraftLevelTierPacket.STREAM_CODEC, CraftLevelTierPacket::handle);
        // The menu: unlock a perk, put a point in.
        registrar.playToClient(OpenPerksMenuPacket.TYPE, OpenPerksMenuPacket.STREAM_CODEC, OpenPerksMenuPacket::handle);
        registrar.playToServer(PerkUnlockPacket.TYPE, PerkUnlockPacket.STREAM_CODEC, PerkUnlockPacket::handle);
        registrar.playToServer(PerkSpendPacket.TYPE, PerkSpendPacket.STREAM_CODEC, PerkSpendPacket::handle);
        registrar.playToClient(PerkRefusedPacket.TYPE, PerkRefusedPacket.STREAM_CODEC, PerkRefusedPacket::handle);
        registrar.playToClient(AuraSyncPacket.TYPE, AuraSyncPacket.STREAM_CODEC, AuraSyncPacket::handle);
        registrar.playToServer(AuraTogglePacket.TYPE, AuraTogglePacket.STREAM_CODEC, AuraTogglePacket::handle);
        // Trader: how many restocks and rerolls are left on this villager, and the buttons that ask for one.
        registrar.playToClient(RestockVillagerStatusPacket.TYPE, RestockVillagerStatusPacket.STREAM_CODEC, RestockVillagerStatusPacket::handle);
        registrar.playToServer(RestockVillagerRequestPacket.TYPE, RestockVillagerRequestPacket.STREAM_CODEC, RestockVillagerRequestPacket::handle);
        registrar.playToClient(RerollTradesStatusPacket.TYPE, RerollTradesStatusPacket.STREAM_CODEC, RerollTradesStatusPacket::handle);
        registrar.playToServer(RerollTradesRequestPacket.TYPE, RerollTradesRequestPacket.STREAM_CODEC, RerollTradesRequestPacket::handle);
        registrar.playToClient(ChestSensePacket.TYPE, ChestSensePacket.STREAM_CODEC, ChestSensePacket::handle);
        registrar.playToServer(SummonLightningPacket.TYPE, SummonLightningPacket.STREAM_CODEC, SummonLightningPacket::handle);
        registrar.playToClient(SacrificialBoltPacket.TYPE, SacrificialBoltPacket.STREAM_CODEC, SacrificialBoltPacket::handle);
        registrar.playToServer(PocketBrewOpenPacket.TYPE, PocketBrewOpenPacket.STREAM_CODEC, PocketBrewOpenPacket::handle);
    }
}
