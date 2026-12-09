package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.Contraption;
import dimblend.experience.compat.bowls.MovingBowlData;
import dimblend.experience.compat.bowls.PlacedBowlData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = Contraption.class, remap = false)
abstract class ContraptionBowlDataMixin {
    @ModifyReturnValue(method = "capture", at = @At("RETURN"), require = 1, allow = 1)
    private Pair<StructureBlockInfo, BlockEntity> dimblend$captureBowl(Pair<StructureBlockInfo, BlockEntity> captured,
                                                                      Level level, BlockPos pos) {
        StructureBlockInfo info = captured.getLeft();
        if (!PlacedBowlData.ceramic(level, pos, info.state())) {
            return captured;
        }
        return Pair.of(MovingBowlData.withBowl(info, true), captured.getRight());
    }

    @WrapOperation(method = "addBlocksToWorld", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlock"
                    + "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1, allow = 1)
    private boolean dimblend$restoreBowl(Level level, BlockPos pos, BlockState state, int flags,
                                          Operation<Boolean> original, @Local StructureBlockInfo info) {
        boolean placed = original.call(level, pos, state, flags);
        if (placed && MovingBowlData.isCeramic(info) && PlacedBowlData.center(pos, state).equals(pos)) {
            PlacedBowlData.record(level, pos, state, true);
        }
        return placed;
    }
}
