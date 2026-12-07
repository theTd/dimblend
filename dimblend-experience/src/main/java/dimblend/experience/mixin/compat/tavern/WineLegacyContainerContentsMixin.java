package dimblend.experience.mixin.compat.tavern;

import com.mojang.serialization.DataResult;
import dimblend.experience.compat.tavern.WineDurability;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps pre-existing "16 bottles in one slot" wines loading inside container components instead of
 * being rejected.
 *
 * <p>Vanilla {@code ItemStack#validateComponents} (NeoForge 21.1.249, {@code ItemStack.java:276-292})
 * rejects any {@code CONTAINER} component whose inner stack has {@code count > getMaxStackSize()}.
 * Because this feature pins bottles to {@code MAX_STACK_SIZE = 1}, a shulker box saved by an older
 * pack (16 wines per slot) would fail validation on load, in the item codec and in
 * {@code /give} with NBT. Vanilla's own tolerance path is only the <b>outer</b> count
 * ({@code validateStrict} at 194-203), which does not look inside containers.</p>
 *
 * <p>The takeover is deliberately surgical: it only engages when a {@code CONTAINER} holds at least
 * one tracked over-count bottle, and it re-runs the very same two checks with that case exempted —
 * {@code MAX_DAMAGE && MAX_STACK_SIZE > 1} still errors, every non-tracked inner stack is still
 * count-checked. Nothing is re-indexed: {@code ItemContainerContents} slot indices must not move,
 * {@code fromItems} sizes the payload by the last non-empty slot and the shulker menu maps slots 1:1.
 * Splitting the over-count stack is {@code WineLegacyContainerOpenMixin}'s job, on a real
 * {@code Container}, never here.</p>
 */
@Mixin(value = ItemStack.class, remap = false)
public abstract class WineLegacyContainerContentsMixin {

    @Inject(
            method = "validateComponents(Lnet/minecraft/core/component/DataComponentMap;)Lcom/mojang/serialization/DataResult;",
            at = @At("HEAD"), cancellable = true, remap = false, require = 1, allow = 1)
    private static void dimblend$allowLegacyBottleCounts(DataComponentMap components,
            CallbackInfoReturnable<DataResult<Unit>> cir) {
        ItemContainerContents contents = components.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        boolean legacyBottles = false;
        for (ItemStack inner : contents.nonEmptyItems()) {
            if (WineDurability.isTracked(inner) && inner.getCount() > inner.getMaxStackSize()) {
                legacyBottles = true;
                break;
            }
        }
        if (!legacyBottles) {
            // let vanilla produce its own error text for every other case
            return;
        }
        if (components.has(DataComponents.MAX_DAMAGE) && components.getOrDefault(DataComponents.MAX_STACK_SIZE, 1) > 1) {
            cir.setReturnValue(DataResult.error(() -> "Item cannot be both damageable and stackable"));
            return;
        }
        for (ItemStack inner : contents.nonEmptyItems()) {
            if (WineDurability.isTracked(inner)) {
                continue;
            }
            int count = inner.getCount();
            int max = inner.getMaxStackSize();
            if (count > max) {
                cir.setReturnValue(DataResult.error(() -> "Item stack with count of " + count + " was larger than maximum: " + max));
                return;
            }
        }
        cir.setReturnValue(DataResult.success(Unit.INSTANCE));
    }
}
