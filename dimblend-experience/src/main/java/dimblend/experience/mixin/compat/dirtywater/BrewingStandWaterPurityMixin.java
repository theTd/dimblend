package dimblend.experience.mixin.compat.dirtywater;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.dirtywater.BrewingWaterPurity;
import dimblend.experience.compat.dirtywater.DirtyWaterCompat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 原版酿造台的炼药水质门：显式 Purity 0 的水瓶不参与炼药，1/2/3 与无标签水瓶照常。
 *
 * <p>注入点按 NeoForge 21.1.249 patch 后真实的 {@code BrewingStandBlockEntity}（merged jar 已
 * javap 核对，各只有一处调用）：
 * <ul>
 *   <li>{@code private static isBrewable(PotionBrewing, NonNullList)} 里的
 *       {@code PotionBrewing.hasMix} —— 全脏的台子不会开始计时、不会扣启动燃料点；</li>
 *   <li>{@code private static doBrew(Level, BlockPos, NonNullList)} 里的
 *       {@code PotionBrewing.mix} —— 混合槽位逐瓶判定，显式 0 的瓶原样返回，
 *       其余瓶照常转换，原料仍只消耗一次。</li>
 * </ul>
 *
 * <p>参数顺序按真实调用点处理，不按 NeoForge 的误导性形参名：{@code isBrewable} 传
 * {@code hasMix(瓶, 原料)}，{@code doBrew} 传 {@code mix(原料, 瓶)}；两个位置都要能识别
 * "被拒的水瓶"，所以两边都按 {@code PotionContents == Potions.WATER && 显式 Purity 0/非法}
 * 检查，非水药水与无标签水不受影响。</p>
 *
 * <p>YAT 缺席时本 mixin 由 {@code DimBlendMixinPlugin} 跳过；本类只用原版/NeoForge 类型，
 * 无客户端引用，Dedicated Server 安全。</p>
 */
@Mixin(value = BrewingStandBlockEntity.class)
public abstract class BrewingStandWaterPurityMixin {

    /** 全脏槽位：不可开酿。 */
    @WrapOperation(
            method = "isBrewable",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/alchemy/PotionBrewing;"
                            + "hasMix(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1,
            allow = 1
    )
    private static boolean dimblend$rejectDirtyWaterMix(PotionBrewing brewing, ItemStack first, ItemStack second,
            Operation<Boolean> original) {
        if (!DirtyWaterCompat.purityAvailable()) {
            return original.call(brewing, first, second);
        }
        if (rejects(first) || rejects(second)) {
            return false;
        }
        return original.call(brewing, first, second);
    }

    /** 混合槽位逐瓶：被拒的水瓶原样返回，其余交给原版 mix。 */
    @WrapOperation(
            method = "doBrew",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/alchemy/PotionBrewing;"
                            + "mix(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)"
                            + "Lnet/minecraft/world/item/ItemStack;"),
            require = 1,
            allow = 1
    )
    private static ItemStack dimblend$keepDirtyWaterBottle(PotionBrewing brewing, ItemStack ingredient, ItemStack potion,
            Operation<ItemStack> original) {
        if (!DirtyWaterCompat.purityAvailable()) {
            return original.call(brewing, ingredient, potion);
        }
        if (rejects(potion)) {
            return potion;
        }
        if (rejects(ingredient)) {
            return ingredient;
        }
        return original.call(brewing, ingredient, potion);
    }

    @Unique
    private static boolean rejects(ItemStack stack) {
        return BrewingWaterPurity.rejectsBrewing(BrewingWaterPurity.waterPotionState(stack));
    }
}
