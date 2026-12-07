package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.pumpjack.PumpjackBearingBlockEntity;
import com.jesz.createdieselgenerators.content.pumpjack.PumpjackCrankBlockEntity;
import com.jesz.createdieselgenerators.content.pumpjack.PumpjackHoleBlockEntity;
import com.jesz.createdieselgenerators.contraption.PumpjackHeadMovementBehaviour;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import dimblend.experience.compat.cdg.PumpjackHoleAccess;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = PumpjackHeadMovementBehaviour.class, remap = false)
public abstract class PumpjackHeadMovementMixin {
    @WrapOperation(method = "tick(Lcom/simibubi/create/content/contraptions/behaviour/MovementContext;)V",
            at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, target =
                    "Lcom/jesz/createdieselgenerators/content/pumpjack/PumpjackHoleBlockEntity;headPos:I"),
            require = 1, allow = 1)
    private void dimblend$sipWhileCrankAdvances(PumpjackHoleBlockEntity hole, int headPos, Operation<Void> original,
            @Local(argsOnly = true) MovementContext context, @Local PumpjackBearingBlockEntity bearing) {
        original.call(hole, headPos);
        // The head reaches this field write every working tick before it checks for a completed stroke.
        if (!context.world.isClientSide && !bearing.isStalled()
                && bearing.crankAngle != context.data.getFloat("OldCrankAngle")
                && context.world.getBlockEntity(bearing.crankPos) instanceof PumpjackCrankBlockEntity crank
                && Math.abs(crank.getSpeed()) >= 8 && crank.getBearing() == bearing
                && hole instanceof PumpjackHoleAccess access) {
            access.dimblend$sipFracturingWater();
        }
    }
}
