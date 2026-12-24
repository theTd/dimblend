package dimblend.experience.mixin.compat.copyfox;

import dimblend.experience.compat.copyfox.CopyfoxOcclusionRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * CopyFox 全部 11 个方块补回 {@code .noOcclusion()} 语义（需求 6：修复摆放后相邻方块面被剔除 / 透视）。
 *
 * <p><b>根因</b>：CopyFox 方块基于 {@code Blocks.IRON_BLOCK} 注册且漏了 {@code .noOcclusion()}，
 * 于是 {@code BlockBehaviour.BlockStateBase#canOcclude} 字段恒为 {@code true}、{@code canOcclude()}
 * 恒返回 {@code true}。整合包的 Sodium 0.8.13 在 {@code BlockOcclusionCache#shouldDrawSide} 直接读
 * {@code otherState.canOcclude()} 并比对 {@code getFaceOcclusionShape}——CopyFox 外接矩形薄片的贴边面
 * 是满 16×16，Sodium 于是把相邻完整方块朝向 CopyFox 的面错误剔除，看起来就是看穿背面。
 * Copycats 自家方块全部注册了 {@code .noOcclusion()}（{@code canOcclude == false}），Sodium 走
 * {@code if (!otherState.canOcclude()) return true;} 放行，绝不剔除邻居面。</p>
 *
 * <p><b>修复</b>（目标 {@code BlockBehaviour.BlockStateBase}，原版类、无条件应用；由
 * {@code DimBlendMixinPlugin} 按 {@code isLoaded("copyfoxies")} 门控，CopyFox 缺席时
 * 该 mixin 不应用且行为逐字不变）：</p>
 * <ul>
 *   <li>{@code <init>} TAIL（零目标形参 handler，形参表与目标构造器零耦合）：若方块是 CopyFox 方块
 *       （{@link CopyfoxOcclusionRules#isCopyfoxBlock(Block)}，按运行时类名前缀缓存判定），
 *       把 {@code private final boolean canOcclude} 置 {@code false}。随后 {@code initCache()}
 *       构造 {@code BlockStateBase.Cache} 时读到的就是 {@code false}，与注册时写了
 *       {@code .noOcclusion()} 完全一致，{@code solidRender} / {@code lightBlock} /
 *       {@code propagatesSkylightDown} 以及 Sodium 的面剔除一次性全修好。</li>
 *   <li>{@code canOcclude()} HEAD：双保险，CopyFox 方块恒返回 {@code false}。</li>
 * </ul>
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class CopyfoxOcclusionMixin {

    @Shadow
    @Mutable
    @Final
    private boolean canOcclude;

    @Shadow
    public abstract Block getBlock();

    @Inject(method = "<init>", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$copyfoxNoOcclusion(CallbackInfo ci) {
        if (CopyfoxOcclusionRules.isCopyfoxBlock(this.getBlock())) {
            this.canOcclude = false;
        }
    }

    @Inject(method = "canOcclude", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$copyfoxCanOccludeFalse(CallbackInfoReturnable<Boolean> cir) {
        if (CopyfoxOcclusionRules.isCopyfoxBlock(this.getBlock())) {
            cir.setReturnValue(false);
        }
    }
}