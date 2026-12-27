package dimblend.blocks.compat.enderstorage;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dimblend.blocks.testing.RecordingLevel;
import dimblend.blocks.testing.RecordingPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.FakePlayer;
import sun.misc.Unsafe;

class TrainChestAccessTest {
    private final AtomicBoolean valid = new AtomicBoolean(true);
    private final AtomicReference<TrainChestStatus> state = new AtomicReference<>(TrainChestStatus.CHANNEL_SPLIT);
    private final SimpleContainer chest = new SimpleContainer(9);
    private RecordingPlayer player;
    private Inventory inventory;
    private TrainEnderChestMenu menu;

    @BeforeAll
    static void bootstrap() {
        TrainEnderChestMountedStorageTest.bootstrap();
    }

    @BeforeEach
    void setup() throws ReflectiveOperationException {
        player = RecordingPlayer.create();
        inventory = new Inventory(player);
        var level = RecordingLevel.create();
        field(Level.class, "isClientSide").setBoolean(level, true);
        field(Entity.class, "level").set(player, level);
        field(Player.class, "inventory").set(player, inventory);
        menu = new TrainEnderChestMenu(null, 1, inventory, chest, valid::get, state::get);
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 8));
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    @Test
    void cachedHandlerEnforcesBothDirectionsIncludingSimulationAndKeepsComparator() {
        var handler = new TrainChestHandler(9, () -> chest,
                () -> valid.get() ? state.get() : TrainChestStatus.UNAVAILABLE_POSITION);
        var stack = new ItemStack(Items.DIAMOND, 2);
        int signal = handler.comparatorOutput();
        assertTrue(signal > 0);
        for (boolean simulate : new boolean[]{true, false}) {
            assertSame(stack, handler.insertItem(1, stack, simulate));
            assertTrue(handler.extractItem(0, 8, simulate).isEmpty());
        }
        assertFalse(handler.isItemValid(0, stack));
        assertTrue(handler.getStackInSlot(0).isEmpty());
        handler.setStackInSlot(0, stack);
        assertEquals(8, chest.getItem(0).getCount());
        assertEquals(signal, handler.comparatorOutput());
        state.set(TrainChestStatus.NORMAL);
        assertTrue(handler.isItemValid(1, stack));
        assertTrue(handler.insertItem(1, stack, false).isEmpty());
        stack.shrink(1);
        handler.getStackInSlot(1).shrink(1);
        assertEquals(2, chest.getItem(1).getCount());
        assertEquals(3, handler.extractItem(0, 3, false).getCount());
        state.set(TrainChestStatus.CHANNEL_SPLIT);
        assertTrue(handler.extractItem(0, 3, false).isEmpty());
        assertEquals(5, chest.getItem(0).getCount());
        state.set(TrainChestStatus.NORMAL);
        valid.set(false);
        assertSame(stack, handler.insertItem(2, stack, false));
        assertTrue(handler.getStackInSlot(1).isEmpty());
        assertTrue(handler.extractItem(1, 1, false).isEmpty());
    }

    @Test
    void liveLockBlocksShiftMergeButAllowsShiftTakeoutAndReopens() {
        var stack = new ItemStack(Items.IRON_INGOT, 2);
        inventory.setItem(9, stack);
        assertFalse(menu.getSlot(0).mayPlace(stack));
        assertTrue(menu.quickMoveStack(player, 9).isEmpty());
        menu.clicked(9, 0, ClickType.QUICK_MOVE, player);
        assertEquals(8, chest.getItem(0).getCount());
        assertEquals(2, stack.getCount());
        menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        assertTrue(chest.isEmpty());
        assertEquals(10, inventory.countItem(Items.IRON_INGOT));
        state.set(TrainChestStatus.NORMAL);
        assertTrue(menu.getSlot(0).mayPlace(stack));
        assertFalse(menu.quickMoveStack(player, 9).isEmpty());
        // Vanilla merges the eight taken ingots with the two already in slot 9.
        assertEquals(10, chest.getItem(0).getCount());
        assertEquals(0, inventory.countItem(Items.IRON_INGOT));
        valid.set(false);
        assertTrue(menu.quickMoveStack(player, 0).isEmpty());
    }

    @Test
    void unavailableNeverLooksUpSharedStorageAndClosesBothDirections() {
        assertEquals(TrainChestStatus.CHANNEL_SPLIT, menu.status());
        state.set(TrainChestStatus.NORMAL);
        assertTrue(menu.stillValid(player));
        assertEquals(TrainChestStatus.NORMAL, menu.status());
        state.set(TrainChestStatus.UNAVAILABLE_POSITION);
        assertFalse(menu.stillValid(player));
        menu.clicked(0, 0, ClickType.PICKUP, player);
        assertTrue(menu.getCarried().isEmpty());
        assertTrue(menu.quickMoveStack(player, 0).isEmpty());

        var local = new SimpleContainer(9);
        var selected = TrainChestAccess.inventory(state.get(), local, () -> fail("channel lookup"));
        assertSame(local, selected);
        var unavailable = new TrainEnderChestMenu(null, 2, inventory, selected, valid::get, state::get);
        assertEquals(TrainChestStatus.UNAVAILABLE_POSITION, unavailable.status());
        assertTrue(unavailable.getSlot(0).getItem().isEmpty());
        assertFalse(unavailable.getSlot(0).mayPlace(new ItemStack(Items.APPLE)));
        local.setItem(0, new ItemStack(Items.APPLE));
        unavailable.clicked(0, 0, ClickType.PICKUP, player);
        assertTrue(unavailable.getCarried().is(Items.APPLE));
        assertTrue(local.isEmpty());
        assertEquals(8, chest.getItem(0).getCount());
        state.set(TrainChestStatus.CHANNEL_SPLIT);
        assertFalse(unavailable.stillValid(player));
        assertSame(chest, TrainChestAccess.inventory(state.get(), local, () -> chest));
    }

    @Test
    void cachedHandlerHasNoChannelLookupOrComparatorSignalOutsideForcedSet() {
        var handler = new TrainChestHandler(9, () -> {
            assertNotEquals(TrainChestStatus.UNAVAILABLE_POSITION, state.get());
            return chest;
        }, state::get);
        assertTrue(handler.comparatorOutput() > 0);
        state.set(TrainChestStatus.UNAVAILABLE_POSITION);
        assertEquals(0, handler.comparatorOutput());
        assertTrue(handler.getStackInSlot(0).isEmpty());
        assertTrue(handler.extractItem(0, 1, false).isEmpty());
        var stack = new ItemStack(Items.APPLE);
        assertSame(stack, handler.insertItem(0, stack, false));
        handler.setStackInSlot(0, stack);
        assertFalse(handler.isItemValid(1, stack));
        state.set(TrainChestStatus.NORMAL);
        assertEquals(8, handler.getStackInSlot(0).getCount());
        assertTrue(handler.comparatorOutput() > 0);
    }

    @Test
    void clientMenuAcceptsAllThreeDataSlotValues() {
        var client = new TrainEnderChestMenu(null, 3, inventory, new SimpleContainer(9), () -> true, null);
        for (var value : TrainChestStatus.values()) {
            client.setData(0, value.id());
            assertEquals(value, client.status());
            assertEquals(value == TrainChestStatus.NORMAL, client.getSlot(0).mayPlace(new ItemStack(Items.APPLE)));
        }
    }

    @Test
    void lockedHotbarAllowsOnlyTakingIntoEmptySlot() {
        inventory.setItem(0, new ItemStack(Items.APPLE));
        menu.clicked(0, 0, ClickType.SWAP, player);
        menu.clicked(1, 0, ClickType.SWAP, player);
        assertEquals(8, chest.getItem(0).getCount());
        assertTrue(chest.getItem(1).isEmpty());
        assertTrue(inventory.getItem(0).is(Items.APPLE));
        menu.clicked(0, 1, ClickType.SWAP, player);
        assertTrue(chest.isEmpty());
        assertEquals(8, inventory.getItem(1).getCount());
    }

    @Test
    void cursorPickupDoubleClickAndDragCannotWriteEvenWhenLockChangesMidDrag() {
        menu.setCarried(new ItemStack(Items.IRON_INGOT, 4));
        menu.clicked(0, 0, ClickType.PICKUP, player);
        menu.clicked(1, 1, ClickType.PICKUP, player);
        menu.clicked(1, 0, ClickType.PICKUP_ALL, player);
        state.set(TrainChestStatus.NORMAL);
        menu.clicked(-999, 0, ClickType.QUICK_CRAFT, player);
        menu.clicked(1, 1, ClickType.QUICK_CRAFT, player);
        state.set(TrainChestStatus.CHANNEL_SPLIT);
        menu.clicked(-999, 2, ClickType.QUICK_CRAFT, player);
        assertEquals(4, menu.getCarried().getCount());
        assertTrue(chest.getItem(1).isEmpty());
        assertEquals(8, chest.getItem(0).getCount());
        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(0, 1, ClickType.PICKUP, player);
        assertEquals(4, menu.getCarried().getCount());
        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(0, 0, ClickType.PICKUP, player);
        assertEquals(4, menu.getCarried().getCount());
        assertTrue(chest.isEmpty());
    }

    @Test
    void rejectsFakePlayersAndUnrelatedViewers() throws ReflectiveOperationException {
        Unsafe allocator = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        var fake = (FakePlayer) allocator.allocateInstance(FakePlayer.class);
        assertFalse(TrainEnderChestMenu.realPlayer(fake));
        assertFalse(TrainEnderChestMenu.realPlayer(player));
        assertFalse(menu.stillValid(fake));
        assertTrue(menu.quickMoveStack(fake, 0).isEmpty());
        menu.clicked(0, 0, ClickType.PICKUP, fake);
        assertEquals(8, chest.getItem(0).getCount());
    }
}
