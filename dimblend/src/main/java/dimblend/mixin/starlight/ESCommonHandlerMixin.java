package dimblend.mixin.starlight;

import cn.leolezury.eternalstarlight.common.handler.ESCommonHandler;
import dimblend.compat.starlight.StarlightWeatherController;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs the rotating-level weather controller from ES's own per-level tick hook.
 *
 * <p>ES's {@code onLevelTick} body only acts for {@code eternal_starlight:starlight}; the
 * controller returns immediately for every other level, so this mixin is a no-op outside
 * {@code dimblend:rotating}. The handler is private static because the target is static
 * (AGENTS.md: mixin members stay private; nothing is merged into ES's class).
 */
@Mixin(ESCommonHandler.class)
public abstract class ESCommonHandlerMixin {
    @Inject(method = "onLevelTick", at = @At("HEAD"))
    private static void dimblend$tickRotatingStarlightWeather(ServerLevel level, CallbackInfo ci) {
        StarlightWeatherController.tick(level);
    }
}
