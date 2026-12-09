package dimblend.experience.compat.water;

import dimblend.experience.compat.dirtywater.DirtyWaterFeedback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.items.SlotItemHandler;

public final class WaterItems {

    private static final String BACKPACK_HANDLER =
            "net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackInventoryHandler";
    private static final String STORAGE_SLOT =
            "net.p3pp3rf1y.sophisticatedcore.common.gui.StorageInventorySlot";

    // Nested calls (e.g. Curios -> vanilla clicked) share one interaction.
    private static final ThreadLocal<Interaction> INTERACTION = new ThreadLocal<>();

    public static boolean dirty(ItemStack stack) {
        if (!stack.is(Items.WATER_BUCKET) && !(stack.is(Items.POTION)
                && stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).is(Potions.WATER))) {
            return false;
        }
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).getUnsafe();
        return WaterRules.isDirtyContainer(true, tag.contains("Purity"), tag.getInt("Purity"));
    }

    public static boolean allows(Slot slot, ItemStack stack) {
        if (!dirty(stack)) {
            return true;
        }
        boolean backpack = slot instanceof SlotItemHandler handler
                && inherits(handler.getItemHandler(), BACKPACK_HANDLER) && inherits(slot, STORAGE_SLOT);
        int index = slot.getContainerSlot();
        boolean playerStorage = slot.container instanceof Inventory
                && (index < Inventory.INVENTORY_SIZE || index == Inventory.SLOT_OFFHAND);
        if (!WaterRules.deniesSlot(true, playerStorage, backpack)) {
            return true;
        }
        Interaction interaction = INTERACTION.get();
        if (interaction != null) {
            interaction.rejected = true;
        }
        return false;
    }

    private static boolean inherits(Object instance, String type) {
        for (Class<?> actual = instance.getClass(); actual != null; actual = actual.getSuperclass()) {
            if (actual.getName().equals(type)) {
                return true;
            }
        }
        return false;
    }

    public static void interact(Player player, Runnable action) {
        if (INTERACTION.get() != null) {
            action.run();
            return;
        }
        Interaction interaction = new Interaction(player);
        INTERACTION.set(interaction);
        try {
            action.run();
        } finally {
            INTERACTION.remove();
            if (interaction.rejected && interaction.player instanceof ServerPlayer serverPlayer) {
                notify(serverPlayer);
                serverPlayer.containerMenu.broadcastFullState();
            }
        }
    }

    public static void reject(Player player) {
        Interaction interaction = INTERACTION.get();
        if (interaction == null) {
            notify(player);
        } else {
            interaction.rejected = true;
        }
    }

    private static void notify(Player player) {
        if (player instanceof ServerPlayer && !(player instanceof FakePlayer)) {
            DirtyWaterFeedback.notifyNow(player);
        }
    }

    private static final class Interaction {
        private final Player player;
        private boolean rejected;

        private Interaction(Player player) {
            this.player = player;
        }
    }

    private WaterItems() {
    }
}
