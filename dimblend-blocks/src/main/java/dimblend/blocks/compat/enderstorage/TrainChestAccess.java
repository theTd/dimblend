package dimblend.blocks.compat.enderstorage;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import codechicken.enderstorage.api.Frequency;
import codechicken.enderstorage.manager.EnderStorageManager;
import codechicken.enderstorage.storage.EnderItemStorage;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Binary-compatible view for TileFrequencyOwner.getStorage(). No channel lookup, including
 * open count and comparator reads, is allowed for a position outside the force-loaded set.
 */
final class TrainChestAccess extends EnderItemStorage {
    private final BooleanSupplier source;
    private final Supplier<TrainChestStatus> status;
    private final LocalInventory local;
    final TrainChestHandler handler;
    private boolean revoked;

    TrainChestAccess(EnderStorageManager manager, Frequency frequency, BooleanSupplier source,
            Supplier<TrainChestStatus> status) {
        super(manager, frequency);
        this.source = source;
        this.status = status;
        local = new LocalInventory(getContainerSize());
        handler = new TrainChestHandler(getContainerSize(), this::channel, this::currentStatus);
    }

    private TrainEnderItemStorage channel() {
        return manager.getStorage(freq, TrainEnderItemStorage.TYPE);
    }

    private TrainChestStatus currentStatus() {
        return valid() ? status.get() : TrainChestStatus.UNAVAILABLE_POSITION;
    }

    void revoke() {
        revoked = true;
    }

    private boolean valid() {
        return !revoked && source.getAsBoolean() && manager == EnderStorageManager.instance(false);
    }

    static Container inventory(TrainChestStatus state, SimpleContainer local, Supplier<? extends Container> channel) {
        return state.usesChannel() ? channel.get() : local;
    }

    boolean open(Player player, Component name) {
        if (!(player instanceof ServerPlayer viewer) || !valid()) {
            return false;
        }
        Container storage = inventory(currentStatus(), local, this::channel);
        return TrainEnderChestMenu.open(viewer, name, storage, this::valid, this::currentStatus);
    }

    // No insertion path and no copy from the shared inventory. Keep the lid count local too.
    private static final class LocalInventory extends SimpleContainer {
        int viewers;

        LocalInventory(int size) {
            super(size);
        }

        @Override public void startOpen(Player player) { viewers++; }
        @Override public void stopOpen(Player player) { viewers = Math.max(0, viewers - 1); }
        @Override public boolean canPlaceItem(int slot, ItemStack stack) { return false; }
    }

    @Override public void openContainer(ServerPlayer player, Component title) { open(player, title); }
    @Override public String type() { return TrainEnderItemStorage.TYPE_NAME; }
    @Override public int getChangeCount() { return currentStatus().usesChannel() ? channel().getChangeCount() : 0; }
    @Override public int getNumOpen() { return currentStatus().usesChannel() ? channel().getNumOpen() : local.viewers; }
    @Override public int openCount() { return getNumOpen(); }
    @Override public boolean stillValid(Player player) { return valid(); }
    @Override public boolean canPlaceItem(int slot, ItemStack stack) { return handler.isItemValid(slot, stack); }
    @Override public ItemStack getItem(int slot) { return handler.getStackInSlot(slot); }
    @Override public void setItem(int slot, ItemStack stack) { handler.setStackInSlot(slot, stack); }
    @Override public ItemStack removeItem(int slot, int count) { return handler.extractItem(slot, count, false); }
    @Override public ItemStack removeItemNoUpdate(int slot) { return removeItem(slot, Integer.MAX_VALUE); }
    @Override public boolean isEmpty() { return !handler.writable() || channel().isEmpty(); }
    @Override public void clearStorage() { if (handler.writable()) channel().clearStorage(); }
    @Override public void empty() { clearStorage(); }
    @Override public void setDirty() {} // Only the real storage may enter the manager's save queue.
    @Override public void openInventory() {}
    @Override public void closeInventory() {}
}
