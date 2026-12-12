package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.food.SolFoodPolicy;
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
 * 满饥饿度拦截入口 3：森罗厨房菜品方块的 {@code FoodBiteBlock#eat}。
 *
 * <p>方块菜品直接 {@code player.getFoodData().eat(...)}，不经过 {@code startUsingItem}，
 * 只能在这里拦。返回 {@code PASS} 表示这次交互没被吃掉，玩家可以继续做别的动作。
 * 按 {@code block.asItem()} 查受限集合：菜品物品种类的 FOOD 属性就是 SOL 追踪的属性。</p>
 *
 * <p>目标类来自可选模组，由 {@code DimBlendMixinPlugin} 用
 * {@code isLoaded("kaleidoscope_cookery") && classPresent(...)} 门控。</p>
 */
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.block.food.FoodBiteBlock", remap = false)
abstract class FoodBiteBlockSolMixin {

    @Inject(method = "eat(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;)"
            + "Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockFullHungerBite(Level level, BlockPos pos, BlockState state, Player player,
                                              CallbackInfoReturnable<InteractionResult> cir) {
        if (SolFoodPolicy.shouldBlockEat(level, player, state.getBlock().asItem())) {
            cir.setReturnValue(InteractionResult.PASS);
        }
    }
}
