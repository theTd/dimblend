package dimblend.experience.mixin.compat.cookery;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import dimblend.experience.compat.yat.FoodBiteThirstHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 森罗动态结构（Create 动态结构）上的菜品交互
 * {@code FoodBiteBlockMovingInteraction#eatFood}：方法内直接 {@code FoodData.eat(IF)V}，
 * 不触发 {@code LivingEntityUseItemEvent.Finish}，在其后补算 YAT 口渴值。
 *
 * <p>目标方法第二个参数是森罗厨房的 {@code FoodBiteBlock}（本模块没有厨房的 compileOnly
 * 依赖），用 MixinExtras {@code @Coerce Object} 承接，避免编译期引用厨房类型。</p>
 *
 * <p>由 {@code DimBlendMixinPlugin} 用
 * {@code isLoaded("yet_another_thirst") && isLoaded("kaleidoscope_cookery")
 * && isLoaded("kaleidoscope_contraption") && classPresent(...)} 门控（务必排在
 * {@code .compat.cookery.} 的厨房兜底分支之前）。</p>
 */
@Mixin(targets = "com.sshakusora.kaleidoscope_contraption.content.behaviour.interaction.FoodBiteBlockMovingInteraction",
        remap = false)
abstract class ContraptionFoodBiteThirstMixin {

    @Inject(method = "eatFood(Lnet/minecraft/world/entity/player/Player;"
            + "Lcom/github/ysbbbbbb/kaleidoscopecookery/block/food/FoodBiteBlock;"
            + "Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lcom/simibubi/create/content/contraptions/AbstractContraptionEntity;"
            + "Lnet/minecraft/core/BlockPos;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/food/FoodData;eat(IF)V", shift = At.Shift.AFTER),
            require = 1, allow = 1)
    private void dimblend$applyBiteThirst(Player player, @Coerce Object foodBiteBlock, BlockState state,
                                          AbstractContraptionEntity contraption, BlockPos pos,
                                          CallbackInfoReturnable<Boolean> cir) {
        FoodBiteThirstHelper.onFoodBite(player, state);
    }
}
