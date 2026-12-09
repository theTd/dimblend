package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dimblend.experience.compat.bowls.PlacedBowlData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ServerPlayerGameMode.class)
abstract class PlacedBowlBreakMixin {
    @Shadow private ServerLevel level;

    @WrapMethod(method = "destroyBlock", require = 1, allow = 1)
    private boolean dimblend$preserveBowlForDrops(BlockPos pos, Operation<Boolean> original) {
        // Player loot is evaluated after the block has already been removed.
        return PlacedBowlData.breakWithSnapshot(this.level, pos, () -> original.call(pos));
    }
}
