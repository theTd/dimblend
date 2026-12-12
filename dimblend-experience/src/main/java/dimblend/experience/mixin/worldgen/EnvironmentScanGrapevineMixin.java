package dimblend.experience.mixin.worldgen;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.worldgen.McdNetherGrapevineCompat;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.placement.EnvironmentScanPlacement;

/**
 * 让 kaleidoscope 的葡萄藤 {@code environment_scan} 穿透 mcd 的菌盖覆盖层（FP1 §3）。
 *
 * <p>在 {@link EnvironmentScanPlacement} 构造完成时一次性判断：上扫、target 是
 * {@code warped_wart_block} / {@code nether_wart_block} 时，把 mcd 的 hanging/fluff 并进
 * allowed 谓词。每个 placed feature 实例只算一次，{@code getPositions} 的热路径零反射。
 * 原版 {@code getPositions} 的循环、break 后最终 target 测试、origin 语义全部不变。</p>
 *
 * <p>mcd 不在场时 helper 找不到方块 id，返回 null，本 mixin 保持字段原值；target 不是
 * wart 方块或方向不是 up 时同样不动。因此这条 mixin 可以无条件注册，不需要模组门。</p>
 */
@Mixin(EnvironmentScanPlacement.class)
public abstract class EnvironmentScanGrapevineMixin {

    @Shadow
    @Final
    private Direction directionOfSearch;

    @Shadow
    @Final
    private BlockPredicate targetCondition;

    @Shadow
    @Final
    @Mutable
    private BlockPredicate allowedSearchCondition;

    @Inject(
            method = "<init>(Lnet/minecraft/core/Direction;"
                    + "Lnet/minecraft/world/level/levelgen/blockpredicates/BlockPredicate;"
                    + "Lnet/minecraft/world/level/levelgen/blockpredicates/BlockPredicate;I)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1)
    private void dimblend$widenMcdWartCover(CallbackInfo ci) {
        BlockPredicate widened = McdNetherGrapevineCompat.widenAllowedSearch(
                this.directionOfSearch, this.targetCondition, this.allowedSearchCondition);
        if (widened != null) {
            this.allowedSearchCondition = widened;
        }
    }
}
