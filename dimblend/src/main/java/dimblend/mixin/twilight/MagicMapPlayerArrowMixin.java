package dimblend.mixin.twilight;

import dimblend.compat.MagicMapChartingRules;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import twilightforest.item.mapdata.TFMagicMapData;

/**
 * Projects the carrier's position when {@link MapItemSavedData#tickCarriedBy} places the player
 * arrow on a {@link TFMagicMapData}. Without this a player standing on a Sable vehicle would see
 * their arrow at the plot coordinate while the map's terrain and spyglass banners use world
 * coordinates. Non-magic maps keep vanilla behaviour untouched.
 */
@Mixin(MapItemSavedData.class)
public abstract class MagicMapPlayerArrowMixin {

    @Redirect(
            method = "tickCarriedBy",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getX()D"),
            require = 1,
            allow = 1
    )
    private double dimblend$projectCarrierX(Player carrier) {
        Vec3 world = dimblend$projectedCarrier(carrier);
        return world != null ? world.x : carrier.getX();
    }

    @Redirect(
            method = "tickCarriedBy",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getZ()D"),
            require = 1,
            allow = 1
    )
    private double dimblend$projectCarrierZ(Player carrier) {
        Vec3 world = dimblend$projectedCarrier(carrier);
        return world != null ? world.z : carrier.getZ();
    }

    private Vec3 dimblend$projectedCarrier(Player carrier) {
        if (!((Object) this instanceof TFMagicMapData)) {
            return null;
        }
        return MagicMapChartingRules.projectedWorldPosition(carrier.level(), carrier);
    }
}