package dimblend.experience.mixin.compat.water;

import com.mikoalopex.createfirefightingadd.content.fluids.water_intake.WaterIntakeBlock;
import com.mikoalopex.createfirefightingadd.content.fluids.water_intake.WaterIntakeBlockEntity;
import dimblend.experience.compat.water.FilterWaterStatus;
import dimblend.experience.compat.water.WaterFluids;
import dimblend.experience.compat.water.WaterRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.mikoalopex.createfirefightingadd.content.fluids.water_intake.WaterIntakeBlockEntity", remap = false)
public abstract class IntakeTransferWaterMixin {

    @Inject(method = "pushFluidDirectly", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$restrictRawWaterTargets(IFluidHandler target, int rate, CallbackInfo ci) {
        WaterIntakeBlockEntity intake = (WaterIntakeBlockEntity) (Object) this;
        var level = intake.getLevel();
        var face = intake.getBlockState().getValue(WaterIntakeBlock.FACING).getOpposite();
        var destination = intake.getBlockPos().relative(face);
        var targetId = WaterFluids.blockId(level.getBlockState(destination));
        if (!WaterRules.acceptsDirtyPipeWater(targetId)) {
            ci.cancel();
            return;
        }
        IFluidHandler source = intake.getTankCapability();
        int supply = Math.min(rate, source.getFluidInTank(0).getAmount());
        FilterWaterStatus.record(level, destination, supply);
    }

    @Inject(method = "tryFillCauldron", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$refuseCauldron(BlockPos pos, BlockState state, int rate, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}
