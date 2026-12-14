package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.compat.photo.album.PhotoCredit;
import games.brennan.dungeontrain.compat.photo.album.PlayerAlbums;
import io.github.mortuusars.exposure.world.inventory.AlbumMenu;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashSet;
import java.util.Set;

/**
 * DT albums ({@code compat.photo.album.PlayerAlbums}) on Exposure's album menu: a player's album
 * burns the moment a photograph lands on one of its pages, and no album can be signed — a player's
 * album always carries their name. Someone else's photo is credited on its page as it lands
 * ({@code PhotoCredit}). Applied on both sides; the client hides the sign button.
 */
@Mixin(value = AlbumMenu.class, remap = false)
public abstract class AlbumMenuMixin {

    @Shadow @Final protected int albumSlot;

    @Unique
    private Player dungeontrain$player;

    /**
     * Pages holding a credited photo, kept from the moment the menu opens: when a photo is taken out,
     * Exposure has already emptied the page's stack by the time it reports the change.
     */
    @Unique
    private final Set<Integer> dungeontrain$creditedPages = new HashSet<>();

    @Inject(method = "<init>(Lnet/minecraft/world/inventory/MenuType;ILnet/minecraft/world/entity/player/Inventory;I)V",
            at = @At("RETURN"), require = 0)
    private void dungeontrain$rememberPlayer(MenuType<?> type, int containerId, Inventory inventory, int slot, CallbackInfo ci) {
        dungeontrain$player = inventory.player;
        AlbumMenu menu = (AlbumMenu) (Object) this;
        for (int i = 0; i < menu.getPages().size(); i++) {
            if (PhotoCredit.isLocked(menu, i)) dungeontrain$creditedPages.add(i);
        }
    }

    @Inject(method = "onPhotographSlotChanged", at = @At("TAIL"), require = 0)
    private void dungeontrain$burnOnPhotoPlaced(int pageIndex, ItemStack photograph, CallbackInfo ci) {
        AlbumMenu menu = (AlbumMenu) (Object) this;
        if (!(dungeontrain$player instanceof ServerPlayer player)) {
            // The client's menu keeps its own copy of the album: clear a removed credit there too, so
            // the open screen matches what the server keeps.
            if (photograph.isEmpty() && dungeontrain$creditedPages.remove(pageIndex)) {
                menu.updatePage(pageIndex, p -> p.setNote(""));
            }
            return;
        }
        boolean credited = PhotoCredit.onPageChanged(player, (AlbumMenu) (Object) this, pageIndex,
                dungeontrain$creditedPages.contains(pageIndex));
        if (credited) dungeontrain$creditedPages.add(pageIndex);
        else dungeontrain$creditedPages.remove(pageIndex);
        if (!photograph.isEmpty()) PlayerAlbums.onPhotoPlaced(player, albumSlot);
    }

    @Inject(method = "canSignAlbum", at = @At("HEAD"), cancellable = true, require = 0)
    private void dungeontrain$neverSign(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}
