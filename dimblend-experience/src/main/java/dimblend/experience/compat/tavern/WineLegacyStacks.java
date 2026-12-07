package dimblend.experience.compat.tavern;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * Splits pre-existing over-count bottles ("16 wine in one slot", saved by older packs or by the
 * vanilla barrel output) into individual {@code count = 1} stacks.
 *
 * <p>Why this is needed at all: once {@link WineDurability} pins {@code MAX_STACK_SIZE = 1}, an old
 * save still holds a single {@code ItemStack} with {@code count = 16}. Vanilla tolerates it —
 * {@code ItemStack#split} clamps by count only, {@code ItemStackHandler#extractItem} clamps by
 * {@code getMaxStackSize()}, and every container placement path goes through
 * {@code Slot#getMaxStackSize(ItemStack)} — but the result is one item that takes sixteen
 * right-clicks to empty, renders as "16", and fails {@code ItemStack#validateStrict} inside
 * container components ({@code ItemContainerContents}). This helper therefore <b>never destroys
 * items</b>: extra units only move into slots that are already empty, and whatever does not fit
 * stays in the source stack.</p>
 */
public final class WineLegacyStacks {

    /** Upper bound of units moved per call, so opening a menu stays cheap on huge inventories. */
    public static final int DEFAULT_BUDGET = 32;

    /** {@code true} when the stack is a tracked bottle carrying more units than one legal stack. */
    public static boolean needsSplit(ItemStack stack) {
        return WineDurability.isTracked(stack) && stack.getCount() > stack.getMaxStackSize();
    }

    /** Units beyond one legal stack (0 when the stack is legal or untracked). */
    public static int extraUnits(ItemStack stack) {
        if (!needsSplit(stack)) {
            return 0;
        }
        return stack.getCount() - stack.getMaxStackSize();
    }

    /** Damage a split-off unit keeps: clamped into {@code [0, MAX_DAMAGE - 1]} so a legacy 4 cannot break on pickup. */
    public static int splitDamage(ItemStack source) {
        return WineDurability.clampDamage(source.getDamageValue());
    }

    /**
     * Builds the {@code count = 1} copies a legacy stack expands into, up to {@code limit} units
     * (the source stack itself keeps the remainder). Pure: the source is <b>not</b> mutated, so
     * callers own the shrink.
     */
    public static List<ItemStack> splitUnits(ItemStack source, int limit) {
        int extra = Math.min(extraUnits(source), Math.max(0, limit));
        List<ItemStack> units = new ArrayList<>(extra);
        int damage = splitDamage(source);
        for (int i = 0; i < extra; i++) {
            ItemStack unit = source.copyWithCount(1);
            unit.setDamageValue(damage);
            units.add(unit);
        }
        return units;
    }

    /**
     * Moves extra units of every over-count tracked stack into empty slots of the <b>same</b>
     * container. Never deletes a unit: a unit is only moved after its destination slot has been
     * claimed, and the loop stops as soon as no free slot is left.
     *
     * @return how many units were split out
     */
    public static int splitIntoFreeSlots(Container container, int budget) {
        if (container == null || budget <= 0) {
            return 0;
        }
        int size = container.getContainerSize();
        int moved = 0;
        boolean changed = false;
        for (int sourceSlot = 0; sourceSlot < size && moved < budget; sourceSlot++) {
            ItemStack source = container.getItem(sourceSlot);
            if (!needsSplit(source)) {
                continue;
            }
            for (int target = 0; target < size && moved < budget && needsSplit(source); target++) {
                if (target == sourceSlot || !container.getItem(target).isEmpty()) {
                    continue;
                }
                if (!container.canPlaceItem(target, source)) {
                    continue;
                }
                ItemStack unit = source.copyWithCount(1);
                unit.setDamageValue(splitDamage(source));
                source.shrink(1);
                container.setItem(target, unit);
                moved++;
                changed = true;
            }
        }
        if (changed) {
            container.setChanged();
        }
        return moved;
    }

    private WineLegacyStacks() {
    }
}
