package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.kinetics.gauge.GaugeBlock;
import dimblend.experience.compat.create.GaugeHalfShaftHelper;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 记录玩家放置应力表/转速表时点击的附着面，供随后初始化半轴方向时优先贴合该侧动力。 */
@Mixin(value = GaugeBlock.class, remap = false)
public abstract class GaugeBlockPlacementMixin {

    @Inject(
            method = "getStateForPlacement(Lnet/minecraft/world/item/context/BlockPlaceContext;)"
                    + "Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private void dimblend$captureGaugePlacementFace(
            BlockPlaceContext context, CallbackInfoReturnable<BlockState> cir) {
        if (context != null && !context.getLevel().isClientSide) {
            GaugeHalfShaftHelper.rememberPlacementClick(context.getClickedFace());
        }
    }
}
