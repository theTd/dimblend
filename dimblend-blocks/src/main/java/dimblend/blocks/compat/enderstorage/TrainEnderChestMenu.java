package dimblend.blocks.compat.enderstorage;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import codechicken.enderstorage.storage.EnderItemStorage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Clients see a private mirror of the slots, never the ordinary EnderStorage client channel. */
public final class TrainEnderChestMenu extends AbstractContainerMenu {
    private final Container chest;
    private final Player viewer;
    private final BooleanSupplier valid;
    private final DataSlot status;
    private boolean closed;

    static boolean realPlayer(Player player) {
        return player instanceof ServerPlayer serverPlayer && !(player instanceof FakePlayer)
                && serverPlayer.getServer().getPlayerList().getPlayer(player.getUUID()) == player;
    }

    static boolean open(ServerPlayer player, Component title, Container storage,
            BooleanSupplier valid, Supplier<TrainChestStatus> state) {
        if (!realPlayer(player) || !valid.getAsBoolean()) {
            return false;
        }
        return player.openMenu(new SimpleMenuProvider((id, inventory, ignored) ->
                new TrainEnderChestMenu(TrainEnderChests.MENU.get(), id, inventory, storage, valid, state),
                title), buffer -> buffer.writeVarInt(storage.getContainerSize())).isPresent();
    }

    TrainEnderChestMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(TrainEnderChests.MENU.get(), id, inventory, new SimpleContainer(buffer.readVarInt()), () -> true, null);
    }

    TrainEnderChestMenu(MenuType<?> type, int id, Inventory inventory, Container chest,
            BooleanSupplier valid, Supplier<TrainChestStatus> state) {
        super(type, id);
        this.chest = chest;
        this.viewer = inventory.player;
        // Vanilla closes an invalid menu on the next player tick. Reject clicks immediately
        // and never broadcast the old container once the position switches inventory type.
        boolean channel = state != null && state.get().usesChannel();
        this.valid = () -> valid.getAsBoolean() && (state == null || state.get().usesChannel() == channel);
        status = addDataSlot(state == null ? DataSlot.standalone() : new DataSlot() {
            @Override public int get() { return state.get().id(); }
            @Override public void set(int value) {} // Authoritative server value is always live.
        });
        for (int i = 0; i < chest.getContainerSize(); i++) {
            addSlot(new Slot(chest, i, 8 + i % 9 * 18, 18 + i / 9 * 18) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return stillValid(viewer) && !status().locked();
                }

                @Override
                public boolean mayPickup(Player player) {
                    return stillValid(player);
                }
            });
        }
        int baseY = 31 + rows() * 18;
        for (int i = 0; i < 27; i++) {
            addSlot(new Slot(inventory, i + 9, 8 + i % 9 * 18, baseY + i / 9 * 18));
        }
        for (int i = 0; i < 9; i++) {
            addSlot(new Slot(inventory, i, 8 + i * 18, baseY + 58));
        }
        if (chest instanceof EnderItemStorage storage) {
            storage.openInventory();
        } else {
            chest.startOpen(viewer);
        }
    }

    public int rows() {
        return chest.getContainerSize() / 9;
    }

    public TrainChestStatus status() {
        return TrainChestStatus.fromId(status.get());
    }

    @Override
    public void broadcastChanges() {
        if (!closed && valid.getAsBoolean()) {
            super.broadcastChanges();
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return !closed && player == viewer && valid.getAsBoolean()
                && (player.level().isClientSide || realPlayer(player));
    }

    @Override
    public void removed(Player player) {
        if (!closed) {
            closed = true;
            super.removed(player);
            if (chest instanceof EnderItemStorage storage) {
                storage.closeInventory();
            } else {
                chest.stopOpen(viewer);
            }
        }
    }

    @Override
    public void clicked(int index, int button, ClickType type, Player player) {
        if (!stillValid(player)) {
            return;
        }
        if (status().locked()) {
            // A one-slot QUICK_CRAFT ends with vanilla doClick(PICKUP), bypassing clicked.
            resetQuickCraft();
            if (type == ClickType.QUICK_CRAFT || type == ClickType.PICKUP_ALL) {
                return;
            }
            if (index >= 0 && index < chest.getContainerSize()) {
                if (type == ClickType.PICKUP) {
                    // Do not invoke either ItemStack click override on a locked chest slot.
                    if (getCarried().isEmpty() && (button == 0 || button == 1)) {
                        Slot slot = getSlot(index);
                        int count = slot.getItem().getCount();
                        if (count > 0) {
                            setCarried(slot.safeTake(button == 0 ? count : (count + 1) / 2, Integer.MAX_VALUE, player));
                        }
                    }
                    return;
                }
                if (type == ClickType.SWAP && ((button < 0 || button >= 9) && button != 40
                        || !player.getInventory().getItem(button).isEmpty())) {
                    return;
                }
                if (type != ClickType.QUICK_MOVE && type != ClickType.SWAP && type != ClickType.THROW) {
                    return;
                }
            }
        }
        super.clicked(index, button, type, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        int size = chest.getContainerSize();
        if (!stillValid(player) || index < 0 || index >= slots.size() || status().locked() && index >= size) {
            return ItemStack.EMPTY;
        }
        Slot slot = getSlot(index);
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        if (stack.isEmpty() || !(index < size ? moveItemStackTo(stack, size, slots.size(), true)
                : moveItemStackTo(stack, 0, size, false))) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return original;
    }
}
