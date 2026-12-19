package dimblend.spyglass.mixin;

import dimblend.spyglass.client.SpyglassZoomState;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Replaces the vanilla spyglass field-of-view modifier ({@code 0.1F}) with the three-step scroll
 * zoom level from {@link SpyglassZoomState}.
 *
 * <p>{@code AbstractClientPlayer#getFieldOfViewModifier()F} returns a hard-coded {@code 0.1F} when
 * in first person and {@code isScoping()} — verified against the NeoForge 21.1.249 bytecode, that
 * {@code ldc float 0.1f} appears exactly once in the method. Everything downstream (the 0.5/tick
 * {@code tickFov} smoothing, the {@code [0.1F, 1.5F]} clamp, {@code getFov}, the projection matrix,
 * the hand FOV and {@code ViewportEvent.ComputeFov}) keeps working unchanged.
 *
 * <p>Client-only mixin ({@code dimblend_spyglass.mixins.json} {@code "client"} list). Mixin
 * hygiene: this class lives in the mixin package and exposes nothing but a private instance
 * handler.
 */
@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerFovMixin {

    /**
     * Swaps the spyglass {@code 0.1F} return for the current zoom level's modifier: {@code 0.55F}
     * (50% zoom strength, default on raising the spyglass), {@code 0.325F} (75%) or {@code 0.10F}
     * (100%, vanilla native zoom).
     */
    @ModifyConstant(
            method = "getFieldOfViewModifier()F",
            constant = @Constant(floatValue = 0.1F),
            require = 1,
            allow = 1)
    private float dimblend_spyglass$zoomFov(float original) {
        return SpyglassZoomState.modifierForLevel(SpyglassZoomState.level());
    }
}