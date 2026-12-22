package dimblend.experience.mixin.compat.cookery;

import dimblend.experience.compat.cookery.CookwareSingleIngredientAccess;
import dimblend.experience.compat.cookery.CookwareSingleIngredientGate;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Off-stove single-ingredient guard for the Kaleidoscope Cookery stockpot's
 * {@code addIngredient(Level, LivingEntity, ItemStack)}: without a real stove heat source
 * (and not Twilight's fiery stockpot), only the same item already inside may be added; a second
 * ingredient type is refused with the actionbar message「热量不够」.
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity", remap = false)
public abstract class StockpotBlockEntitySingleIngredientMixin extends BlockEntity implements CookwareSingleIngredientAccess {

    private StockpotBlockEntitySingleIngredientMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Shadow(remap = false)
    public abstract NonNullList<ItemStack> getInputs();

    @Shadow(remap = false)
    public abstract int getStatus();

    @Override
    public List<ItemStack> dimblend$getInputsForRule() {
        return this.getInputs();
    }

    @Override
    public int dimblend$getStatusForRule() {
        return this.getStatus();
    }

    @Inject(method = "addIngredient(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockSecondIngredientOffStove(
            Level level, LivingEntity user, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (level == null || stack == null || stack.isEmpty()) {
            return;
        }
        if (CookwareSingleIngredientGate.blocks(
                level, this.getBlockPos(), this.getBlockState(), this.getInputs(), stack)) {
            if (!level.isClientSide && user instanceof Player player) {
                CookwareSingleIngredientGate.notifyInsufficientHeat(player);
            }
            cir.setReturnValue(false);
        }
    }
}