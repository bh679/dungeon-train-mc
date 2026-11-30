package games.brennan.dungeontrain.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.UUID;

/**
 * Whether this client is signed in to a Microsoft account as {@code uuid}: the one case where a
 * Mojang proof is possible, so the consignment market insists on one ({@code market/MarketAccount}).
 */
@OnlyIn(Dist.CLIENT)
public final class MarketSignedIn {

    private MarketSignedIn() {}

    public static boolean isSignedInAs(UUID uuid) {
        try {
            Minecraft mc = Minecraft.getInstance();
            User user = mc == null ? null : mc.getUser();
            return user != null && user.getType() == User.Type.MSA && uuid.equals(user.getProfileId());
        } catch (Throwable t) {
            return false;
        }
    }
}
