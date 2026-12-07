package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.pumpjack.PumpjackHoleBlock;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import dimblend.experience.compat.cdg.PumpjackAnchorEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PumpjackHoleBlock.class, remap = false)
public abstract class PumpjackHoleWrenchMixin implements IWrenchable {
    @Inject(method = "onWrenched(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockAnchoredRotation(BlockState state, UseOnContext context,
            CallbackInfoReturnable<InteractionResult> cir) {
        if (PumpjackAnchorEvents.isAnchored(context.getLevel().getBlockEntity(context.getClickedPos()))) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }

    /** The native block inherits this default method from IWrenchable. */
    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        if (PumpjackAnchorEvents.isAnchored(context.getLevel().getBlockEntity(context.getClickedPos()))) {
            return InteractionResult.FAIL;
        }
        return IWrenchable.super.onSneakWrenched(state, context);
    }
}
