package dimblend.blocks.mixin.compat.create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.redstone.link.LinkHandler;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitchBlock;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = LinkHandler.class, remap = false)
public abstract class LinkHandlerPullRingSwitchMixin {
    @WrapOperation(method = "onBlockActivated", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/foundation/utility/RaycastHelper;rayTraceRange(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;D)Lnet/minecraft/world/phys/BlockHitResult;"),
            require = 1, allow = 1)
    private static BlockHitResult dimblend$usePickedPlate(Level level, Player player, double range,
            Operation<BlockHitResult> original, @Local(argsOnly = true) PlayerInteractEvent.RightClickBlock event) {
        if (level.getBlockState(event.getPos()).getBlock() instanceof PullRingSwitchBlock) {
            return PullRingSwitchBlock.isPassingToOffhandWrench(player, event.getHand()) ? null : event.getHitVec();
        }
        return original.call(level, player, range);
    }
}
