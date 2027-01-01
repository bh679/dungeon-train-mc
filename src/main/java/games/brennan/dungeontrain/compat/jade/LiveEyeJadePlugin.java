package games.brennan.dungeontrain.compat.jade;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.PhotographFrameBlock;
import games.brennan.dungeontrain.event.LiveEyeContainerEvents;
import games.brennan.dungeontrain.event.LiveEyeLootResolver;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecartContainer;
import net.minecraft.world.entity.vehicle.ChestBoat;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

/**
 * Jade's container tooltip lists what a chest, barrel or vase holds — so looking at one with Jade is
 * seeing its Live Eyes. This server data provider resolves them for the looking player
 * ({@link LiveEyeContainerEvents#see}) before Jade's own item-storage provider (priority 1000) reads
 * the contents, so the tooltip shows what the player would find on opening it.
 *
 * <p>It also notes which books Jade names on a chiseled bookshelf ({@link ShelfBookNameJadeProvider}),
 * and shows a mob's absorption as gold hearts ({@link AbsorptionHeartsJadeProvider}).</p>
 *
 * <p>On the client it also moves Jade's tooltip down under the Live stream's name pill while this
 * player is live ({@link LiveEyeJadeClient}) and under the editor status bar
 * ({@link EditorBarJadeClient}), and hides infested blocks behind their host block for
 * survival players ({@link InfestedBlockJadeClient}), shows nothing for blocks the constellation
 * patch hides ({@link ConstellationHiddenJadeClient}), and names who took the photo in a photo frame
 * ({@link PhotoFrameJadeProvider}), hides the tooltip while the clean HUD is on
 * ({@link CleanHudJadeClient}), and names the buttons under a tribute TV
 * ({@link TributeTvButtonJadeProvider}).</p>
 *
 * <p>Optional: Jade finds this class by its {@link WailaPlugin} annotation, so nothing loads it — or
 * any Jade class — when Jade is not installed.</p>
 */
@WailaPlugin(DungeonTrain.MOD_ID)
public final class LiveEyeJadePlugin implements IWailaPlugin {

    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(LiveEyeProvider.INSTANCE, BaseContainerBlockEntity.class);
        registration.registerBlockDataProvider(LiveEyeProvider.INSTANCE, DecoratedPotBlockEntity.class);
        registration.registerBlockDataProvider(ShelfBookNameJadeProvider.INSTANCE, ChiseledBookShelfBlockEntity.class);
        registration.registerEntityDataProvider(LiveEyeEntityProvider.INSTANCE, AbstractMinecartContainer.class);
        registration.registerEntityDataProvider(LiveEyeEntityProvider.INSTANCE, ChestBoat.class);
        registration.registerEntityDataProvider(AbsorptionHeartsJadeProvider.ServerData.INSTANCE, LivingEntity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.addBeforeRenderCallback(CleanHudJadeClient.INSTANCE);
        registration.addBeforeRenderCallback(LiveEyeJadeClient.INSTANCE);
        registration.addAfterRenderCallback(LiveEyeJadeClient.INSTANCE);
        // After the live pill's, so with both shown the box clears the pill first, then the bar.
        registration.addBeforeRenderCallback(EditorBarJadeClient.INSTANCE);
        registration.addAfterRenderCallback(EditorBarJadeClient.INSTANCE);
        InfestedBlockJadeClient.register(registration);
        ConstellationHiddenJadeClient.register(registration);
        registration.registerBlockComponent(PhotoFrameJadeProvider.INSTANCE, PhotographFrameBlock.class);
        registration.registerBlockComponent(TributeTvButtonJadeProvider.INSTANCE, ButtonBlock.class);
        registration.registerEntityComponent(AbsorptionHeartsJadeProvider.INSTANCE, LivingEntity.class);
    }

    /** As {@link LiveEyeProvider}, for chest and hopper minecarts and chest boats. */
    enum LiveEyeEntityProvider implements IServerDataProvider<EntityAccessor> {
        INSTANCE;

        private static final ResourceLocation UID =
            ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "live_eye_resolve_entity");

        @Override
        public void appendServerData(CompoundTag data, EntityAccessor accessor) {
            if (accessor.getPlayer() instanceof ServerPlayer player && accessor.getEntity() instanceof Container container) {
                LiveEyeLootResolver.resolveContainer(player, container);
            }
        }

        @Override
        public ResourceLocation getUid() {
            return UID;
        }

        @Override
        public int getDefaultPriority() {
            return LiveEyeProvider.INSTANCE.getDefaultPriority();
        }
    }

    enum LiveEyeProvider implements IServerDataProvider<BlockAccessor> {
        INSTANCE;

        private static final ResourceLocation UID =
            ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "live_eye_resolve");

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            if (!(accessor.getPlayer() instanceof ServerPlayer player)) return;
            if (!(accessor.getLevel() instanceof ServerLevel level)) return;
            LiveEyeContainerEvents.see(player, level, accessor.getPosition());
        }

        @Override
        public ResourceLocation getUid() {
            return UID;
        }

        /** Ahead of Jade's item-storage provider (1000), so it reads the resolved contents. */
        @Override
        public int getDefaultPriority() {
            return -1000;
        }
    }
}
