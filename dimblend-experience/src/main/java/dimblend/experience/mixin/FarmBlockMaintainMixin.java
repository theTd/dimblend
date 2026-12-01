package dimblend.experience.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.exploration.FarmlandMaintainRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.FarmBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 兜底所有漏标 {@code #minecraft:maintains_farmland} 的模组作物（如森罗系列）：
 * 干枯耕地 {@code MOISTURE=0} 上只要种着 {@code CropBlock}/{@code StemBlock}/
 * {@code AttachedStemBlock} 或 {@code #minecraft:crops}，或有同层分液池覆盖，
 * {@code randomTick} 不得将其退化为泥土。
 */
@Mixin(FarmBlock.class)
public abstract class FarmBlockMaintainMixin {

    @WrapOperation(
            method = "randomTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/FarmBlock;shouldMaintainFarmland(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z"
            ),
            require = 1,
            allow = 1
    )
    private boolean dimblend$maintainDryFarmland(
            BlockGetter level, BlockPos pos, Operation<Boolean> original) {
        return original.call(level, pos)
                || FarmlandMaintainRules.maintainsFarmland(level.getBlockState(pos.above()))
                || (level instanceof ServerLevel serverLevel
                        && FarmlandMaintainRules.isCoveredByItemDrain(serverLevel, pos));
    }
}
