package dimblend.experience.compat.createitemdrawers;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.createitemdrawers.CreateItemDrawersSlotRules.PlannedInsert;
import dimblend.experience.compat.createitemdrawers.CreateItemDrawersSlotRules.SlotSnapshot;
import dimblend.experience.compat.createitemdrawers.CreateItemDrawersSlotRules.SlotView;
import dimblend.experience.compat.createitemdrawers.CreateItemDrawersSlotRules.UnpackPlan;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Reflection / {@link MethodHandle} bridge to {@code create_item_drawers} (no compile-time
 * dependency on the drawer mod; all classes and handles resolve lazily on first use).
 *
 * <p>Used by the two {@code @Pseudo} mixins in
 * {@code dimblend.experience.mixin.compat.createitemdrawers}:</p>
 * <ul>
 *   <li>{@link #shouldDeferEmptySlot(Object, int, ItemStack)} backs
 *       {@code DrawerItemHandlerMixin} ({@code isItemValid} RETURN);</li>
 *   <li>{@link #unpackAtomic(Level, BlockPos, List, boolean)} backs
 *       {@code DrawerUnpackingHandlerMixin} ({@code unpack} HEAD).</li>
 * </ul>
 */
public final class CreateItemDrawersAccess {

    private static final String ITEM_HANDLER_CLASS = "dev.emythiel.createitemdrawers.storage.DrawerItemHandler";
    private static final String STORAGE_CLASS = "dev.emythiel.createitemdrawers.storage.DrawerStorage";
    private static final String SLOT_CLASS = "dev.emythiel.createitemdrawers.storage.DrawerSlot";
    private static final String STORAGE_BE_CLASS =
            "dev.emythiel.createitemdrawers.block.entity.DrawerStorageBlockEntity";

    private static final AtomicBoolean INIT_FAILURE_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean RUNTIME_FAILURE_LOGGED = new AtomicBoolean();

    private static volatile Handles handles;
    private static volatile boolean handlesResolved;

    private CreateItemDrawersAccess() {
    }

    /**
     * {@code DrawerItemHandler#isItemValid} RETURN hook: if vanilla would accept the stack into
     * an unlocked empty slot, defer to an existing matching slot that can still take it.
     */
    public static boolean shouldDeferEmptySlot(Object drawerItemHandler, int slot, ItemStack stack) {
        Handles h = handles();
        if (h == null || drawerItemHandler == null || stack == null || stack.isEmpty()) {
            return false;
        }
        if (!h.itemHandlerClass.isInstance(drawerItemHandler)) {
            return false;
        }
        try {
            Object storage = call(h.itemHandlerGetStorage, drawerItemHandler);
            if (storage == null) {
                return false;
            }
            return CreateItemDrawersSlotRules.shouldDeferEmptySlot(slot, stack, h.slotView(storage));
        } catch (Throwable failure) {
            noteRuntimeFailure(unwrap(failure));
            return false;
        }
    }

    /**
     * Atomic replacement for {@code DrawerUnpackingHandler#unpack}: plans the complete package
     * against slot snapshots first; only when every item fits does it execute the inserts and
     * call {@code setChangedAndSync()} exactly once. Returns {@code false} on any rejection
     * (including non-drawer block entities) with zero drawer mutation.
     */
    public static boolean unpackAtomic(Level level, BlockPos pos, List<ItemStack> items, boolean simulate) {
        Handles h = handles();
        if (h == null || level == null || pos == null) {
            return false;
        }
        try {
            BlockEntity blockEntity = level.getBlockEntity(pos);
            if (blockEntity == null || !h.storageBlockEntityClass.isInstance(blockEntity)) {
                return false;
            }
            Object storage = call(h.blockEntityGetStorage, blockEntity);
            if (storage == null) {
                return false;
            }
            int slotCount = asInt(call(h.storageGetSlotCount, storage));
            List<SlotSnapshot> snapshots = new ArrayList<>(Math.max(slotCount, 0));
            Object[] liveSlots = new Object[Math.max(slotCount, 0)];
            for (int i = 0; i < slotCount; i++) {
                Object liveSlot = call(h.storageGetSlot, storage, i);
                liveSlots[i] = liveSlot;
                Object storedValue = call(h.slotGetStoredItem, liveSlot);
                ItemStack stored = storedValue instanceof ItemStack stack ? stack : ItemStack.EMPTY;
                int count = asInt(call(h.slotGetCount, liveSlot));
                boolean lockMode = asBoolean(call(h.slotIsLockMode, liveSlot));
                boolean voidMode = asBoolean(call(h.slotIsVoidMode, liveSlot));
                int capacity = stored.isEmpty()
                        ? -1
                        : asInt(call(h.storageGetCapacity, storage, i, stored));
                snapshots.add(new SlotSnapshot(stored, count, capacity, lockMode, voidMode));
            }
            UnpackPlan plan = CreateItemDrawersSlotRules.planUnpack(
                    snapshots,
                    items,
                    (slotIndex, raw) -> asBoolean(call(h.slotCanAccept, liveSlots[slotIndex], raw)),
                    (slotIndex, raw) -> asInt(call(h.storageGetCapacity, storage, slotIndex, raw)));
            if (!plan.accepted()) {
                return false;
            }
            if (simulate) {
                return true;
            }
            for (PlannedInsert insert : plan.inserts()) {
                call(h.storageInsert, storage, insert.slotIndex(), insert.stack(), false);
            }
            call(h.setChangedAndSync, blockEntity);
            return true;
        } catch (Throwable failure) {
            noteRuntimeFailure(unwrap(failure));
            return false;
        }
    }

    private static Handles handles() {
        if (handlesResolved) {
            return handles;
        }
        synchronized (CreateItemDrawersAccess.class) {
            if (!handlesResolved) {
                try {
                    handles = new Handles();
                } catch (Throwable failure) {
                    if (INIT_FAILURE_LOGGED.compareAndSet(false, true)) {
                        DimBlend.LOGGER.warn("[create_item_drawers] drawer compatibility bridge initialization failed: {}",
                                failure.toString());
                    }
                    handles = null;
                }
                handlesResolved = true;
            }
            return handles;
        }
    }

    private static Object call(MethodHandle handle, Object... arguments) {
        try {
            return handle.invokeWithArguments(arguments);
        } catch (Throwable failure) {
            throw new RuleInvocationException(failure);
        }
    }

    private static int asInt(Object value) {
        return ((Number) value).intValue();
    }

    private static boolean asBoolean(Object value) {
        return ((Boolean) value).booleanValue();
    }

    private static Throwable unwrap(Throwable failure) {
        return failure instanceof RuleInvocationException && failure.getCause() != null
                ? failure.getCause()
                : failure;
    }

    private static void noteRuntimeFailure(Throwable failure) {
        if (RUNTIME_FAILURE_LOGGED.compareAndSet(false, true)) {
            DimBlend.LOGGER.warn("[create_item_drawers] drawer bridge call failed; leaving vanilla behavior: {}",
                    failure.toString());
        }
    }

    private static final class RuleInvocationException extends RuntimeException {
        private RuleInvocationException(Throwable cause) {
            super(cause);
        }
    }

    private static final class Handles {

        final Class<?> itemHandlerClass;
        final Class<?> storageBlockEntityClass;

        final MethodHandle itemHandlerGetStorage;
        final MethodHandle storageGetSlotCount;
        final MethodHandle storageGetSlot;
        final MethodHandle storageGetCapacity;
        final MethodHandle storageInsert;
        final MethodHandle slotGetStoredItem;
        final MethodHandle slotGetCount;
        final MethodHandle slotIsLockMode;
        final MethodHandle slotIsVoidMode;
        final MethodHandle slotCanAccept;
        final MethodHandle blockEntityGetStorage;
        final MethodHandle setChangedAndSync;

        private Handles() throws ReflectiveOperationException {
            ClassLoader loader = CreateItemDrawersAccess.class.getClassLoader();
            // initialize=false: resolve structure without triggering target static initializers.
            this.itemHandlerClass = Class.forName(ITEM_HANDLER_CLASS, false, loader);
            Class<?> storageClass = Class.forName(STORAGE_CLASS, false, loader);
            Class<?> slotClass = Class.forName(SLOT_CLASS, false, loader);
            this.storageBlockEntityClass = Class.forName(STORAGE_BE_CLASS, false, loader);

            this.itemHandlerGetStorage = unreflect(itemHandlerClass, "getStorage");
            this.storageGetSlotCount = unreflect(storageClass, "getSlotCount");
            this.storageGetSlot = unreflect(storageClass, "getSlot", int.class);
            this.storageGetCapacity = unreflect(storageClass, "getCapacity", int.class, ItemStack.class);
            this.storageInsert = unreflect(storageClass, "insert", int.class, ItemStack.class, boolean.class);
            this.slotGetStoredItem = unreflect(slotClass, "getStoredItem");
            this.slotGetCount = unreflect(slotClass, "getCount");
            this.slotIsLockMode = unreflect(slotClass, "isLockMode");
            this.slotIsVoidMode = unreflect(slotClass, "isVoidMode");
            this.slotCanAccept = unreflect(slotClass, "canAccept", ItemStack.class);
            this.blockEntityGetStorage = unreflect(storageBlockEntityClass, "getStorage");
            this.setChangedAndSync = unreflect(storageBlockEntityClass, "setChangedAndSync");
        }

        SlotView slotView(Object storage) {
            return new SlotView() {
                @Override
                public int slotCount() {
                    return asInt(call(storageGetSlotCount, storage));
                }

                @Override
                public ItemStack storedItem(int slot) {
                    Object liveSlot = call(storageGetSlot, storage, slot);
                    Object stored = call(slotGetStoredItem, liveSlot);
                    return stored instanceof ItemStack stack ? stack : ItemStack.EMPTY;
                }

                @Override
                public int count(int slot) {
                    Object liveSlot = call(storageGetSlot, storage, slot);
                    return asInt(call(slotGetCount, liveSlot));
                }

                @Override
                public boolean lockMode(int slot) {
                    Object liveSlot = call(storageGetSlot, storage, slot);
                    return asBoolean(call(slotIsLockMode, liveSlot));
                }

                @Override
                public boolean voidMode(int slot) {
                    Object liveSlot = call(storageGetSlot, storage, slot);
                    return asBoolean(call(slotIsVoidMode, liveSlot));
                }

                @Override
                public int capacity(int slot, ItemStack stack) {
                    return asInt(call(storageGetCapacity, storage, slot, stack));
                }
            };
        }

        private static MethodHandle unreflect(Class<?> owner, String name, Class<?>... params)
                throws ReflectiveOperationException {
            Method method = owner.getMethod(name, params);
            return MethodHandles.lookup().unreflect(method);
        }
    }
}