package games.brennan.dungeontrain.train;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.LargeFireball;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.entity.projectile.ThrownTrident;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThrownOrShotTest {

    @ParameterizedTest
    @ValueSource(classes = {ThrownEnderpearl.class, Arrow.class, ThrownTrident.class, ThrownPotion.class,
        LargeFireball.class, FishingHook.class, EyeOfEnder.class})
    void thrownOrShotIsSpared(Class<? extends Entity> type) {
        assertTrue(ThrownOrShot.isType(type));
    }

    @ParameterizedTest
    @ValueSource(classes = {Zombie.class, ItemEntity.class, PrimedTnt.class})
    void mobsAndDropsAreStillCleanedUp(Class<? extends Entity> type) {
        assertFalse(ThrownOrShot.isType(type));
    }
}
