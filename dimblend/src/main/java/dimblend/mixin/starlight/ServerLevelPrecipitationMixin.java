package dimblend.mixin.starlight;

import cn.leolezury.eternalstarlight.common.util.ESWeatherUtil;
import dimblend.compat.starlight.StarlightBand;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets ES's active weather act on blocks inside rotating starlight bands.
 *
 * <p>ES's own {@code ServerLevelMixin} only calls {@code tickBlock} for
 * {@code eternal_starlight:starlight}; {@code tickBlock} is where {@code MeteorShowerWeather}
 * spawns the aethersent meteors. Vanilla calls {@code tickPrecipitation} for every loaded chunk
 * regardless of rain (1/48 chance per chunk tick), so once the dimension gate is replaced by the
 * band gate the rotating level gets meteors only over its starlight columns — a nether or
 * overworld band never sees an ES meteor.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelPrecipitationMixin {
    @Inject(method = "tickPrecipitation", at = @At("RETURN"))
    private void dimblend$tickStarlightBandPrecipitation(BlockPos pos, CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (!StarlightBand.isRotating(level)) {
            return;
        }
        if (!StarlightBand.isStarlightColumn(level, pos.getX())) {
            return;
        }
        ESWeatherUtil.getOrCreateWeathers(level).getActiveWeather().ifPresent(instance ->
                instance.getWeather().tickBlock(level, instance.ticksSinceStarted, pos));
    }
}
