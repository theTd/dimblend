package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.compat.yat.FoodBiteThirstHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 森罗幽匿菜品方块 {@code org.kaleidoscope_sculk.block.FoodBiteBlock#eat}：服务端分支直接
 * {@code FoodData.eat(IF)V}，不触发 {@code LivingEntityUseItemEvent.Finish}，在其后补算 YAT 口渴值。
 *
 * <p>目标来自可选模组，由 {@code DimBlendMixinPlugin} 用
 * {@code isLoaded("yet_another_thirst") && isLoaded("kaleidoscope_sculk") && classPresent(...)}
 * 门控（务必排在 {@code .compat.cookery.} 的厨房兜底分支之前）。</p>
 */
@Mixin(targets = "org.kaleidoscope_sculk.block.FoodBiteBlock", remap = false)
abstract class SculkFoodBiteThirstMixin {

    @Inject(method = "eat(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;)"
            + "Lnet/minecraft/world/InteractionResult;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/food/FoodData;eat(IF)V", shift = At.Shift.AFTER),
            require = 1, allow = 1)
    private void dimblend$applyBiteThirst(Level level, BlockPos pos, BlockState state, Player player,
                                          CallbackInfoReturnable<InteractionResult> cir) {
        FoodBiteThirstHelper.onFoodBite(player, state);
    }
}
