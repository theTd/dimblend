package dimblend.blocks.mixin.compat.createpropulsion;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.blocks.compat.createpropulsion.CableBracketSupport;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 扳手先拆 cable 支架。
 *
 * <p>{@code FeCableBlock#onWrenched}（{@code createpropulsion-1.1.4.jar} javap：
 * {@code public InteractionResult onWrenched(BlockState, UseOnContext)}，非 final 单方法）在服务端
 * 会 {@code refreshConnections + setBlockAndUpdate} 翻转点击面的 {@code *_disabled}；直接叠加
 * "有支架就先拆"的语义只能拦在 {@code HEAD}：拆到支架就 {@code SUCCESS} 短路，
 * 这一下不再改形状（与 Create 流体管道 {@code IWrenchableWithBracket#onWrenched} 的顺序一致）。</p>
 *
 * <p>没支架时什么都不做、回落原方法。潜行扳手不走 {@code onWrenched}（{@code IWrenchable#onSneakWrenched}
 * 默认实现直接拆方块），支架由 {@code onRemove} 掉落，符合"拆方块就连支架一起掉"。</p>
 *
 * <p>客户端同样注入：{@code onWrenched} 在客户端只回 {@code SUCCESS} 不改状态，若本地已缓存支架，
 * 先摘掉能立刻消掉 quad；服务端随后用同一路径拆真支架并同步。</p>
 */
@Pseudo
@Mixin(targets = "dev.propulsionteam.propulsionsimulated.content.cable.fe.FeCableBlock", remap = false)
public class FeCableWrenchMixin {

    @Inject(method = "onWrenched", at = @At("HEAD"), cancellable = true, remap = false, require = 1, allow = 1)
    private void dimblend$removeBracketFirst(BlockState state, UseOnContext context,
            CallbackInfoReturnable<InteractionResult> cir) {
        if (CableBracketSupport.tryRemoveBracket(context)) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        }
    }
}
