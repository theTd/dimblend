package dimblend.experience.mixin.compat.tavern;

import dimblend.experience.compat.tavern.WineDurability;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * World-liquor bottles ({@code kaleidoscope_world_liquor}), the one drink family whose
 * {@code finishUsingItem} cannot be fixed at its exit point: it delegates to
 * {@code Item#finishUsingItem} (which is only {@code entity.eat(...)}) and then adds the
 * {@code GLASS_BOTTLE} <b>inline</b>, with an {@code Inventory#add} / {@code Player#drop} pair
 * instead of {@code IHasContainer#getContainerItem}. There is no single call to wrap, and the
 * bottle is granted unconditionally, so the whole method is re-implemented and cancelled in
 * {@code HEAD} for tracked bottles only.
 *
 * <p>Re-implementation is byte-for-byte the vanilla shape — food properties, {@code entity.eat}
 * (sound, effects, {@code food.consume(1, entity)} which is a no-op in creative), one glass bottle
 * into the inventory or dropped — plus the four-use accounting:</p>
 *
 * <ul>
 *   <li>{@code damage < 3}: undo the {@code eat} shrink ({@code grow(1)}) and stamp
 *       {@code damage + 1}; no bottle.</li>
 *   <li>{@code damage == 3}: keep the shrink and hand back one glass bottle.</li>
 *   <li>creative: {@code eat} never shrinks, nothing is stamped and no bottle is given, exactly as
 *       vanilla.</li>
 * </ul>
 *
 * <p>Food properties are read before {@code eat} because {@code eat} may clear the stack's count;
 * {@code FoodProperties} on {@code Item} prototypes is untouched either way.</p>
 */
@Pseudo
@Mixin(targets = "com.bmt.kaleidoscope_world_liquor.item.BottledDrinkItem", remap = false)
public abstract class BottledDrinkItemDurabilityMixin {

    @Inject(
            method = "finishUsingItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true, remap = false, require = 1, allow = 1)
    private void dimblend$spendDrinkUse(ItemStack stack, Level level, LivingEntity entity,
            CallbackInfoReturnable<ItemStack> cir) {
        if (!WineDurability.isTracked(stack)) {
            return;
        }
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food == null) {
            // vanilla would fall through to the bottle grant; keep that behaviour on the rare
            // non-food shape rather than eating nothing
            return;
        }
        int damage = stack.getDamageValue();
        boolean creative = entity instanceof Player player && player.isCreative();
        ItemStack result = entity.eat(level, stack, food);

        if (creative) {
            cir.setReturnValue(result);
            return;
        }
        if (WineDurability.spendsLastUse(damage)) {
            if (entity instanceof Player player) {
                ItemStack bottle = new ItemStack(Items.GLASS_BOTTLE);
                if (!player.getInventory().add(bottle)) {
                    player.drop(bottle, false);
                }
            }
            cir.setReturnValue(result);
            return;
        }
        if (stack.getCount() < 1) {
            // eat() emptied the stack; this is the third use at most, so the bottle survives
            stack.grow(1);
        }
        stack.setDamageValue(WineDurability.damageAfterUse(damage));
        cir.setReturnValue(stack);
    }
}
