package dimblend.experience.compat.createitemdrawers;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.ToIntBiFunction;
import net.minecraft.world.item.ItemStack;

/**
 * Pure slot-routing rules for the {@code create_item_drawers} compatibility fixes.
 *
 * <p>This class deliberately references <b>none</b> of the drawer mod's classes: the
 * {@code DrawerItemHandler} / {@code DrawerUnpackingHandler} mixins reach it through
 * {@link CreateItemDrawersAccess}, which adapts the live drawer objects to the read-only views
 * and lambdas used below. Keeping the logic here makes every branch directly unit-testable
 * against the bytecode-verified fake drawer model.</p>
 */
public final class CreateItemDrawersSlotRules {

    private CreateItemDrawersSlotRules() {
    }

    /** Read-only view of a drawer's slots used by {@link #shouldDeferEmptySlot}. */
    public interface SlotView {
        int slotCount();

        ItemStack storedItem(int slot);

        int count(int slot);

        boolean lockMode(int slot);

        boolean voidMode(int slot);

        int capacity(int slot, ItemStack stack);
    }

    /** Lightweight mutable slot model used while planning an atomic package unpack. */
    public static final class SlotSnapshot {
        public ItemStack storedItem;
        public int count;
        /** Per-slot total capacity, or {@code -1} until known/claimed. */
        public int capacity;
        public boolean lockMode;
        public boolean voidMode;

        public SlotSnapshot() {
            this(ItemStack.EMPTY, 0, -1, false, false);
        }

        public SlotSnapshot(ItemStack storedItem, int count, int capacity, boolean lockMode, boolean voidMode) {
            this.storedItem = storedItem == null ? ItemStack.EMPTY : storedItem;
            this.count = count;
            this.capacity = capacity;
            this.lockMode = lockMode;
            this.voidMode = voidMode;
        }

        public SlotSnapshot copy() {
            ItemStack stored = this.storedItem == null ? ItemStack.EMPTY : this.storedItem;
            return new SlotSnapshot(stored.copy(), this.count, this.capacity, this.lockMode, this.voidMode);
        }
    }

    public record PlannedInsert(int slotIndex, ItemStack stack) {
        public PlannedInsert {
            if (slotIndex < 0) {
                throw new IllegalArgumentException("slotIndex must be >= 0");
            }
            stack = stack == null ? ItemStack.EMPTY : stack;
        }
    }

    public record UnpackPlan(boolean accepted, List<PlannedInsert> inserts) {
        public UnpackPlan {
            inserts = inserts == null ? List.of() : List.copyOf(inserts);
        }

        public static UnpackPlan rejected() {
            return new UnpackPlan(false, List.of());
        }

        public static UnpackPlan accepted(List<PlannedInsert> inserts) {
            return new UnpackPlan(true, inserts);
        }
    }

    /**
     * Returns {@code true} when a vanilla single-pass hopper probing an unlocked empty
     * {@code targetSlot} must be told {@code isItemValid == false} so it skips the earlier
     * empty slot and stacks the incoming item into an existing matching slot instead.
     *
     * <p>The {@code voidMode && cnt <= cap} condition mirrors {@code DrawerStorage#insert}'s
     * {@code if (capacity < count) return stack;} guard: an already over-capacity void slot is
     * not a valid destination, so it must not make the empty slot look blocked either.</p>
     */
    public static boolean shouldDeferEmptySlot(int targetSlot, ItemStack incoming, SlotView view) {
        if (view == null || incoming == null || incoming.isEmpty()) {
            return false;
        }
        int slotCount = view.slotCount();
        if (targetSlot < 0 || targetSlot >= slotCount) {
            return false;
        }
        ItemStack targetStored = safeStack(view.storedItem(targetSlot));
        if (!targetStored.isEmpty() || view.lockMode(targetSlot)) {
            return false;
        }
        for (int j = 0; j < slotCount; j++) {
            if (j == targetSlot) {
                continue;
            }
            ItemStack stored = safeStack(view.storedItem(j));
            if (stored.isEmpty() || !EnchantedBookCanonicalizer.matchesForDrawer(stored, incoming)) {
                continue;
            }
            int cap = view.capacity(j, incoming);
            int cnt = view.count(j);
            if ((view.voidMode(j) && cnt <= cap) || cnt < cap) {
                return true;
            }
        }
        return false;
    }

