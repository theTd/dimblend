package dimblend.experience.mixin.compat.firefightingadd;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import dimblend.experience.compat.firefighting.FireFightingWrenchRotation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 恢复 {@code createfirefightingadd} 高压水泵与流量计的扳手旋转能力。
 *
 * <p>目标为接口默认方法 {@code FireFightingWrenchableBlock#onWrenched}（原实现直接返回
 * {@code PASS}），仅对高压水泵与流量计生效，其余消防方块维持原状。</p>
 */
@Pseudo
@Mixin(targets = "com.mikoalopex.createfirefightingadd.content.blocks.FireFightingWrenchableBlock", remap = false)
public interface FireFightingWrenchFixMixin {

    @Inject(
            method = "onWrenched(Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1
    )
    private void dimblend$allowPumpAndFlowMeterRotation(
            BlockState state, UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (this instanceof Block block && this instanceof IWrenchable wrenchable
                && FireFightingWrenchRotation.isTargetBlock(block)) {
            cir.setReturnValue(FireFightingWrenchRotation.rotate(wrenchable, state, context));
        }
    }
}
