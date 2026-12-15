package dimblend.experience.mixin.compat.tavern;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.grapes.GrapeRegionRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;

/**
 * C7：区带不宜的葡萄<b>作物</b>不可骨粉催熟（含手动骨粉 / 发射器 / 分液池 / 直接调
 * {@code performBonemeal} 的任何入口）。
 *
 * <p>目标 {@code GrapeCropBlock} 是酒馆 3 种葡萄作物（普通/金/冰）与
 * {@code kaleidoscope_dim_wine} 绯红/诡异葡萄作物的共同父类；两个下界子类只覆写
 * {@code useItemOn}/{@code getCloneItemStack}，均继承这两个方法，因此一条 mixin
 * 覆盖全部 5 种作物。棚架 {@code GrapevineTrellisBlock} 是独立类（只对成熟棚架结穗
 * 另由 {@link GrapevineTrellisBonemealMixin} 门控），不受本 mixin 影响：不宜区带里
 * 棚架自身仍可用骨粉催 age。</p>
 *
 * <p>Hook 1 在 {@code isValidBonemealTarget} HEAD 直接返回 false：原版骨粉、发射器、
 * 分液池候选筛选都会先问此方法，于是骨粉不被消耗、作物不生长。Hook 2 在
 * {@code performBonemeal} HEAD 防御性取消，挡住绕过 {@code isValidBonemealTarget}
 * 直接调用的路径。</p>
 */
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopetavern.block.plant.GrapeCropBlock", remap = false)
public abstract class GrapeCropBonemealBlockMixin {

    @Inject(
            method = "isValidBonemealTarget(Lnet/minecraft/world/level/LevelReader;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$denyUnsuitableBonemeal(LevelReader level, BlockPos pos, BlockState state,
            CallbackInfoReturnable<Boolean> cir) {
        if (level instanceof ServerLevel serverLevel && GrapeRegionRules.isUnsuitable(serverLevel, pos, state)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(
            method = "performBonemeal(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/util/RandomSource;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$skipUnsuitableBonemeal(ServerLevel level, RandomSource random, BlockPos pos,
            BlockState state, CallbackInfo ci) {
        if (GrapeRegionRules.isUnsuitable(level, pos, state)) {
            ci.cancel();
        }
    }
}
