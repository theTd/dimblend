package dimblend.experience.mixin.compat.create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import dimblend.experience.compat.create.KineticWrenchGuard;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 统一拦截 Create {@link WrenchItem#useOn} 的扳手旋转与潜行拆除，落地：
 * <ol>
 *   <li>应力表 / 转速表自定义单端半轴扳手旋转（豁免停机）；</li>
 *   <li>动力部件旋转需转速为 0（否则 hotbar 提示「我最好停机后再编辑」）；</li>
 *   <li>动力部件运转中拆除先拦下或仅拆外壳并提示「我最好停机后再编辑(再次拆除将生效)」，4 秒内再拆生效。</li>
 * </ol>
 */
@Mixin(value = WrenchItem.class, remap = false)
public abstract class WrenchItemKineticGuardMixin {

    @WrapOperation(
            method = "useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/content/equipment/wrench/IWrenchable;onWrenched("
                            + "Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/item/context/UseOnContext;)"
                            + "Lnet/minecraft/world/InteractionResult;"
            ),
            require = 1,
            allow = 1
    )
    private InteractionResult dimblend$guardWrenchRotate(
            IWrenchable actor, BlockState state, UseOnContext context, Operation<InteractionResult> original) {
        return KineticWrenchGuard.handleWrenchUse(
                actor, state, context, false, () -> original.call(actor, state, context));
    }

    @WrapOperation(
            method = "useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/content/equipment/wrench/IWrenchable;onSneakWrenched("
                            + "Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/item/context/UseOnContext;)"
                            + "Lnet/minecraft/world/InteractionResult;"
            ),
            require = 1,
            allow = 1
    )
    private InteractionResult dimblend$guardWrenchDismantle(
            IWrenchable actor, BlockState state, UseOnContext context, Operation<InteractionResult> original) {
        return KineticWrenchGuard.handleWrenchUse(
                actor, state, context, true, () -> original.call(actor, state, context));
    }
}
