package dimblend.mixin.starlight;

import cn.leolezury.eternalstarlight.common.client.renderer.world.ESSkyRenderer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.DimBlendRegistries;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps Eternal Starlight's dead star fully visible inside {@code dimblend:rotating}.
 *
 * <p><b>What ES does.</b> {@code ESSkyRenderer#renderSky} computes the dead star's alpha from
 * {@code 1 - rainLevel}: first {@code level.getRainLevel(partialTick)}, then — when
 * {@code ClientWeatherState.weather} is non-null — {@code weather.modifyRainLevel(...)}, else its
 * own 0.12/tick lerp seeded from {@code ClientWeatherState.levelTarget}; then
 * {@code RenderSystem.setShaderColor(1, 1, 1, 1 - rainLevel)}. ES treats its weather as sky
 * occlusion and drives that level to 1, which makes the disk fully transparent. The starfield does
 * not use this alpha (it is drawn with 1), so the visible symptom is "stars are there, the moon is
 * gone".
 *
 * <p><b>What this patch does.</b> Only the third {@code setShaderColor} call in
 * {@code renderSky} — bytecode offset 525 in the shipped
 * {@code eternalstarlight-0.9.0+1.21.1+neoforge} jar, ordinal 2, the one immediately before
 * {@code DEAD_STAR_LOCATION} is bound — is wrapped: in the rotating dimension alpha is forced to
 * {@code 1.0F}, every other dimension passes the original alpha through. Nothing else changes:
 * the starfield alpha, the sun-angle math, the end-of-method state restore and ES's real
 * {@code eternal_starlight:starlight} occlusion all keep upstream semantics. Reading the weather
 * is not needed because a forced alpha is immune to whichever channel wrote the rain level (the
 * rotating client's own weather flag, a stale {@code ClientWeatherState} or a vanilla
 * cross-dimension {@code STOP_RAINING}).
 *
 * <p>Client-only mixin, listed under {@code client} in {@code dimblend.starlight.mixins.json};
 * the config's plugin already gates the whole file on Eternal Starlight being present, and the
 * class lives in the {@code dimblend.mixin} package as the AGENTS.md rule requires. The handler is
 * private static because the target method is static.
 */
@Mixin(value = ESSkyRenderer.class, remap = false)
public abstract class ESSkyRendererMixin {

    /** Only ordinal 2 sits immediately before {@code DEAD_STAR_LOCATION} is bound and drawn. */
    @WrapOperation(
            method = "renderSky(Lnet/minecraft/client/multiplayer/ClientLevel;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;FLnet/minecraft/client/Camera;Ljava/lang/Runnable;)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderColor(FFFF)V",
                    ordinal = 2,
                    remap = false),
            remap = false,
            require = 1,
            allow = 1
    )
    private static void dimblend$keepDeadStarVisible(
            float red,
            float green,
            float blue,
            float alpha,
            Operation<Void> original,
            @Local(argsOnly = true) ClientLevel level
    ) {
        original.call(red, green, blue,
                level.dimension().equals(DimBlendRegistries.ROTATING_LEVEL) ? 1.0F : alpha);
    }
}
