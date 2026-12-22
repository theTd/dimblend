package dimblend.experience.compat.createitemdrawers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.bowls.BowlTestBootstrap;
import dimblend.experience.compat.createitemdrawers.CreateItemDrawersSlotRules.PlannedInsert;
import dimblend.experience.compat.createitemdrawers.CreateItemDrawersSlotRules.SlotSnapshot;
import dimblend.experience.compat.createitemdrawers.CreateItemDrawersSlotRules.SlotView;
import dimblend.experience.compat.createitemdrawers.CreateItemDrawersSlotRules.UnpackPlan;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Behavioural tests for {@link CreateItemDrawersSlotRules} against a fake drawer model that
 * mirrors the bytecode-verified {@code create_item_drawers} 1.2.2 classes:
 *
 * <ul>
 *   <li>{@code FakeDrawerSlot} mirrors {@code DrawerSlot} ({@code canAccept}, {@code insert},
 *       lock/void flags; the real {@code ModTags.Items.DRAWERS} rejection is represented by
 *       {@link #DRAWER_TAGGED_ITEM});</li>
 *   <li>{@code FakeDrawerStorage} mirrors {@code DrawerStorage} ({@code getCapacity},
 *       {@code insert}'s {@code capacity < count} guard, {@code setChangedAndSync});</li>
 *   <li>{@code FakeDrawerItemHandler} mirrors {@code DrawerItemHandler}
 *       ({@code insertItemAsPlayer} bypasses {@code isItemValid}, {@code insertItem} calls it,
 *       plus the mixin's RETURN deferral applied inside {@code isItemValid}).</li>
 * </ul>
 *
 * <p>Vanilla hoppers are simulated with a single-pass {@code 0..N-1} loop like
 * {@code VanillaInventoryCodeHooks.putStackInInventoryAllSlots}; package unpacking is
 * simulated with the same snapshot/plan/execute sequence as
 * {@code CreateItemDrawersAccess#unpackAtomic}.</p>
 */
class CreateItemDrawersSlotRulesTest {

    /**
     * Stand-in for {@code ModTags.Items.DRAWERS} (tag contents live in the third-party jar's
     * data pack and are unavailable to headless unit tests). Resolved lazily because touching
     * {@code Items} before {@link BowlTestBootstrap#initialize()} fails registry bootstrap.
     */
    private static Item drawerTaggedItem() {
        return Items.BARREL;
    }

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    // ------------------------------------------------------------------ Rule 1: hopper routing

    @Test
    void scenario1_hopperStacksIntoExistingMatchingSlotWhileManualPlayerInsertStillUsesEmptySlot() {
        FakeDrawerStorage storage = new FakeDrawerStorage(2);
        place(storage, 1, Items.IRON_INGOT, 8);
        FakeDrawerItemHandler handler = new FakeDrawerItemHandler(storage);

        assertFalse(handler.isItemValid(0, stack(Items.IRON_INGOT, 16)),
                "empty slot 0 must defer to matching slot 1");
        assertTrue(handler.isItemValid(1, stack(Items.IRON_INGOT, 16)));

        ItemStack remainder = vanillaHopperPutAllSlots(handler, stack(Items.IRON_INGOT, 16));
        assertTrue(remainder.isEmpty(), "hopper must fully insert into slot 1");
        assertEquals(24, storage.getSlot(1).getCount(), "hopper stacks onto existing slot 1");
        assertTrue(storage.getSlot(0).getStoredItem().isEmpty(), "earlier empty slot 0 stays empty");
        assertEquals(0, storage.getSlot(0).getCount());

        // insertItemAsPlayer bypasses isItemValid (verified bytecode), so manual insertion still fills slot 0.
        ItemStack manualRemainder = handler.insertItemAsPlayer(0, stack(Items.IRON_INGOT, 5), false);
        assertTrue(manualRemainder.isEmpty(), "manual player insert still fills the empty slot 0");
        assertEquals(5, storage.getSlot(0).getCount());
        assertEquals(Items.IRON_INGOT, storage.getSlot(0).getStoredItem().getItem());
        assertEquals(24, storage.getSlot(1).getCount(), "manual insert into slot 0 leaves slot 1 untouched");
    }

    @Test
    void scenario2_hopperSpillsIntoEmptySlotWhenExistingNonVoidSlotIsFull() {
        FakeDrawerStorage storage = new FakeDrawerStorage(2);
        place(storage, 1, Items.IRON_INGOT, 64); // base capacity 1 stack = 64
        FakeDrawerItemHandler handler = new FakeDrawerItemHandler(storage);

        assertTrue(handler.isItemValid(0, stack(Items.IRON_INGOT, 16)),
                "full non-void matching slot cannot absorb, so empty slot 0 must accept");

        ItemStack remainder = vanillaHopperPutAllSlots(handler, stack(Items.IRON_INGOT, 16));
        assertTrue(remainder.isEmpty());
        assertEquals(16, storage.getSlot(0).getCount(), "overflow spills into empty slot 0");
        assertEquals(Items.IRON_INGOT, storage.getSlot(0).getStoredItem().getItem());
        assertEquals(64, storage.getSlot(1).getCount(), "full slot 1 stays full");
    }

    @Test
    void scenario3_fullVoidSlotAbsorbsHopperWhileOverCapacityVoidSlotDoesNotDeadlockSlot0() {
        FakeDrawerStorage storage = new FakeDrawerStorage(2);
        place(storage, 1, Items.IRON_INGOT, 64);
        storage.getSlot(1).setVoidMode(true);
        FakeDrawerItemHandler handler = new FakeDrawerItemHandler(storage);

        assertFalse(handler.isItemValid(0, stack(Items.IRON_INGOT, 16)),
                "full void matching slot still absorbs -> empty slot 0 must defer");
        ItemStack remainder = vanillaHopperPutAllSlots(handler, stack(Items.IRON_INGOT, 16));
        assertTrue(remainder.isEmpty(), "void slot consumes the whole stack");
        assertEquals(64, storage.getSlot(1).getCount(), "void slot stored count stays at capacity");
        assertTrue(storage.getSlot(0).getStoredItem().isEmpty(), "slot 0 stays empty");

        // Over-capacity void slot: DrawerStorage#insert returns the stack unchanged (capacity < count),
        // so Rule 1 must NOT defer the hopper to this dead-end slot.
        FakeDrawerStorage overCapacity = new FakeDrawerStorage(2);
        place(overCapacity, 1, Items.IRON_INGOT, 70);
        overCapacity.getSlot(1).setVoidMode(true);
        FakeDrawerItemHandler overHandler = new FakeDrawerItemHandler(overCapacity);

        assertTrue(overHandler.isItemValid(0, stack(Items.IRON_INGOT, 16)),
                "over-capacity void slot cannot absorb, so slot 0 must stay usable");
        ItemStack overRemainder = vanillaHopperPutAllSlots(overHandler, stack(Items.IRON_INGOT, 16));
        assertTrue(overRemainder.isEmpty());
        assertEquals(16, overCapacity.getSlot(0).getCount(), "hopper inserts into slot 0 instead of deadlocking");
        assertEquals(70, overCapacity.getSlot(1).getCount(), "over-capacity void slot stays unchanged");
    }

    @Test
    void scenario4_hopperFillsLockedToItemSlotBeforeEmptySlot() {
        FakeDrawerStorage storage = new FakeDrawerStorage(2);
        FakeDrawerSlot locked = storage.getSlot(1);
        locked.setStoredItem(new ItemStack(Items.IRON_INGOT));
        locked.setCount(0);
        locked.setLockMode(true);
        FakeDrawerItemHandler handler = new FakeDrawerItemHandler(storage);

        assertFalse(handler.isItemValid(0, stack(Items.IRON_INGOT, 16)),
                "locked slot 1 is already assigned to A and takes it first");
        assertTrue(handler.isItemValid(1, stack(Items.IRON_INGOT, 16)),
                "locked slot 1 accepts matching A even with count == 0");

        ItemStack remainder = vanillaHopperPutAllSlots(handler, stack(Items.IRON_INGOT, 16));
        assertTrue(remainder.isEmpty());
        assertEquals(16, storage.getSlot(1).getCount(), "hopper fills locked slot 1 first");
        assertTrue(storage.getSlot(0).getStoredItem().isEmpty(), "empty slot 0 stays empty");
    }

    @Test
    void shouldDeferEmptySlotOnlyAppliesToUnlockedEmptyTargetWithUsableMatch() {
        FakeDrawerStorage storage = new FakeDrawerStorage(2);
        assertFalse(CreateItemDrawersSlotRules.shouldDeferEmptySlot(
                0, stack(Items.IRON_INGOT, 1), storage.slotView()), "no matching slot -> no defer");

        place(storage, 0, Items.IRON_INGOT, 1);
        place(storage, 1, Items.IRON_INGOT, 1);
        assertFalse(CreateItemDrawersSlotRules.shouldDeferEmptySlot(
                0, stack(Items.IRON_INGOT, 1), storage.slotView()), "target slot must be empty");

        FakeDrawerStorage locked = new FakeDrawerStorage(2);
        locked.getSlot(0).setLockMode(true);
        place(locked, 1, Items.IRON_INGOT, 1);
        assertFalse(CreateItemDrawersSlotRules.shouldDeferEmptySlot(
                0, stack(Items.IRON_INGOT, 1), locked.slotView()), "locked empty target is not deferred");

        FakeDrawerStorage mismatch = new FakeDrawerStorage(2);
        place(mismatch, 1, Items.DIRT, 1);
        assertFalse(CreateItemDrawersSlotRules.shouldDeferEmptySlot(
                0, stack(Items.IRON_INGOT, 1), mismatch.slotView()), "only matching slots count");

        FakeDrawerStorage usableMatch = new FakeDrawerStorage(2);
        place(usableMatch, 1, Items.IRON_INGOT, 1);
        assertTrue(CreateItemDrawersSlotRules.shouldDeferEmptySlot(
                0, stack(Items.IRON_INGOT, 1), usableMatch.slotView()));
        assertFalse(CreateItemDrawersSlotRules.shouldDeferEmptySlot(
                0, ItemStack.EMPTY, usableMatch.slotView()), "empty incoming stack is rejected by isItemValid already");
        assertFalse(CreateItemDrawersSlotRules.shouldDeferEmptySlot(
                -1, stack(Items.IRON_INGOT, 1), usableMatch.slotView()), "out-of-range target slot");
        assertFalse(CreateItemDrawersSlotRules.shouldDeferEmptySlot(
                0, stack(Items.IRON_INGOT, 1), (SlotView) null), "null view");
    }

    // ------------------------------------------------------------------ Rule 2: package unpack

    @Test
    void scenario5_packageOfMatchingItemStacksIntoExistingSlotAndLeavesEmptySlotEmpty() {
        FakeDrawerStorage storage = new FakeDrawerStorage(2);
        place(storage, 1, Items.IRON_INGOT, 10);
        String before = storage.state();

        assertTrue(unpack(storage, List.of(stack(Items.IRON_INGOT, 16)), true),
                "simulate=true accepts");
        assertEquals(before, storage.state(), "simulate=true must not mutate storage");

        assertTrue(unpack(storage, List.of(stack(Items.IRON_INGOT, 16)), false),
                "simulate=false accepts");
        assertEquals(26, storage.getSlot(1).getCount(), "package stacks into matching slot 1");
        assertTrue(storage.getSlot(0).getStoredItem().isEmpty(), "empty slot 0 stays empty");
        assertEquals(1, storage.syncCalls, "setChangedAndSync called exactly once");
    }

    @Test
    void scenario6_packageNeverBypassesLockedEmptySlot() {
        FakeDrawerStorage storage = new FakeDrawerStorage(2);
        storage.getSlot(0).setLockMode(true);
        assertTrue(storage.getSlot(0).canAccept(stack(Items.IRON_INGOT, 4)),
                "DrawerSlot#canAccept returns true for a locked empty slot; the plan must still skip it");
        String before = storage.state();

        assertTrue(unpack(storage, List.of(stack(Items.IRON_INGOT, 8)), true));
        assertEquals(before, storage.state(), "simulate=true must not mutate storage");

        assertTrue(unpack(storage, List.of(stack(Items.IRON_INGOT, 8)), false));
        assertTrue(storage.getSlot(0).getStoredItem().isEmpty(), "locked empty slot 0 stays empty");
        assertEquals(0, storage.getSlot(0).getCount());
        assertTrue(storage.getSlot(0).isLockMode());
        assertEquals(8, storage.getSlot(1).getCount(), "uses unlocked slot 1");
        assertEquals(Items.IRON_INGOT, storage.getSlot(1).getStoredItem().getItem());
        assertEquals(1, storage.syncCalls);

        // Locked-only drawer: no unlocked empty slot, reject with zero mutation.
        FakeDrawerStorage lockedOnly = new FakeDrawerStorage(1);
        lockedOnly.getSlot(0).setLockMode(true);
        String lockedBefore = lockedOnly.state();
        assertFalse(unpack(lockedOnly, List.of(stack(Items.IRON_INGOT, 8)), true),
                "simulate=true rejects when only a locked empty slot exists");
        assertFalse(unpack(lockedOnly, List.of(stack(Items.IRON_INGOT, 8)), false),
                "simulate=false rejects when only a locked empty slot exists");
        assertEquals(lockedBefore, lockedOnly.state(), "zero mutation on rejection");
        assertEquals(0, lockedOnly.syncCalls);
        assertEquals(0, lockedOnly.insertCalls);
    }

    @Test
    void scenario7_packageWithTwoNewItemsAndOnlyOneEmptySlotRejectsAtomically() {
        FakeDrawerStorage storage = new FakeDrawerStorage(2);
        place(storage, 0, Items.DIRT, 1);
        String before = storage.state();
        List<ItemStack> pkg = List.of(stack(Items.IRON_INGOT, 4), stack(Items.GOLD_INGOT, 4));

        assertFalse(unpack(storage, pkg, true), "simulate=true rejects");
        assertFalse(unpack(storage, pkg, false), "simulate=false rejects");
        assertEquals(before, storage.state(), "zero drawer mutation");
        assertEquals(0, storage.syncCalls, "zero setChangedAndSync on rejection");
        assertEquals(0, storage.insertCalls, "rejected plan never calls storage.insert");
    }

    @Test
    void scenario8_overflowingSecondStackRejectsAtomicallyWithZeroPartialWrite() {
        FakeDrawerStorage storage = new FakeDrawerStorage(1);
        String before = storage.state();
        List<ItemStack> pkg = List.of(
                stack(Items.COBBLESTONE, 64),
                stack(Items.COBBLESTONE, 64));

        assertFalse(unpack(storage, pkg, true),
                "simulate=true rejects because second stack overflows the only slot");
        assertFalse(unpack(storage, pkg, false),
                "simulate=false rejects with zero partial write");
        assertEquals(before, storage.state(), "first stack must not have been written");
        assertTrue(storage.getSlot(0).getStoredItem().isEmpty(), "slot stays empty");
        assertEquals(0, storage.getSlot(0).getCount());
        assertEquals(0, storage.syncCalls);
        assertEquals(0, storage.insertCalls);
    }

    @Test
    void scenario9_voidModeMatchingSlotAbsorbsExcessPackageItemsWithoutOverflowing() {
        FakeDrawerStorage storage = voidSlotStorage(60);
        String before = storage.state();

        assertTrue(unpack(storage, List.of(stack(Items.IRON_INGOT, 20)), true));
        assertEquals(before, storage.state(), "simulate=true must not mutate storage");

        assertTrue(unpack(storage, List.of(stack(Items.IRON_INGOT, 20)), false));
        assertEquals(64, storage.getSlot(0).getCount(), "stored count caps at capacity");
        assertTrue(storage.getSlot(1).getStoredItem().isEmpty(),
                "empty slot 1 untouched because matching void slot absorbs excess");
        assertEquals(1, storage.syncCalls, "setChangedAndSync called once");

        // Already-full void slot: capacity < count is false (equal), so insert consumes and voids.
        FakeDrawerStorage fullVoid = voidSlotStorage(64);
        String fullBefore = fullVoid.state();
        assertTrue(unpack(fullVoid, List.of(stack(Items.IRON_INGOT, 20)), true));
        assertEquals(fullBefore, fullVoid.state());
        assertTrue(unpack(fullVoid, List.of(stack(Items.IRON_INGOT, 20)), false));
        assertEquals(64, fullVoid.getSlot(0).getCount());
        assertTrue(fullVoid.getSlot(1).getStoredItem().isEmpty());
        assertEquals(1, fullVoid.syncCalls);
    }

    @Test
    void scenario10_itemMaxStackSizesAreEnforcedThroughGetCapacity() {
        FakeDrawerStorage probe = new FakeDrawerStorage(1);
        assertEquals(1, probe.getCapacity(0, stack(Items.IRON_SWORD, 1)), "sword max stack = 1");
        assertEquals(16, probe.getCapacity(0, stack(Items.ENDER_PEARL, 16)), "ender pearl max stack = 16");
        assertEquals(64, probe.getCapacity(0, stack(Items.COBBLESTONE, 64)), "cobblestone max stack = 64");

        FakeDrawerStorage sword = new FakeDrawerStorage(1);
        String swordBefore = sword.state();
        List<ItemStack> twoSwords = List.of(
                stack(Items.IRON_SWORD, 1),
                stack(Items.IRON_SWORD, 1));
        assertFalse(unpack(sword, twoSwords, true), "two swords do not fit a 1-capacity slot");
        assertFalse(unpack(sword, twoSwords, false));
        assertEquals(swordBefore, sword.state(), "zero mutation");
        assertTrue(unpack(sword, List.of(stack(Items.IRON_SWORD, 1)), false));
        assertEquals(1, sword.getSlot(0).getCount());
        assertEquals(Items.IRON_SWORD, sword.getSlot(0).getStoredItem().getItem());

        FakeDrawerStorage pearl = new FakeDrawerStorage(1);
        String pearlBefore = pearl.state();
        List<ItemStack> overPearls = List.of(
                stack(Items.ENDER_PEARL, 16),
                stack(Items.ENDER_PEARL, 1));
        assertFalse(unpack(pearl, overPearls, true), "16 + 1 ender pearls overflow capacity 16");
        assertFalse(unpack(pearl, overPearls, false));
        assertEquals(pearlBefore, pearl.state(), "zero mutation");
        assertTrue(unpack(pearl, List.of(stack(Items.ENDER_PEARL, 16)), false));
        assertEquals(16, pearl.getSlot(0).getCount());
        assertEquals(Items.ENDER_PEARL, pearl.getSlot(0).getStoredItem().getItem());

        FakeDrawerStorage cobble = new FakeDrawerStorage(1);
        assertTrue(unpack(cobble, List.of(stack(Items.COBBLESTONE, 64)), false));
        assertEquals(64, cobble.getSlot(0).getCount());
        assertEquals(Items.COBBLESTONE, cobble.getSlot(0).getStoredItem().getItem());
    }

    @Test
    void scenario11_canAcceptRejectsDrawerTaggedItemWithZeroMutation() {
        FakeDrawerStorage emptyStorage = new FakeDrawerStorage(1);
        String before = emptyStorage.state();
        List<ItemStack> taggedPkg = List.of(stack(drawerTaggedItem(), 4));

        assertFalse(unpack(emptyStorage, taggedPkg, true));
        assertFalse(unpack(emptyStorage, taggedPkg, false));
        assertEquals(before, emptyStorage.state(), "drawer-tagged item rejected with zero mutation");
        assertEquals(0, emptyStorage.syncCalls);
        assertEquals(0, emptyStorage.insertCalls);
        assertFalse(emptyStorage.getSlot(0).canAccept(stack(drawerTaggedItem(), 1)),
                "fake mirrors DrawerSlot#canAccept rejecting ModTags.Items.DRAWERS");

        FakeDrawerStorage occupied = new FakeDrawerStorage(1);
        place(occupied, 0, Items.IRON_INGOT, 4);
        String occupiedBefore = occupied.state();
        assertFalse(unpack(occupied, taggedPkg, false));
        assertEquals(occupiedBefore, occupied.state(), "drawer-tagged item rejected even with other slots");
    }

    @Test
    void scenario12_multiStackSameItemClaimsEmptySlotThenStacksOntoIt() {
        FakeDrawerStorage storage = new FakeDrawerStorage(2);
        place(storage, 0, Items.DIRT, 1);
        List<ItemStack> fits = List.of(
                stack(Items.IRON_INGOT, 40),
                stack(Items.IRON_INGOT, 24));

        List<SlotSnapshot> inputSnapshots = snapshots(storage);
        UnpackPlan plan = CreateItemDrawersSlotRules.planUnpack(
                inputSnapshots,
                fits,
                (slotIndex, raw) -> storage.getSlot(slotIndex).canAccept(raw),
                (slotIndex, raw) -> storage.getCapacity(slotIndex, raw));
        assertTrue(plan.accepted());
        assertEquals(2, plan.inserts().size());
        PlannedInsert first = plan.inserts().get(0);
        PlannedInsert second = plan.inserts().get(1);
        assertEquals(1, first.slotIndex(), "stack 1 claims empty slot 1");
        assertEquals(40, first.stack().getCount());
        assertEquals(1, second.slotIndex(), "stack 2 reuses the slot claimed by stack 1");
        assertEquals(24, second.stack().getCount());
        assertEquals(0, inputSnapshots.get(1).count, "planUnpack must not mutate caller snapshots");
        assertTrue(inputSnapshots.get(1).storedItem.isEmpty());
        assertEquals(-1, inputSnapshots.get(1).capacity);

        String before = storage.state();
        assertTrue(unpack(storage, fits, true));
        assertEquals(before, storage.state(), "simulate=true must not mutate storage");
        assertTrue(unpack(storage, fits, false));
        assertEquals(64, storage.getSlot(1).getCount());
        assertEquals(Items.IRON_INGOT, storage.getSlot(1).getStoredItem().getItem());
        assertEquals(1, storage.getSlot(0).getCount(), "existing slot 0 untouched");
        assertEquals(1, storage.syncCalls);

        // Overflowing continuation: 40 + 25 > 64 must reject atomically.
        FakeDrawerStorage overflow = new FakeDrawerStorage(2);
        place(overflow, 0, Items.DIRT, 1);
        String overflowBefore = overflow.state();
        List<ItemStack> overflowPkg = List.of(
                stack(Items.IRON_INGOT, 40),
                stack(Items.IRON_INGOT, 25));
        assertFalse(unpack(overflow, overflowPkg, true));
        assertFalse(unpack(overflow, overflowPkg, false));
        assertEquals(overflowBefore, overflow.state(), "zero partial write across both stacks");
        assertEquals(0, overflow.syncCalls);
        assertEquals(0, overflow.insertCalls);
    }

    @Test
    void planUnpackNullAndEmptyInputs() {
        SlotSnapshot emptySlot = new SlotSnapshot();
        assertFalse(CreateItemDrawersSlotRules.planUnpack(
                List.of(emptySlot), null, (i, s) -> true, (i, s) -> 64).accepted(),
                "null items must be rejected");
        assertFalse(CreateItemDrawersSlotRules.planUnpack(
                null, List.of(), (i, s) -> true, (i, s) -> 64).accepted(),
                "null snapshots must be rejected");

        UnpackPlan empty = CreateItemDrawersSlotRules.planUnpack(
                List.of(emptySlot), List.of(), (i, s) -> true, (i, s) -> 64);
        assertTrue(empty.accepted());
        assertTrue(empty.inserts().isEmpty());

        UnpackPlan ignored = CreateItemDrawersSlotRules.planUnpack(
                List.of(emptySlot), Arrays.asList(null, ItemStack.EMPTY), (i, s) -> true, (i, s) -> 64);
        assertTrue(ignored.accepted(), "empty / null raw stacks are skipped");
        assertTrue(ignored.inserts().isEmpty());
    }

    // ------------------------------------------------------------------ helpers

    private static ItemStack stack(Item item, int count) {
        return new ItemStack(item, count);
    }

    private static void place(FakeDrawerStorage storage, int slot, Item item, int count) {
        FakeDrawerSlot drawerSlot = storage.getSlot(slot);
        drawerSlot.setStoredItem(new ItemStack(item));
        drawerSlot.setCount(count);
    }

    private static FakeDrawerStorage voidSlotStorage(int initialCount) {
        FakeDrawerStorage storage = new FakeDrawerStorage(2);
        place(storage, 0, Items.IRON_INGOT, initialCount);
        storage.getSlot(0).setVoidMode(true);
        return storage;
    }

    private static List<SlotSnapshot> snapshots(FakeDrawerStorage storage) {
        List<SlotSnapshot> snapshots = new ArrayList<>();
        for (int i = 0; i < storage.getSlotCount(); i++) {
            FakeDrawerSlot slot = storage.getSlot(i);
            ItemStack stored = slot.getStoredItem();
            int capacity = stored.isEmpty() ? -1 : storage.getCapacity(i, stored);
            snapshots.add(new SlotSnapshot(stored, slot.getCount(), capacity, slot.isLockMode(), slot.isVoidMode()));
        }
        return snapshots;
    }

    /** Mirrors {@code CreateItemDrawersAccess#unpackAtomic} against the fake storage. */
    private static boolean unpack(FakeDrawerStorage storage, List<ItemStack> items, boolean simulate) {
        UnpackPlan plan = CreateItemDrawersSlotRules.planUnpack(
                snapshots(storage),
                items,
                (slotIndex, raw) -> storage.getSlot(slotIndex).canAccept(raw),
                (slotIndex, raw) -> storage.getCapacity(slotIndex, raw));
        if (!plan.accepted()) {
            return false;
        }
        if (simulate) {
            return true;
        }
        for (PlannedInsert insert : plan.inserts()) {
            ItemStack remainder = storage.insert(insert.slotIndex(), insert.stack(), false);
            assertTrue(remainder.isEmpty(), "planned insert must be fully consumed/voided: " + remainder);
        }
        storage.setChangedAndSync();
        return true;
    }

    /**
     * Single-pass {@code 0..N-1} insertion loop mirroring vanilla
     * {@code VanillaInventoryCodeHooks.putStackInInventoryAllSlots}.
     */
    private static ItemStack vanillaHopperPutAllSlots(FakeDrawerItemHandler handler, ItemStack stack) {
        ItemStack remaining = stack;
        for (int slot = 0; slot < handler.getSlots() && !remaining.isEmpty(); slot++) {
            if (handler.isItemValid(slot, remaining)) {
                remaining = handler.insertItem(slot, remaining, false);
            }
        }
        return remaining;
    }

    // ------------------------------------------------------------------ bytecode-verified fakes

    private static final class FakeDrawerSlot {
        private final FakeDrawerStorage storage;
        private ItemStack storedItem = ItemStack.EMPTY;
        private int count;
        private boolean lockMode;
        private boolean voidMode;

        private FakeDrawerSlot(FakeDrawerStorage storage) {
            this.storage = storage;
        }

        ItemStack getStoredItem() {
            return storedItem;
        }

        void setStoredItem(ItemStack stack) {
            this.storedItem = stack == null ? ItemStack.EMPTY : stack;
        }

        int getCount() {
            return count;
        }

        void setCount(int count) {
            this.count = count;
        }

        boolean isLockMode() {
            return lockMode;
        }

        void setLockMode(boolean lockMode) {
            this.lockMode = lockMode;
            if (!lockMode && count <= 0) {
                this.storedItem = ItemStack.EMPTY;
            }
        }

        boolean isVoidMode() {
            return voidMode;
        }

        void setVoidMode(boolean voidMode) {
            this.voidMode = voidMode;
        }

        boolean matches(ItemStack stack) {
            return ItemStack.isSameItemSameComponents(this.storedItem, stack);
        }

        boolean canAccept(ItemStack stack) {
            if (storage.isDrawerTagged(stack) || stack.isEmpty()) {
                return false;
            }
            if (lockMode && !storedItem.isEmpty()) {
                return matches(stack);
            }
            if (storedItem.isEmpty()) {
                return true;
            }
            return matches(stack);
        }

        ItemStack insert(ItemStack stack, int capacity, boolean simulate) {
            if (!canAccept(stack)) {
                return stack;
            }
            int space = capacity - count;
            if (space <= 0) {
                return voidMode ? ItemStack.EMPTY : stack;
            }
            int toStore = Math.min(stack.getCount(), space);
            if (!simulate) {
                if (storedItem.isEmpty()) {
                    storedItem = stack.copyWithCount(1);
                }
                count += toStore;
            }
            if (toStore == stack.getCount() || voidMode) {
                return ItemStack.EMPTY;
            }
            ItemStack remainder = stack.copy();
            remainder.setCount(stack.getCount() - toStore);
            return remainder;
        }
    }

    private static final class FakeDrawerStorage {
        private final FakeDrawerSlot[] slots;
        private final int stacksPerSlot;
        private final int upgradeMultiplier = 1;
        int insertCalls;
        int syncCalls;
        int onChangeCalls;

        FakeDrawerStorage(int slotCount) {
            this(slotCount, 1);
        }

        FakeDrawerStorage(int slotCount, int stacksPerSlot) {
            this.stacksPerSlot = stacksPerSlot;
            this.slots = new FakeDrawerSlot[slotCount];
            for (int i = 0; i < slotCount; i++) {
                slots[i] = new FakeDrawerSlot(this);
            }
        }

        FakeDrawerSlot getSlot(int index) {
            return slots[index];
        }

        int getSlotCount() {
            return slots.length;
        }

        boolean isDrawerTagged(ItemStack stack) {
            return stack != null && stack.is(drawerTaggedItem());
        }

        int getCapacity(int slotIndex, ItemStack incomingStack) {
            FakeDrawerSlot slot = slots[slotIndex];
            ItemStack reference = slot.getStoredItem().isEmpty() ? incomingStack : slot.getStoredItem();
            if (reference == null || reference.isEmpty()) {
                return 64 * stacksPerSlot * upgradeMultiplier;
            }
            return stacksPerSlot * reference.getMaxStackSize() * upgradeMultiplier;
        }

        ItemStack insert(int slotIndex, ItemStack stack, boolean simulate) {
            insertCalls++;
            FakeDrawerSlot slot = slots[slotIndex];
            int capacity = getCapacity(slotIndex, stack);
            // Mirrors DrawerStorage#insert's early return (also when voidMode == true).
            if (capacity < slot.getCount()) {
                return stack;
            }
            return slot.insert(stack, capacity, simulate);
        }

        void setChangedAndSync() {
            syncCalls++;
        }

        SlotView slotView() {
            return new SlotView() {
                @Override
                public int slotCount() {
                    return slots.length;
                }

                @Override
                public ItemStack storedItem(int slot) {
                    return slots[slot].getStoredItem();
                }

                @Override
                public int count(int slot) {
                    return slots[slot].getCount();
                }

                @Override
                public boolean lockMode(int slot) {
                    return slots[slot].isLockMode();
                }

                @Override
                public boolean voidMode(int slot) {
                    return slots[slot].isVoidMode();
                }

                @Override
                public int capacity(int slot, ItemStack stack) {
                    return getCapacity(slot, stack);
                }
            };
        }

        String state() {
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < slots.length; i++) {
                FakeDrawerSlot slot = slots[i];
                ItemStack stored = slot.getStoredItem();
                builder.append(i)
                        .append(':')
                        .append(stored.isEmpty() ? "-" : stored.getItem().toString())
                        .append(':')
                        .append(slot.getCount())
                        .append(':')
                        .append(slot.isLockMode())
                        .append(':')
                        .append(slot.isVoidMode())
                        .append(';');
            }
            builder.append("sync=").append(syncCalls)
                    .append(",insert=").append(insertCalls)
                    .append(",onChange=").append(onChangeCalls);
            return builder.toString();
        }
    }

    private static final class FakeDrawerItemHandler {
        private final FakeDrawerStorage storage;

        FakeDrawerItemHandler(FakeDrawerStorage storage) {
            this.storage = storage;
        }

        int getSlots() {
            return storage.getSlotCount();
        }

        ItemStack getStackInSlot(int slot) {
            if (slot < 0 || slot >= storage.getSlotCount()) {
                return ItemStack.EMPTY;
            }
            FakeDrawerSlot drawerSlot = storage.getSlot(slot);
            if (drawerSlot.getCount() <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack result = drawerSlot.getStoredItem().copy();
            result.setCount(drawerSlot.getCount());
            return result;
        }

        FakeDrawerStorage getStorage() {
            return storage;
        }

        /** Mirrors DrawerItemHandler#insertItemAsPlayer: calls slot.canAccept directly, no isItemValid. */
        ItemStack insertItemAsPlayer(int slot, ItemStack stack, boolean simulate) {
            if (stack == null || stack.isEmpty()) {
                return ItemStack.EMPTY;
            }
            if (slot < 0 || slot >= storage.getSlotCount()) {
                return stack;
            }
            FakeDrawerSlot drawerSlot = storage.getSlot(slot);
            if (!drawerSlot.canAccept(stack)) {
                return stack;
            }
            ItemStack remainder = storage.insert(slot, stack, simulate);
            if (!simulate && remainder.getCount() != stack.getCount()) {
                storage.onChangeCalls++;
            }
            return remainder;
        }

        /** Mirrors DrawerItemHandler#insertItem: checks isItemValid first. */
        ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (stack == null || stack.isEmpty()) {
                return ItemStack.EMPTY;
            }
            if (slot < 0 || slot >= storage.getSlotCount()) {
                return stack;
            }
            if (!isItemValid(slot, stack)) {
                return stack;
            }
            ItemStack remainder = storage.insert(slot, stack, simulate);
            if (!simulate && remainder.getCount() != stack.getCount()) {
                storage.onChangeCalls++;
            }
            return remainder;
        }

        /**
         * Mirrors DrawerItemHandler#isItemValid followed by the DrawerItemHandlerMixin RETURN hook
         * (defer an unlocked empty slot when an existing matching slot can still take the item).
         */
        boolean isItemValid(int slot, ItemStack stack) {
            if (stack == null || stack.isEmpty()) {
                return false;
            }
            if (slot < 0 || slot >= storage.getSlotCount()) {
                return false;
            }
            FakeDrawerSlot drawerSlot = storage.getSlot(slot);
            if (drawerSlot.isLockMode() && drawerSlot.getStoredItem().isEmpty()) {
                return false;
            }
            boolean valid = drawerSlot.canAccept(stack);
            if (valid && CreateItemDrawersSlotRules.shouldDeferEmptySlot(slot, stack, storage.slotView())) {
                return false;
            }
            return valid;
        }

        int getStackLimit(int slot, ItemStack stack) {
            if (slot < storage.getSlotCount()) {
                return storage.getCapacity(slot, stack);
            }
            return Math.min(stack.getMaxStackSize(), 64);
        }

        int getSlotLimit(int slot) {
            if (slot < storage.getSlotCount()) {
                return storage.getCapacity(slot, ItemStack.EMPTY);
            }
            return 64;
        }
    }
}