package dimblend.experience.mixin.compat.tavern;

import com.github.ysbbbbbb.kaleidoscopetavern.blockentity.brew.BarrelBlockEntity;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.tavern.WineDurability;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Barrel output path: a bottle leaving the barrel is always a <b>fresh</b> bottle (damage 0),
 * never a half-drunk one, and never more than one unit per extraction.
 *
 * <p>Two details make this cheap. First, the barrel queue already yields four bottles per brew
 * ({@code TavernBrewingRules.TARGET_OUTPUT_COUNT}, implemented by {@code BarrelRecipeMixin} plus
 * {@code BarrelBlockEntityMixin}'s constant cap); the output slot therefore holds {@code count = 4}
 * of a now single-stack item, which is legal because {@code ItemStackHandler#setStackInSlot} does
 * not validate counts. Do not assume {@code 16} here — the pack's own fallback vinegar branch is
 * the only place that number still appears, and it is capped downstream. Second,
 * {@code ItemStackHandler#extractItem} clamps by {@code getMaxStackSize()} (now 1), so
 * {@code extractItem(0, 1, false)} keeps returning exactly one unit no matter how many are queued.</p>
 *
 * <p>{@code #loadAdditional} only heals legacy damage: a barrel saved while a damaged bottle sat in
 * its output would otherwise hand out a pre-drunk bottle on the next extraction. The queued count is
 * deliberately left untouched — it is the barrel's bottle queue, not a player stack.</p>
 */
@Mixin(value = BarrelBlockEntity.class, remap = false)
public abstract class WineBarrelOutputMixin {

    /**
     * @return the same stack when legal, a {@code count = 1} / {@code damage = 0} copy otherwise.
     *         {@code BottleBlockItem#getFilledStack} already builds fresh stacks, so tracked output
     *         bottles are normally untouched here; the guard covers barrels that were filled before
     *         this feature existed.
     */
    @ModifyReturnValue(
            method = "extractOneOutput(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;",
            // kaleidoscopetavern 1.2.0 的 extractOneOutput 有两条 areturn（空槽早退 EMPTY 与正常出瓶），
            // 单个 @ModifyReturnValue 会命中两个注入点，allow 必须是 2（写 1 会在首次应用时抛
            // "2 succeeded of 1 allowed" 并让整个 Dedicated Server/GameTest 起不来）。
            at = @At("RETURN"), remap = false, require = 1, allow = 2)
    private ItemStack dimblend$freshBottleOut(ItemStack original) {
        if (!WineDurability.isTracked(original)) {
            return original;
        }
        if (original.getCount() == 1 && original.getDamageValue() == 0) {
            return original;
        }
        ItemStack fresh = original.copyWithCount(1);
        fresh.setDamageValue(0);
        return fresh;
    }

    @Inject(
            method = "loadAdditional(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("TAIL"), remap = false, require = 1, allow = 1)
    private void dimblend$healLoadedOutput(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        ItemStack output = ((BarrelBlockEntity) (Object) this).getOutput().getStackInSlot(0);
        if (WineDurability.isTracked(output) && output.getDamageValue() != 0) {
            output.setDamageValue(0);
        }
    }
}
