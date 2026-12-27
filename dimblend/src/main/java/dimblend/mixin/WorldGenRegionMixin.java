package dimblend.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.worldgen.FeatureWallClamp;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(WorldGenRegion.class)
public abstract class WorldGenRegionMixin {
    // NeoForge 21.1.249 has three returns (upgrade height, success, write radius).
    @ModifyReturnValue(method = "ensureCanWrite", at = @At("RETURN"), require = 3, allow = 3)
    private boolean dimblend$respectFeatureWall(boolean allowed, BlockPos pos) {
        return allowed && FeatureWallClamp.permits((WorldGenRegion) (Object) this, pos.getX());
    }
}
