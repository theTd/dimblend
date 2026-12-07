package dimblend.experience.mixin.compat.create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.foundation.utility.BlockHelper;

import dimblend.experience.exploration.NaturalIceRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Create 钻机 / contraption 破坏的最终落块修正。
 *
 * <p>{@code BlockHelper.destroyBlockAs} 是机械钻、列车钻与大部分 contraption 破坏的
 * 唯一汇聚点：它自行 {@code Block.getDrops}（掉落已被
 * {@code NaturalIceDropGuardMixin} 清空）后，最后一步是
 * {@code level.setBlockAndUpdate(pos, fluidState.createLegacyBlock())}。它自带的放水逻辑
 * 只看 {@code IceBlock + 无精准采集}，因此精准采集钻机会把自然冰留成空气；脆冰
 * （同样是 {@code IceBlock} 子类）则会被它错误地化成水。这里包裹那一次
 * {@code setBlockAndUpdate}：落块前若原方块还是自然冰、且按原版几何条件应放水，就强制水；
 * 若注册名精确是 {@code dimblend_blocks:fragile_ice} 就强制空气（不误伤其它模组的 IceBlock）。
 * 浮冰/蓝冰不是 {@code IceBlock}，原样不动；超热维度按原版不放水。</li>
 */
@Mixin(BlockHelper.class)
public abstract class CreateIceBreakMixin {

    private static final ResourceLocation FRAGILE_ICE = ResourceLocation.parse("dimblend_blocks:fragile_ice");

    @WrapOperation(
            method = "destroyBlockAs",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate"
                            + "(Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1, allow = 1)
    private static boolean dimblend$correctIceMeltAfterCreateBreak(Level level, BlockPos pos, BlockState newState,
            Operation<Boolean> original) {
        BlockState before = level.getBlockState(pos);
        if (before.is(Blocks.ICE)) {
            BlockState below = level.getBlockState(pos.below());
            if (NaturalIceRules.meltsIntoWater(level.dimensionType().ultraWarm(),
                    below.blocksMotion(), below.liquid())) {
                return original.call(level, pos, Blocks.WATER.defaultBlockState());
            }
        }
        if (BuiltInRegistries.BLOCK.getKey(before.getBlock()).equals(FRAGILE_ICE)) {
            return original.call(level, pos, Blocks.AIR.defaultBlockState());
        }
        return original.call(level, pos, newState);
    }
}
