package dimblend.mixin.starlight;

import cn.leolezury.eternalstarlight.common.weather.MeteorShowerWeather;
import dimblend.compat.starlight.StarlightBand;
import dimblend.compat.starlight.StarlightWeatherController;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps ES's meteor-shower effects inside starlight bands when the weather runs in
 * {@code dimblend:rotating}.
 *
 * <p>Two gates:
 * <ul>
 *   <li>{@code canStart}: natural random starts are suppressed while a band player is in the entry
 *       stretch (or the band is empty). The guaranteed 40% shower is started directly by
 *       {@link StarlightWeatherController}, not through {@code canStart}.</li>
 *   <li>{@code serverTick}: ES spawns TinyCreteor above every player in the level. Redirecting
 *       {@code level.players()} to the starlight-band subset keeps the spawning logic in ES
 *       (no copied spawn block) while never dropping an exploding mob on a non-starlight band.
 *       In the real starlight dimension the list is returned untouched.</li>
 * </ul>
 */
@Mixin(MeteorShowerWeather.class)
public abstract class MeteorShowerWeatherMixin {
    @Inject(method = "canStart", at = @At("HEAD"), cancellable = true)
    private void dimblend$suppressNaturalStartInEntryStretch(
            ServerLevel level, CallbackInfoReturnable<Boolean> cir) {
        if (StarlightBand.isRotating(level)) {
            cir.setReturnValue(StarlightWeatherController.naturalMeteorStartAllowed(level));
        }
    }

    @Redirect(
            method = "serverTick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;players()Ljava/util/List;"))
    private List<ServerPlayer> dimblend$playersInStarlightBands(ServerLevel level) {
        List<ServerPlayer> players = level.players();
        if (!StarlightBand.isRotating(level)) {
            return players;
        }
        List<ServerPlayer> filtered = new ArrayList<>(players.size());
        for (ServerPlayer player : players) {
            if (StarlightBand.isStarlightColumn(level, player.getBlockX())) {
                filtered.add(player);
            }
        }
        return filtered;
    }
}
