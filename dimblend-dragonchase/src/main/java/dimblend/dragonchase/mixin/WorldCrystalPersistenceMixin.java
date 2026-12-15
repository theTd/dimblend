package dimblend.dragonchase.mixin;

import dimblend.dragonchase.chase.ChaseWorldCrystals;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * World crystals never survive a chunk unload or a server restart: vanilla saves entities through
 * {@code Entity#shouldBeSaved()}, so every tagged world crystal answers false.
 */
@Mixin(Entity.class)
public abstract class WorldCrystalPersistenceMixin {
    @Inject(method = "shouldBeSaved", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dragonchase$vanishWorldCrystals(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof EndCrystal crystal
                && crystal.getTags().contains(ChaseWorldCrystals.WORLD_CRYSTAL_TAG)) {
            cir.setReturnValue(false);
        }
    }
}
