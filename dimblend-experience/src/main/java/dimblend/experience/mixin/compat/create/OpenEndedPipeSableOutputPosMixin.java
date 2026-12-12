package dimblend.experience.mixin.compat.create;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.simibubi.create.content.fluids.OpenEndedPipe;

import dimblend.experience.compat.create.OpenEndedPipeSableAccess;
import dimblend.experience.compat.create.OpenEndedPipeSableOutput;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * P3：Sable 子层级上的 {@code OpenEndedPipe} 必须按<b>管子所在位置</b>而不是缓存的世界坐标
 * 判区块加载（2026-12-12，Create 6.0.10 + Sable 2.0.5 字节码核验）。
 *
 * <p>根因：</p>
 * <ol>
 * <li>Create 的 {@code OpenEndedPipe(BlockFace)} 构造器把 {@code outputPos} 定成
 * {@code location.getConnectedPos()}——对子层级 = <b>plot 坐标</b>；
 * {@code fromNBT} 走同一个构造器。</li>
 * <li>Sable 的 {@code OpenEndedPipeMixin} 用 {@code @Redirect(Level#getBlockState)} 把它换成
 * {@code runIncludingSubLevels}：命中子层级方块时把 {@code outputPos} 改写成<b>世界坐标</b>；
 * 同时它顺手 {@code this.outputPos = this.sable$plotOutputPos}，所以字段在两种取值间来回跳。</li>
 * <li>Create 的 {@code removeFluidFromSpace} / {@code provideFluidToSpace}（以及内层 handler 的
 * {@code fill} / {@code drainInner}）首行都是 {@code if (!world.isLoaded(outputPos)) return}。
 * Sable 不拦 {@code isLoaded}，于是字段若停在旧世界坐标、而子层级已经移走 —— {@code isLoaded}
 * 为假，抽/送水永久空转。</li>
 * </ol>
 *
 * <p>修法（本类只负责外层类的两处调用点）：</p>
 * <ul>
 *   <li><b>构造期抓一次不可变的基准坐标</b>：{@code @Inject} 构造器 TAIL，把
 *       {@code location.getConnectedPos()} 存进 {@code dimblend$canonicalOutputPos}。构造期字段
 *       一定还是管子面坐标，比“懒初始化”稳（不必赌第一次 {@code manageSource} 的时机），也不会
 *       被 Sable 的 redirect 污染。</li>
 *   <li><b>判加载前先复位再投影</b>：{@link #dimblend$isReachableOutputLoaded} 在子层级内把
 *       {@code outputPos} 复位成基准坐标（后续 Sable 的 {@code getBlockState} redirect 会再按需
 *       改写成新世界坐标），然后判 {@code projectBlock(level, 基准坐标)} 的加载状态。</li>
 *   <li><b>注入点显式点名两个方法</b>：{@code removeFluidFromSpace(Z)…FluidStack} /
 *       {@code provideFluidToSpace(FluidStack;Z)Z}，{@code require = 2, allow = 2} 钉死外层类
 *       恰好这两处 {@code Level#isLoaded}。Create 版本漂移（多/少一处）直接启动期报错，
 *       不会静默半修。</li>
 * </ul>
 *
 * <p><b>内层 handler 的两处 {@code isLoaded} 不在本类目标内</b>（它们在
 * {@code OpenEndedPipe$OpenEndFluidHandler}），由
 * {@link OpenEndFluidHandlerSableOutputPosMixin} 调同一个接口方法，两条路径共用一份判定。</p>
 *
 * <p><b>mixin 纪律：</b>{@code @Shadow} 只有两个 private 实例字段；{@code @Unique} 只加在私有字段上；
 * 接口方法 {@code dimblend$isReachableOutputLoaded} 实现 {@link OpenEndedPipeSableAccess}，
 * 按 Java 规则必须是 {@code public}（这是接口实现，不受 “mixin 成员一律 private” 限制，
 * 也不能加 {@code @Unique}），其余方法全部 {@code private}。</p>
 */
@Mixin(value = OpenEndedPipe.class, remap = false)
public abstract class OpenEndedPipeSableOutputPosMixin implements OpenEndedPipeSableAccess {

    @Shadow
    private BlockPos pos;

    @Shadow
    private BlockPos outputPos;

    /** 构造期的管子面坐标（plot 坐标），整个生命周期不变；Sable 的 redirect 不会碰它。 */
    @Unique
    private BlockPos dimblend$canonicalOutputPos;

    /** 构造器是唯一可信的抓取点：此刻 {@code outputPos = location.getConnectedPos()} 还没被改写。 */
    @Inject(method = "<init>(Lnet/createmod/catnip/math/BlockFace;)V", at = @At("TAIL"),
            require = 1, allow = 1)
    private void dimblend$captureCanonicalOutputPos(BlockFace location, CallbackInfo ci) {
        dimblend$canonicalOutputPos = location.getConnectedPos();
    }

    @Override
    public boolean dimblend$isReachableOutputLoaded(Level level, BlockPos queried) {
        // 非子层级（含 sable 缺席、构造期未抓到）：逐字回退 Create 原判据。
        // level 在 Create 四个调用点都由调用方先行判空，这里的 null 分支只是语义兜底。
        if (level == null || pos == null || dimblend$canonicalOutputPos == null
                || !OpenEndedPipeSableOutput.inSubLevel(level, pos)) {
            return level.isLoaded(queried);
        }
        outputPos = dimblend$canonicalOutputPos;
        return level.isLoaded(OpenEndedPipeSableOutput.projectBlock(level, dimblend$canonicalOutputPos));
    }

    /**
     * 外层类的两处 {@code isLoaded}：{@code removeFluidFromSpace(Z)} 与
     * {@code provideFluidToSpace(FluidStack;Z)}。字节码核对（6.0.10）确认外层类恰好 2 处。
     */
    @Redirect(
            method = {
                    "removeFluidFromSpace(Z)Lnet/neoforged/neoforge/fluids/FluidStack;",
                    "provideFluidToSpace(Lnet/neoforged/neoforge/fluids/FluidStack;Z)Z"
            },
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;isLoaded(Lnet/minecraft/core/BlockPos;)Z"),
            require = 2, allow = 2)
    private boolean dimblend$redirectIsLoaded(Level level, BlockPos queried) {
        return dimblend$isReachableOutputLoaded(level, queried);
    }
}
