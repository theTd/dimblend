package dimblend.experience.mixin.compat.tavern;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.tavern.WineDurability;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * {@code SculkBrewItem} (kaleidoscope_sculk) mirrors {@code DrinkBlockItem}: same
 * {@code addDrinkEffect} → {@code shrink} → {@code returnContainerToEntity} shape, except it
 * declares its own copy of the container method
 * (bytecode {@code kaleidoscope_sculk-1.2.jar#SculkBrewItem}, verified with {@code javap -p -c}:
 * pc 41-64 {@code instanceof Player && !isCreative} → {@code shrink(1)}, pc 71
 * {@code returnContainerToEntity}), which returns {@code kaleidoscope_tavern:empty_bottle}.
 * The single-exit-point treatment from {@code DrinkBlockItemDurabilityMixin} therefore transfers
 * 1:1, with two differences that decide the branch layout below:
 *
 * <ul>
 *   <li>its {@code returnContainerToEntity} has <b>no</b> {@code isEmpty} shortcut: it always
 *       returns the incoming stack and, for every player without {@code abilities.instabuild},
 *       pushes one empty bottle into the inventory (drop when full). Skipping that call on uses
 *       1-3 is what stops a bottle per sip; the 4th use must reach it with {@code count == 0} so
 *       exactly one bottle lands.</li>
 *   <li>{@code ItemStack#getItem()} answers {@code Items.AIR} once the vanilla {@code shrink} has
 *       driven {@code count} to 0 ({@code ItemStack.java:296-298} and {@code :321}), so the
 *       tracked-id guard is evaluated at count 1 and the count is restored whenever vanilla keeps
 *       owning the outcome ({@code setCount} only touches {@code count},
 *       {@code ItemStack.java:983}, while {@code getDamageValue}/{@code setDamageValue} live in the
 *       {@code DAMAGE} component, {@code ItemStack.java:417-423}).</li>
 * </ul>
 *
 * <p>The class is declared as a pseudo target because {@code kaleidoscope_sculk} is not on this
 * module's compile classpath; it also carries a {@code required:false} entry in
 * {@code data/kaleidoscope_tavern/tags/item/cocktail_ingredient.json} so the shaker accepts it even
 * though the mod's own datapack predates it.</p>
 */
@Pseudo
@Mixin(targets = "org.kaleidoscope_sculk.item.SculkBrewItem", remap = false)
public abstract class SculkBrewItemDurabilityMixin {

    @WrapOperation(
            method = "finishUsingItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/item/ItemStack;",
            at = @At(value = "INVOKE",
                    target = "Lorg/kaleidoscope_sculk/item/SculkBrewItem;returnContainerToEntity(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/item/ItemStack;"),
            remap = false, require = 1, allow = 1)
    private static ItemStack dimblend$spendDrinkUse(@Coerce Object self, ItemStack stack, Level level, LivingEntity entity,
            Operation<ItemStack> original) {
        // Same count-0 guard as DrinkBlockItemDurabilityMixin: probe the id at count 1, restore the
        // exact count vanilla produced wherever vanilla keeps owning the outcome.
        boolean shrunkToNothing = stack.getCount() < 1 && stack != ItemStack.EMPTY;
        if (shrunkToNothing) {
            stack.setCount(1);
        }
        if (!WineDurability.isTracked(stack)) {
            if (shrunkToNothing) {
                stack.setCount(0);
            }
            return original.call(self, stack, level, entity);
        }
        int damage = stack.getDamageValue();
        boolean creative = entity instanceof Player player && player.isCreative();
        if (creative || WineDurability.spendsLastUse(damage)) {
            // 4th use: hand the count-0 stack to its own container method, which pushes exactly one
            // empty_bottle into the inventory. Creative: shrink never ran, so nothing is restored.
            if (shrunkToNothing) {
                stack.setCount(0);
            }
            return original.call(self, stack, level, entity);
        }
        stack.setDamageValue(WineDurability.damageAfterUse(damage));
        return stack;
    }
}
