package dimblend.experience.mixin.compat.tavern;

import com.github.ysbbbbbb.kaleidoscopetavern.blockentity.brew.BarrelBlockEntity;
import com.github.ysbbbbbb.kaleidoscopetavern.crafting.container.BarrelRecipeContainer;
import com.github.ysbbbbbb.kaleidoscopetavern.crafting.recipe.BarrelRecipe;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.dirtywater.DirtyWaterCompat;
import dimblend.experience.compat.water.WaterFluids;
import dimblend.experience.compat.water.WaterItems;
import dimblend.experience.compat.dirtywater.DirtyWaterPurity;
import dimblend.experience.compat.tavern.BarrelWaterPurity;
import dimblend.experience.compat.tavern.TavernBrewingRules;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep quarter batches and preserve water purity across the barrel container API. */
@Mixin(value = BarrelBlockEntity.class, remap = false)
public abstract class BarrelBlockEntityMixin {

    @Shadow(remap = false)
    @Final
    private RecipeManager.CachedCheck<BarrelRecipeContainer, BarrelRecipe> quickCheck;

    @Inject(
            method = "tick(Lnet/minecraft/world/level/Level;)V",
            at = @At(
                    value = "NEW",
                    target = "(Lnet/neoforged/neoforge/items/IItemHandler;Lnet/neoforged/neoforge/fluids/capability/templates/FluidTank;)Lcom/github/ysbbbbbb/kaleidoscopetavern/crafting/container/BarrelRecipeContainer;"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$holdIncompleteQuarterBatch(Level level, CallbackInfo ci) {
        BarrelBlockEntity self = (BarrelBlockEntity) (Object) this;
        if (TavernBrewingRules.shouldHoldIncompleteRecipeBatch(self, this.quickCheck, level)) {
            ci.cancel();
        }
    }

    @ModifyConstant(method = "lambda$tick$1()V", constant = @Constant(intValue = 16),
            remap = false, require = 1, allow = 1)
    private int dimblend$capFallbackVinegar(int original) {
        return TavernBrewingRules.outputCount();
    }

    @WrapMethod(method = "addFluid", require = 1, allow = 1)
    private boolean dimblend$preserveBarrelDeposit(LivingEntity user, ItemStack stack, Operation<Boolean> original) {
        if (!DirtyWaterCompat.purityAvailable()) {
            return original.call(user, stack);
        }
        if (WaterItems.dirty(stack)) {
            if (user instanceof Player player) {
                WaterItems.reject(player);
            }
            return false;
        }
        BarrelBlockEntity barrel = (BarrelBlockEntity) (Object) this;
        FluidStack oldWater = barrel.getFluid().getFluid();
        int priorPurity = BarrelWaterPurity.isWater(oldWater) ? WaterFluids.purity(oldWater) : Integer.MAX_VALUE;
        boolean tracksItemPurity = DirtyWaterPurity.isWaterContainer(stack);
        int incomingPurity = tracksItemPurity ? DirtyWaterPurity.itemPurity(stack) : 0;
        boolean filled = original.call(user, stack);
        if (filled && tracksItemPurity && BarrelWaterPurity.isWater(barrel.getFluid().getFluid())) {
            WaterFluids.stamp(barrel.getFluid().getFluid(), Math.min(priorPurity, incomingPurity));
            barrel.setChanged();
        }
        return filled;
    }

    @WrapOperation(method = "removeFluid", at = @At(value = "INVOKE",
            target = "Lcom/github/ysbbbbbb/kaleidoscopetavern/util/FluidUtils;fillItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;I)Z"),
            require = 1, allow = 1)
    private boolean dimblend$preserveBarrelExtraction(LivingEntity user, ItemStack stack, IFluidHandler handler,
            int amount, Operation<Boolean> original) {
        if (!DirtyWaterCompat.purityAvailable()) {
            return original.call(user, stack, handler, amount);
        }
        BarrelBlockEntity barrel = (BarrelBlockEntity) (Object) this;
        FluidStack stored = barrel.getFluid().getFluid();
        if (WaterFluids.dirty(stored)) {
            return false;
        }
        if (!BarrelWaterPurity.isWater(stored)) {
            return original.call(user, stack, handler, amount);
        }
        return BarrelWaterPurity.withinBarrelTake(WaterFluids.purity(stored),
                () -> original.call(user, stack, handler, amount));
    }
}
