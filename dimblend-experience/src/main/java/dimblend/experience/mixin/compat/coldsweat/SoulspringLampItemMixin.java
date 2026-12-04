package dimblend.experience.mixin.compat.coldsweat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.momosoftworks.coldsweat.common.item.SoulspringLampItem;
import com.momosoftworks.coldsweat.core.init.ModItemComponents;
import com.momosoftworks.coldsweat.data.item_component.SoulspringLampData;

import dimblend.experience.compat.coldsweat.SoulspringLampRules;
import dimblend.experience.exploration.RotatingDimension;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 灵魂之泉灯：容量回到 ColdSweat 原版 64（2026-12-04 回退 256 实验），同时保留
 * 「旋转维度可点亮」的加性维度门。
 *
 * <p>三个口子构成完整的 64 上限：</p>
 * <ul>
 *   <li>{@code getFuel} RETURN：所有读取方（发光强度、燃料条、消耗判定、护目镜）拿到
 *       的值都 ≤ 64，NaN/±Inf 归 0——老存档里 256 的灯不会先画出一根溢出的条；</li>
 *   <li>{@code setFuel} HEAD：所有写入方（{@code addFuel}、燃料补充、我们的写回）都被
 *       夹到 [0, 64]，新数据不可能再超过 64；</li>
 *   <li>{@code inventoryTick} HEAD（服务端）：已有灯若组件里还躺着 &gt;64 或非有限的
 *       {@code fuel}，一次性写回归一化。写回走 {@code setFuel}，它只替换
 *       {@code SoulspringLampData} 的 fuel 字段，{@code lit} 与其它组件原样保留。</li>
 * </ul>
 *
 * <p>为什么不直接读 {@code getFuel} 判断"超限"：{@code getFuel} 已被上面的 RETURN
 * 注入夹过，永远看不到原始超限值；写回必须读组件本体
 * （{@code ModItemComponents.SOULSPRING_LAMP_DATA}）。</p>
 *
 * <p>维度门保持原样：{@code inventoryTick} 里唯一的 {@code List#contains} 是
 * {@code ConfigSettings.LAMP_DIMENSIONS.get(...).contains(dimensionTypeRegistration())}，
 * 只做 {@code original || RotatingDimension.is(level)}——用户自己的 "Valid Dimensions"
 * 配置一格都不改。</p>
 */
@Mixin(value = SoulspringLampItem.class, remap = false)
public abstract class SoulspringLampItemMixin {

    /** 读：夹到 [0, 64]，NaN/±Inf → 0。 */
    @Inject(method = "getFuel(Lnet/minecraft/world/item/ItemStack;)D",
            at = @At("RETURN"), cancellable = true, remap = false, require = 1, allow = 1)
    private static void dimblend$clampFuelRead(ItemStack stack, CallbackInfoReturnable<Double> cir) {
        cir.setReturnValue(SoulspringLampRules.clampFuel(cir.getReturnValueD()));
    }

    /** 写：入参先夹到 [0, 64]，所有写路径共用这一道。 */
    @ModifyVariable(method = "setFuel(Lnet/minecraft/world/item/ItemStack;D)V",
            at = @At("HEAD"), argsOnly = true, remap = false, require = 1, allow = 1)
    private static double dimblend$clampFuelWrite(double fuel) {
        return SoulspringLampRules.clampFuel(fuel);
    }

    /**
     * 已有灯的超限燃料一次性写回（服务端）。{@code inventoryTick} 第一句就判
     * {@code level.isClientSide}，注入点在它之前，所以客户端由这里显式短路。
     */
    @Inject(method = "inventoryTick(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;IZ)V",
            at = @At("HEAD"), remap = false, require = 1, allow = 1)
    private void dimblend$rewriteLegacyFuel(ItemStack stack, Level level, Entity entity,
            int slot, boolean selected, CallbackInfo ci) {
        if (level.isClientSide) {
            return;
        }
        SoulspringLampData data = stack.get(ModItemComponents.SOULSPRING_LAMP_DATA.get());
        if (data == null) {
            return;
        }
        double raw = data.fuel();
        if (!Double.isFinite(raw) || raw > SoulspringLampRules.CAPACITY) {
            SoulspringLampItem.setFuel(stack, SoulspringLampRules.clampFuel(raw));
        }
    }

    /** 维度门：保持 256 版本里的加性放开（旋转维度额外放行）。 */
    @ModifyExpressionValue(
            method = "inventoryTick",
            at = @At(value = "INVOKE", target = "Ljava/util/List;contains(Ljava/lang/Object;)Z"),
            remap = false, require = 1, allow = 1)
    private static boolean dimblend$allowRotatingDimension(boolean original, @Local(argsOnly = true) Level level) {
        return original || RotatingDimension.is(level);
    }
}
