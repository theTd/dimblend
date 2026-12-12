package dimblend.experience.mixin.compat.create;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.simibubi.create.content.fluids.OpenEndedPipe;

import dimblend.experience.compat.create.OpenEndedPipeSableAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * P3 的内层半边：{@code OpenEndedPipe$OpenEndFluidHandler} 自己也有两处
 * {@code Level#isLoaded(outputPos)}（2026-12-12，Create 6.0.10 字节码核验）。
 *
 * <p>外层 {@code OpenEndedPipe} 的两个早退点在 {@code removeFluidFromSpace} /
 * {@code provideFluidToSpace}，但网络建好之后 Create 直接拿
 * {@code provideHandler().getCapability()} 得到的 {@code OpenEndFluidHandler} 抽/送水，
 * 那两条路径（{@code fill} / {@code drainInner}）读的是<b>同一个 outer 字段</b>
 * {@code this$0.outputPos}。所以这里不重复写一套投影逻辑，只把判定转交给
 * {@link OpenEndedPipeSableAccess#dimblend$isReachableOutputLoaded}——两份调用点必须永远同一口径。</p>
 *
 * <p><b>为什么用 {@code targets} 字符串：</b>内层类是 package-private 且带 {@code $}
 * （{@code com.simibubi.create.content.fluids.OpenEndedPipe$OpenEndFluidHandler}），编译期
 * 无法直接 import，只能字符串定位 + {@code remap = false}。</p>
 *
 * <p><b>mixin 纪律：</b>{@code @Shadow @Final private this$0} 只读不写；唯一的 handler 是
 * {@code private}；{@code require = 2, allow = 2} 钉死内层类恰好两处 {@code isLoaded}
 * （{@code fill} 一处、{@code drainInner} 一处）。</p>
 */
@Mixin(targets = "com.simibubi.create.content.fluids.OpenEndedPipe$OpenEndFluidHandler", remap = false)
public abstract class OpenEndFluidHandlerSableOutputPosMixin {

    /** 编译器生成的 outer 引用（`final OpenEndedPipe this$0`）。 */
    @Shadow
    @Final
    private OpenEndedPipe this$0;

    /**
     * 内层类的两处 {@code isLoaded}：{@code fill(FluidStack, FluidAction)} 与
     * {@code drainInner(int, FluidStack, FluidAction)}。
     *
     * <p>转交给外层实现的同一判定：子层级内先复位 {@code outputPos} 到构造期基准坐标、再按当前
     * 位姿投影判加载；子层级外原样 {@code level.isLoaded(queried)}。</p>
     */
    @Redirect(
            method = {
                    "fill(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)I",
                    "drainInner(ILnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"
            },
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;isLoaded(Lnet/minecraft/core/BlockPos;)Z"),
            require = 2, allow = 2)
    private boolean dimblend$redirectIsLoaded(Level level, BlockPos queried) {
        return ((OpenEndedPipeSableAccess) this$0).dimblend$isReachableOutputLoaded(level, queried);
    }
}
