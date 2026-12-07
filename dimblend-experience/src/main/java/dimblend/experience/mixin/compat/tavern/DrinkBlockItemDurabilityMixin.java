package dimblend.experience.mixin.compat.tavern;

import com.github.ysbbbbbb.kaleidoscopetavern.item.DrinkBlockItem;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.tavern.WineDurability;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Drink-by-hand path: a tavern bottle carries four drinks instead of one.
 *
 * <p>{@code DrinkBlockItem#finishUsingItem} is three statements plus the container hand-off
 * (bytecode: trigger/stat → {@code addDrinkEffect} → {@code if (!creative) stack.shrink(1)} →
 * {@code returnContainerToEntity}). Both the consume and the empty-bottle hand-off happen
 * <b>inside</b> that method, so the only single exit point that can see both is
 * {@code returnContainerToEntity}:</p>
 *
 * <ul>
 *   <li><b>uses 1-3</b> ({@code damage < 3}): vanilla already shrank the stack to 0. The tracked-id
 *       guard cannot be evaluated there, because {@code ItemStack#getItem()} answers
 *       {@code Items.AIR} for any stack with {@code count <= 0} ({@code ItemStack.java:296-298}
 *       and {@code :321}), so the handler puts the bottle back at count 1 first, stamps
 *       {@code damage + 1} and skips the container hand-off. Returning the same object keeps
 *       {@code LivingEntity#completeUsingItem}'s identity check ({@code LivingEntity.java:3115})
 *       from swapping the hand slot.</li>
 *   <li><b>4th use</b> ({@code damage == 3}): put {@code count} back to 0 and leave vanilla alone —
 *       the stack stays consumed and {@code returnContainerToEntity} hands back exactly one
 *       {@code empty_bottle} ({@code IHasContainer.java:29-32}).</li>
 *   <li><b>creative</b> ({@code Player#isCreative()} — the same predicate that guards vanilla's
 *       {@code shrink}): nothing was shrunk and no damage is spent; the container call goes back to
 *       vanilla untouched, so a creative player keeps vanilla's own bottle-per-drink hand-off.</li>
 * </ul>
 *
 * <p>Wrapping {@code returnContainerToEntity} instead of {@code shrink} matters: a wrap on
 * {@code shrink} plus a wrap on the container call would need to know whether the use was the last
 * one <i>after</i> the damage was already stamped, and the container call sits after the shrink, so
 * the pre-use damage is gone. One handler on the exit point reads the untouched, pre-use damage.</p>
 *
 * <p>The count round-trip is safe by construction: {@code ItemStack#setCount} only assigns the
 * {@code count} field ({@code ItemStack.java:983}) and {@code getDamageValue()} /
 * {@code setDamageValue()} read and write the {@code DAMAGE} component with no empty-stack short
 * circuit ({@code ItemStack.java:417-423}), so {@code DAMAGE}/{@code MAX_DAMAGE} still describe the
 * pre-use bottle while {@code count} is temporarily 0. Every branch that hands the outcome back to
 * vanilla restores the exact count vanilla produced ({@code 0}), and {@link ItemStack#EMPTY} — the
 * one shared singleton — is never written to.</p>
 */
@Mixin(value = DrinkBlockItem.class, remap = false)
public abstract class DrinkBlockItemDurabilityMixin {

    @WrapOperation(
            method = "finishUsingItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/item/ItemStack;",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopetavern/item/DrinkBlockItem;returnContainerToEntity(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/item/ItemStack;"),
            remap = false, require = 1, allow = 1)
    private static ItemStack dimblend$spendDrinkUse(DrinkBlockItem self, ItemStack stack, Level level, LivingEntity entity,
            Operation<ItemStack> original) {
        // Vanilla already ran `stack.shrink(1)`, so a survival drink arrives here at count 0.
        // getItem() would answer AIR at that count, so the tracked-id guard has to run at count 1:
        // put the bottle back, and restore 0 below wherever vanilla keeps owning the outcome.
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
            // 4th use: consumed + one empty_bottle from the container hand-off. Creative: vanilla
            // never shrank, so leave its whole no-cost path (including its own bottle) alone.
            if (shrunkToNothing) {
                stack.setCount(0);
            }
            return original.call(self, stack, level, entity);
        }
        stack.setDamageValue(WineDurability.damageAfterUse(damage));
        return stack;
    }
}
