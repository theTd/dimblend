package dimblend.experience.mixin.compat.tavern;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.grapes.GrapeRegionRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;

/**
 * C7：区带不宜的成熟葡萄架不得结穗/在下方挂出葡萄作物（
 * {@code GrapevineTrellisBlock#canGrowGrape}）。
 *
 * <p>目标 {@code GrapevineTrellisBlock} 是酒馆 3 种棚架（普通/金/冰）与
 * {@code kaleidoscope_dim_wine} 绯红/诡异棚架的父类；下界子类在
 * {@code canGrow}/{@code doGrow} 中均委托 {@code canGrowGrape}，所以一条 mixin
 * 覆盖全部 5 种棚架。棚架自身未成熟时的 age 生长（{@code canGrow} 的
 * {@code SINGLE && !isMaxAge} 分支、{@code doGrow} 的 cycle 分支）不走
 * {@code canGrowGrape}，因此区带不宜时手动骨粉仍可推进棚架 age；只有成熟后
 * 尝试在下方生成葡萄作物的穗化行为被拦下（骨粉、自然随机刻的 {@code doGrow}
 * 与任何直接调用都经过此门）。</p>
 */
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopetavern.block.plant.GrapevineTrellisBlock", remap = false)
public abstract class GrapevineTrellisBonemealMixin {

    @Inject(
            method = "canGrowGrape(Lnet/minecraft/world/level/LevelReader;"
                    + "Lnet/minecraft/core/BlockPos;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$denyUnsuitableSprout(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (level instanceof ServerLevel serverLevel
                && GrapeRegionRules.isUnsuitable(serverLevel, pos, serverLevel.getBlockState(pos))) {
            cir.setReturnValue(false);
        }
    }
}
