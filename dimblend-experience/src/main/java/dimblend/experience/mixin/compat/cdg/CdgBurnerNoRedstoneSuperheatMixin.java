package dimblend.experience.mixin.compat.cdg;

import dimblend.experience.compat.cdg.CdgBurnerHeat;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.jesz.createdieselgenerators.content.burner.BurnerBlockEntity", remap = false)
public abstract class CdgBurnerNoRedstoneSuperheatMixin {
    @Shadow private int redstonePower;
    @Shadow private float heat;

    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(FF)F"),
            require = 1, allow = 1)
    private float dimblend$useMechanicalValve(float valve, float redstoneBoost) {
        return CdgBurnerHeat.effectiveValve(valve, redstoneBoost);
    }

    @Inject(method = "tickAudio", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$clearRedstoneForAudio(CallbackInfo ci) {
        redstonePower = 0;
    }

    @Inject(method = "read", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$clearSavedRedstone(CompoundTag tag, HolderLookup.Provider registries,
            boolean clientPacket, CallbackInfo ci) {
        if (!clientPacket && redstonePower != 0) {
            // Old saves can carry already-boosted heat. The next tick recalculates it from the valve.
            heat = -1.0F;
        }
        redstonePower = 0;
    }
}
