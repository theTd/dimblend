package dimblend.experience.mixin;

import dimblend.experience.fishing.FishingAbundanceEvents;
import dimblend.experience.fishing.FishingHookAbundanceAccess;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fishing hook hooks for the water-abundance mechanic.
 *
 * <ul>
 *   <li>Remembers the chunk where the hook first entered water (FLYING -> BOBBING) and sends
 *       the initial action-bar percentage on the server (skipping Sable plot chunks).</li>
 *   <li>At {@code catchingFish} HEAD, cancels all lure/bite processing when the cross is full,
 *       leaving the bobber completely static (no particles, no splash, no nibble, no loot).</li>
 * </ul>
 */
@Mixin(FishingHook.class)
public abstract class FishingHookAbundanceMixin implements FishingHookAbundanceAccess {
    @Unique
    @Nullable
    private ChunkPos dimblend$landedChunk;

    @Override
    @Nullable
    public ChunkPos dimblend$getLandedChunk() {
        return this.dimblend$landedChunk;
    }

    /**
     * {@code tick()} switches FLYING -> BOBBING right after scaling the delta movement with
     * {@code multiply(0.3, 0.2, 0.3)}; that is the only such call in the method, and it only runs
     * in the FLYING + in-water + not-hooked-in-entity branch.
     */
    @Inject(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;",
                    shift = At.Shift.AFTER),
            require = 1,
            allow = 1)
    private void dimblend$onLandedInWater(CallbackInfo ci) {
        FishingHook self = (FishingHook) (Object) this;
        if (!(self.level() instanceof ServerLevel serverLevel)) {
            this.dimblend$landedChunk = null;
            return;
        }
        ChunkPos landed = new ChunkPos(self.blockPosition());
        if (FishingAbundanceEvents.isInSablePlot(serverLevel, landed)) {
            this.dimblend$landedChunk = null;
            return;
        }
        this.dimblend$landedChunk = landed;
        if (self.getPlayerOwner() instanceof ServerPlayer player) {
            FishingAbundanceEvents.notifyLanded(serverLevel, landed, player);
        }
    }

    @Inject(method = "catchingFish", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockBiteInDepletedWater(BlockPos pos, CallbackInfo ci) {
        FishingHook self = (FishingHook) (Object) this;
        if (!(self.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!FishingAbundanceEvents.enabled()) {
            return;
        }
        ChunkPos landed = this.dimblend$landedChunk;
        if (landed == null) {
            landed = new ChunkPos(pos);
        }
        if (FishingAbundanceEvents.shouldBlockBite(serverLevel, landed)) {
            ci.cancel();
        }
    }
}
