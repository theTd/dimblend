package dimblend.experience.mixin.compat.water;

import dimblend.experience.compat.water.OpenEndedPipeWaterVoidRules;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 批次 1220（Q5 锁定 {@code void_all_water_open_end}）：开口端管道向世界排任何水（净水 + 脏水）
 * 一律直接销毁、不放置任何水方块，等价于排入空的创造模式流体储罐。
 *
 * <p>Create 6.0.10 {@code OpenEndedPipe} 字节码（{@code javap -p -c} 核验）：
 * <span style="font-family:monospace">OpenEndedPipe$OpenEndFluidHandler#fill(FluidStack, FluidAction)I</span>
 * 先 {@code provideFluidToSpace(resource, true)} 判空位，再 {@code super.fill} 入 1000 mB 内部罐，
 * 罐满/无方块形态时 {@code provideFluidToSpace(contained, false)} 调
 * {@code world.setBlock(...)} 放水（{@code provideFluidToSpace} 仅被 {@code fill} 调用两处）。</p>
 *
 * <p>因此在 {@code fill} 的 {@code HEAD} 对水直接短路：返回
 * {@link OpenEndedPipeWaterVoidRules#voidedFillAmount(FluidStack)}（= 收到的全额，模拟与执行一致），
 * 不写内部罐、不进 {@code provideFluidToSpace}、不触发 {@code OpenPipeEffectHandler}，
 * 连续泵入脏水/净水时永不卡死、永不爆满、永不往世界放水。非水流体照常走原版逻辑。</p>
 *
 * <p><b>抽水方向不受影响</b>：{@code drain} / {@code drainInner} / {@code removeFluidFromSpace}
 * 一概不碰，管道从世界舀水的功能保持原样。</p>
 *
 * <p><b>为什么用 targets 字符串</b>：{@code OpenEndFluidHandler} 是 package-private 内部类，
 * 编译期无法直接 import（与既有 {@code OpenEndFluidHandlerSableOutputPosMixin} 同口径）；
 * 同类的 {@code @Redirect isLoaded} 在方法体内，与本 {@code HEAD} 注入互不干扰。</p>
 */
@Mixin(targets = "com.simibubi.create.content.fluids.OpenEndedPipe$OpenEndFluidHandler", remap = false)
public abstract class OpenEndedPipeWaterVoidMixin {

    @Inject(method = "fill(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)I",
            at = @At("HEAD"), cancellable = true, remap = false, require = 1, allow = 1)
    private void dimblend$voidWaterAtOpenEnd(FluidStack resource, IFluidHandler.FluidAction action,
            CallbackInfoReturnable<Integer> cir) {
        if (OpenEndedPipeWaterVoidRules.shouldVoidOpenEndFill(resource)) {
            cir.setReturnValue(OpenEndedPipeWaterVoidRules.voidedFillAmount(resource));
        }
    }
}