package games.brennan.dungeontrain.client.oldtextures;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.TextureAtlasStitchedEvent;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.Optional;

/**
 * Hands the folder of cut textures ({@link OldTextureStore}) to the game as an always-on resource pack
 * that never shows in the pack list, and tells {@link OldVersionTextures} when the block atlas has been
 * rebuilt. Also where the download is asked for: at start-up and on joining a world.
 */
public final class OldTexturePack {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String PACK_ID = DungeonTrain.MOD_ID + "_old_textures";

    private OldTexturePack() {}

    @EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {

        private ModEvents() {}

        @SubscribeEvent
        public static void onAddPackFinders(AddPackFindersEvent event) {
            if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
            OldTextureStore store = OldTextureDownload.store();
            try {
                store.prepare();
            } catch (IOException e) {
                LOGGER.warn("[DungeonTrain] Old texture folder unusable, bands stay modern: {}", e.toString());
                return;
            }
            event.addRepositorySource(packs -> {
                PackLocationInfo location = new PackLocationInfo(PACK_ID, Component.literal("Dungeon Train"),
                        PackSource.BUILT_IN, Optional.empty());
                Pack pack = Pack.readMetaAndCreate(location,
                        new PathPackResources.PathResourcesSupplier(store.root()), PackType.CLIENT_RESOURCES,
                        new PackSelectionConfig(true, Pack.Position.TOP, true));
                if (pack != null) packs.accept(pack.hidden());
            });
        }

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            OldTextureDownload.checkAsync();
        }

        @SubscribeEvent
        public static void onAtlasStitched(TextureAtlasStitchedEvent event) {
            if (event.getAtlas().location().equals(InventoryMenu.BLOCK_ATLAS)) {
                OldVersionTextures.reload(event.getAtlas());
            }
        }
    }

    @EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
    public static final class GameEvents {

        private GameEvents() {}

        /** Consent is often given after start-up (the first-launch card), so ask again on joining a world. */
        @SubscribeEvent
        public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
            OldTextureDownload.checkAsync();
        }
    }
}