    /**
     * Plans an all-or-nothing package unpack across the given slots.
     *
     * <p>The initial snapshots are copied internally and never mutated, and the planning
     * callbacks are treated as read-only probes. A rejected plan therefore implies zero
     * drawer mutation.</p>
     *
     * @param initialSnapshots initial slot states (capacity pre-populated for non-empty slots)
     * @param items            package contents; {@code null} rejects immediately
     * @param canAcceptAtSlot  live slot acceptance probe ({@code DrawerSlot#canAccept})
     * @param capacityAtSlot   live slot capacity probe ({@code DrawerStorage#getCapacity})
     */
    public static UnpackPlan planUnpack(
            List<SlotSnapshot> initialSnapshots,
            List<ItemStack> items,
            BiPredicate<Integer, ItemStack> canAcceptAtSlot,
            ToIntBiFunction<Integer, ItemStack> capacityAtSlot) {
        if (initialSnapshots == null || items == null || canAcceptAtSlot == null || capacityAtSlot == null) {
            return UnpackPlan.rejected();
        }
        int slotCount = initialSnapshots.size();
        SlotSnapshot[] sim = new SlotSnapshot[slotCount];
        for (int i = 0; i < slotCount; i++) {
            SlotSnapshot snapshot = initialSnapshots.get(i);
            sim[i] = snapshot == null ? new SlotSnapshot() : snapshot.copy();
        }

        List<PlannedInsert> planned = new ArrayList<>();
        for (ItemStack raw : items) {
            if (raw == null || raw.isEmpty()) {
                continue;
            }
            int remaining = raw.getCount();

            // Pass 1: stack into existing matching slots only.
            for (int i = 0; i < slotCount && remaining > 0; i++) {
                SlotSnapshot slot = sim[i];
                ItemStack stored = safeStack(slot.storedItem);
                if (stored.isEmpty() || !EnchantedBookCanonicalizer.matchesForDrawer(stored, raw)) {
                    continue;
                }
                if (!canAcceptAtSlot.test(i, raw)) {
                    continue;
                }
                int cap = slot.capacity;
                if (cap < 0) {
                    cap = capacityAtSlot.applyAsInt(i, raw);
                    slot.capacity = cap;
                }
                if (slot.count > cap) {
                    continue;
                }
                int space = cap - slot.count;
                if (space <= 0 && !slot.voidMode) {
                    continue;
                }
                int toStore = Math.min(remaining, space);
                if (slot.voidMode) {
                    planned.add(new PlannedInsert(i, raw.copyWithCount(remaining)));
                    slot.count += toStore;
                    remaining = 0;
                    break;
                } else if (toStore > 0) {
                    planned.add(new PlannedInsert(i, raw.copyWithCount(toStore)));
                    slot.count += toStore;
                    remaining -= toStore;
                    if (remaining == 0) {
                        break;
                    }
                }
            }

            // Pass 2: claim unlocked empty slots; locked empty slots are never bypassed.
            if (remaining > 0) {
                for (int i = 0; i < slotCount && remaining > 0; i++) {
                    SlotSnapshot slot = sim[i];
                    if (!safeStack(slot.storedItem).isEmpty() || slot.lockMode) {
                        continue;
                    }
                    if (!canAcceptAtSlot.test(i, raw)) {
                        continue;
                    }
                    int cap = capacityAtSlot.applyAsInt(i, raw);
                    if (slot.count > cap) {
                        continue;
                    }
                    int space = cap - slot.count;
                    if (space <= 0 && !slot.voidMode) {
                        continue;
                    }
                    int toStore = Math.min(remaining, space);
                    if (toStore > 0) {
                        slot.storedItem = raw.copyWithCount(1);
                        slot.capacity = cap;
                        slot.count += toStore;
                    }
                    if (slot.voidMode) {
                        planned.add(new PlannedInsert(i, raw.copyWithCount(remaining)));
                        remaining = 0;
                        break;
                    } else if (toStore > 0) {
                        planned.add(new PlannedInsert(i, raw.copyWithCount(toStore)));
                        remaining -= toStore;
                        if (remaining == 0) {
                            break;
                        }
                    }
                }
            }

            if (remaining > 0) {
                // All-or-nothing: drop every planned insert and report failure.
                return UnpackPlan.rejected();
            }
        }
        return UnpackPlan.accepted(planned);
    }

    private static ItemStack safeStack(ItemStack stack) {
        return stack == null ? ItemStack.EMPTY : stack;
    }
}