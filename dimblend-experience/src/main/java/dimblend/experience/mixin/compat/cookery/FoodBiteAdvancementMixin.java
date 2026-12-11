package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.advancement.DblAdvancementTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.block.food.FoodBiteBlock", remap = false)
abstract class FoodBiteAdvancementMixin {
    @Inject(method = "eat(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;)"
            + "Lnet/minecraft/world/InteractionResult;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/food/FoodData;eat(IF)V", shift = At.Shift.AFTER),
            require = 1, allow = 1)
    private void dimblend$onFoodBite(Level level, BlockPos pos, BlockState state, Player player,
                                     CallbackInfoReturnable<InteractionResult> cir) {
        DblAdvancementTriggers.onFoodBiteEaten(state, player);
    }
}
