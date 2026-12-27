package dimblend.blocks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.blocks.compat.enderstorage.TrainChestCoordinator;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer", remap = false)
abstract class TrainChestTicketMixin {
    // Sable 2.0.5: each method has one success and one failure IRETURN.
    @Inject(method = {"addForceLoadTicket", "removeForceLoadTicket"}, at = @At("RETURN"), require = 4, allow = 4)
    private void dimblendBlocks$ticketChanged(ServerSubLevel sub, SubLevelLoadingTicketType<?> type,
            Object key, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ()) {
            TrainChestCoordinator.topologyChanged(sub.getLevel());
        }
    }
}
