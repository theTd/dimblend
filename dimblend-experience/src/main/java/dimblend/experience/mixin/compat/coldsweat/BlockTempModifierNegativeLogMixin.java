package dimblend.experience.mixin.compat.coldsweat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.momosoftworks.coldsweat.api.temperature.modifier.BlockTempModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 修复 Cold Sweat 2.4.2 {@code BlockTempModifier#calculate} 对数冷源求幂产生 {@code NaN} 的缺陷（2026-12-30）。
 *
 * <p>{@code BlockTempModifier#calculate} 在 {@code blockTemp.logarithmic() == true} 分支执行
 * {@code Math.pow(Math.pow(blockTempTotal, 1.923076923076923) + tempToAdd, 0.52)}（字节码偏移 685/694，
 * 恰好 2 处调用，且 {@code SublevelBlockTempModifier} 继承并直接委托到此方法）。
 * 负温冷源（如同位素发电机 {@code HIGH_200F_LOG}）令底数为负，非整数次幂返回 {@code NaN} 导致制冷彻底失效。
 * 正底数/零保持原调用逐位一致，负有限底数改为奇对称保号求幂 {@code -original.call(-base, exp)}。</p>
 */
@Mixin(value = BlockTempModifier.class, remap = false)
public abstract class BlockTempModifierNegativeLogMixin {

    @WrapOperation(
            method = "calculate(Lnet/minecraft/world/entity/LivingEntity;Lcom/momosoftworks/coldsweat/api/util/Temperature$Trait;)Ljava/util/function/Function;",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;pow(DD)D"),
            require = 2,
            allow = 2)
    private double dimblend$signedLogarithmicPow(double base, double exp, Operation<Double> original) {
        if (base < 0.0D && Double.isFinite(base)) {
            return -original.call(-base, exp);
        }
        return original.call(base, exp);
    }
}
