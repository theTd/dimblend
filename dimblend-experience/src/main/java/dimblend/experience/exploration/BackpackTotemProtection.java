package dimblend.experience.exploration;

import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * One actual death: exchange one totem before drops, retain XP and the S.O.L record.
 *
 * <p>Search order: the Curios {@code charm} slot first (a totem deliberately equipped there is
 * the most natural reading of a dedicated charm slot), then the 36 main-inventory slots. Armor,
 * offhand and nested containers stay strictly excluded. The charm slot is accessed purely
 * through {@link CuriosCharmSlot}'s reflection so this class keeps zero compile-time Curios
 * imports and behaves identically whether or not Curios is installed.</p>
 *
 * <p>Powder policy: {@code kaleidoscope_grilling:totem_powder} is not a Curios charm item, so a
 * charm-slot totem always hands its powder to the main inventory through the same
 * merge/free-slot/overflow contract the stacked inventory branch uses — never back into the
 * charm slot. When the inventory is full the powder waits for {@link #collectOverflowPowder},
 * because an early toss would bypass the death-drop cancellation rules.</p>
 */
public final class BackpackTotemProtection {
    private static final String KEY = "dimblend_experience:backpack_totem_death";
    private static final ResourceLocation POWDER =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_grilling", "totem_powder");

    /**
     * Called only after NeoForge has accepted death, before vanilla drops/clears the inventory.
     *
     * <p>Vanilla mainhand/offhand revival runs before this and stays untouched: a held totem
     * never reaches {@code die}, so it can never be double-spent here.</p>
     */
    public static void begin(ServerPlayer player) {
        if (active(player)) return;
        // No substitute item is invented when the optional content mod is absent.
        if (!BuiltInRegistries.ITEM.containsKey(POWDER)) return;
        Inventory inventory = player.getInventory();

        int charmSlot = CuriosCharmSlot.findTotem(player);
        int inventorySlot = firstTotemSlot(inventory.items);
        TotemProtectionRules.Source source =
                TotemProtectionRules.chooseSource(charmSlot >= 0, inventorySlot >= 0);
        if (source == TotemProtectionRules.Source.CHARM_SLOT
                && !CuriosCharmSlot.extractOne(player, charmSlot)) {
            // The unequip event vetoed the extraction (or the slot changed between the scan and
            // the extraction). Fall back to the backpack totem instead of silently dropping the
            // protection the player is owed.
            source = TotemProtectionRules.chooseSource(false, inventorySlot >= 0);
        }
        if (source == TotemProtectionRules.Source.NONE) return;

        CompoundTag death = new CompoundTag();
        death.putInt("level", player.experienceLevel);
        death.putFloat("progress", player.experienceProgress);
        death.putInt("total", player.totalExperience);
        player.getPersistentData().put(KEY, death);

        ItemStack powder = new ItemStack(BuiltInRegistries.ITEM.get(POWDER));
        if (source == TotemProtectionRules.Source.CHARM_SLOT) {
            handPowderToInventory(inventory, death, powder);
        } else {
            ItemStack stack = inventory.items.get(inventorySlot);
            if (stack.getCount() == 1) {
                // The emptied slot is the natural home for the powder: it is guaranteed free,
                // so no capacity check is needed here.
                inventory.items.set(inventorySlot, powder);
            } else {
                stack.shrink(1);
                handPowderToInventory(inventory, death, powder);
            }
        }
        inventory.setChanged();
    }

    public static boolean active(Player player) {
        return player.getPersistentData().contains(KEY, CompoundTag.TAG_COMPOUND);
    }

    /** Add overflow through the ordinary player drop/capture pipeline in the early drop listener. */
    public static void collectOverflowPowder(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !active(player)) return;
        CompoundTag death = player.getPersistentData().getCompound(KEY);
        if (!death.getBoolean("overflow_powder")) return;
        death.remove("overflow_powder");
        var previous = player.captureDrops(event.getDrops());
        try {
            player.drop(new ItemStack(BuiltInRegistries.ITEM.get(POWDER)), true, false);
        } finally {
            player.captureDrops(previous);
        }
    }

    /** The old-player marker remains through every Clone listener, including S.O.L's. */
    public static boolean restore(PlayerEvent.Clone event) {
        if (!event.isWasDeath() || !active(event.getOriginal())) return false;
        restoreExperience(event.getOriginal(), event.getEntity());
        return true;
    }

    /**
     * Finalize after all Clone listeners. The snapshot, rather than the corpse's current
     * XP or a listener's replacement values, is authoritative for a protected death.
     * A failed clone leaves the original marker intact so a retry cannot consume twice.
     */
    public static void finishClone(ServerPlayer original, ServerPlayer replacement, boolean keepEverything) {
        if (!keepEverything && active(original)) restoreExperience(original, replacement);
        clear(original);
        // Some mods copy all persistent data; never let a death marker reach the next life.
        clear(replacement);
    }

    private static void restoreExperience(Player original, Player player) {
        CompoundTag death = original.getPersistentData().getCompound(KEY);
        player.experienceLevel = death.getInt("level");
        player.experienceProgress = death.getFloat("progress");
        player.totalExperience = death.getInt("total");
    }

    public static void clear(Player player) {
        player.getPersistentData().remove(KEY);
    }

    /** The 36 main-inventory slots only; armor, offhand and containers are deliberately not scanned. */
    private static int firstTotemSlot(NonNullList<ItemStack> items) {
        for (int slot = 0; slot < items.size(); slot++) {
            ItemStack stack = items.get(slot);
            if (stack.is(Items.TOTEM_OF_UNDYING)) return slot;
        }
        return -1;
    }

    /**
     * Main inventory first: merge into an existing powder stack, else fill an empty main slot.
     * When both are unavailable the powder waits for {@link #collectOverflowPowder}; an early
     * {@code drop} here would bypass the death-drop cancellation rules.
     */
    private static void handPowderToInventory(Inventory inventory, CompoundTag death, ItemStack powder) {
        int destination = TotemProtectionRules.powderDestination(
                inventory.getSlotWithRemainingSpace(powder), inventory.getFreeSlot());
        if (destination == TotemProtectionRules.NO_ROOM) {
            // Wait for death-drop capture; an early toss bypasses its cancellation.
            death.putBoolean("overflow_powder", true);
            return;
        }
        ItemStack target = inventory.getItem(destination);
        if (target.isEmpty()) {
            inventory.setItem(destination, powder);
            target = powder;
        } else {
            target.grow(1);
        }
        target.setPopTime(5);
    }

    private BackpackTotemProtection() {}
}
