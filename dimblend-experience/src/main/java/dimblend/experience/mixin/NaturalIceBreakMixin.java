package dimblend.experience.mixin;

import dimblend.experience.exploration.NaturalIceRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 自然冰（{@code minecraft:ice}）放水口径：精准采集也必须放水。
 *
 * <p>原版 {@code IceBlock#playerDestroy} 在 super 调用之后先看
 * {@code PREVENTS_ICE_MELTING}（精准采集标签），命中就直接 return，放水段完全不执行。
 * 在 super 调用完成后按 {@link NaturalIceRules#meltsIntoWater} 放水。此时原版已处理统计、
 * 耗饱食和掉落，精准采集判定与 Cold Sweat 在 {@code Level#getBlockState} 前的取消点
 * 均尚未执行。此注入仅影响 {@code minecraft:ice}。</p>
 */
@Mixin(IceBlock.class)
public abstract class NaturalIceBreakMixin {

    @Inject(
            method = "playerDestroy",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/HalfTransparentBlock;playerDestroy"
                            + "(Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/world/entity/player/Player;"
                            + "Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/level/block/entity/BlockEntity;"
                            + "Lnet/minecraft/world/item/ItemStack;)V",
                    shift = At.Shift.AFTER),
            require = 1, allow = 1)
    private void dimblend$alwaysMeltNaturalIce(Level level, Player player, BlockPos pos, BlockState state,
            BlockEntity blockEntity, ItemStack tool, CallbackInfo ci) {
        if (!state.is(Blocks.ICE)) {
            return;
        }
        BlockState below = level.getBlockState(pos.below());
        if (NaturalIceRules.meltsIntoWater(level.dimensionType().ultraWarm(),
                below.blocksMotion(), below.liquid())
                && level.getBlockState(pos).isAir()) {
            level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
        }
    }
}
