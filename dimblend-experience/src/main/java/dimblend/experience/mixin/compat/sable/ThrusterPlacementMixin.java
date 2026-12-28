package dimblend.experience.mixin.compat.sable;

import dimblend.experience.compat.sable.ThrusterMountGuard;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
public abstract class ThrusterPlacementMixin {
    @Inject(method = "place", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$checkThrusterMount(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (context.getLevel() instanceof ServerLevel level
                && ThrusterMountGuard.refusePlacement(level, context.getClickedPos(), ((BlockItem) (Object) this).getBlock())) {
            if (context.getPlayer() instanceof ServerPlayer player) {
                player.displayClientMessage(Component.translatable("message.dimblend_experience.thruster.weak_frame"), true);
                player.inventoryMenu.broadcastChanges();
                player.containerMenu.sendAllDataToRemote();
            }
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }
}
