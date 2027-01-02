package dimblend.experience.exploration;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * One actual death: consume at most one protection item before drops, retaining XP (and max health
 * for Backpack Totem / Charm of Keeping II).
 *
 * <p>Selection order (2027-01-02 player decision): prefer whichever protection item sits higher in
 * the UI — Curios {@code charm} slots top-to-bottom (0, 1, ...), then offhand (Charm of Keeping
 * only; offhand Totem stays vanilla revival), then main inventory top-to-bottom rows
 * (slots 9..17 → 18..26 → 27..35 → hotbar 0..8). On the same visual row, tie-break by Option 2
 * ({@code BACKPACK_TOTEM → CHARM_OF_KEEPING_2 → CHARM_OF_KEEPING_1}) and then left-to-right column.
 * Armor and nested containers stay strictly excluded.</p>
 *
 * <p>Powder policy: {@code kaleidoscope_grilling:totem_powder} is not a Curios charm item, so a
 * charm-slot totem always hands its powder to the main inventory through the same
 * merge/free-slot/overflow contract the stacked inventory branch uses — never back into the
 * charm slot. When the inventory is full the powder waits for {@link #collectOverflowPowder},
 * because an early toss would bypass the death-drop cancellation rules.</p>
 */
public final class BackpackTotemProtection {
    private static final String KEY = "dimblend_experience:backpack_totem_death";
    private static final String FIELD_PRESERVE_MAX_HEALTH = "preserve_max_health";
    private static final String FIELD_PRESERVE_COCKTAIL = "preserve_regional_cocktail";
    private static final ResourceLocation POWDER =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_grilling", "totem_powder");
    private static final ResourceLocation CHARM_1_KEY = ResourceLocation.parse(CharmOfKeepingRules.CHARM_1_ID);
    private static final ResourceLocation CHARM_2_KEY = ResourceLocation.parse(CharmOfKeepingRules.CHARM_2_ID);

    /**
     * Called only after NeoForge has accepted death, before vanilla drops/clears the inventory.
     *
     * <p>Vanilla mainhand/offhand revival runs before this and stays untouched: a held totem
     * never reaches {@code die}, so it can never be double-spent here.</p>
     */
    public static void begin(ServerPlayer player) {
        if (active(player)) return;
        Inventory inventory = player.getInventory();

        Item charm2Item = optionalItem(CHARM_2_KEY);
        Item charm1Item = optionalItem(CHARM_1_KEY);
        boolean powderAvailable = BuiltInRegistries.ITEM.containsKey(POWDER);

        List<CharmOfKeepingRules.ProtectionCandidate> candidates =
                collectCandidates(player, inventory, powderAvailable, charm2Item, charm1Item);
        if (candidates.isEmpty()) {
            return;
        }
        candidates.sort((a, b) -> CharmOfKeepingRules.compareCandidates(a, b, CharmOfKeepingRules.ACTIVE_PRIORITY));

        for (CharmOfKeepingRules.ProtectionCandidate candidate : candidates) {
            if (tryConsumeCandidate(player, inventory, candidate, charm2Item, charm1Item)) {
                return;
            }
        }
    }

    private static List<CharmOfKeepingRules.ProtectionCandidate> collectCandidates(
            ServerPlayer player,
            Inventory inventory,
            boolean powderAvailable,
            Item charm2Item,
            Item charm1Item) {
        List<CharmOfKeepingRules.ProtectionCandidate> candidates = new ArrayList<>();

        // 1. Curios charm 栏（槽位 0..N-1 由上到下）
        for (CuriosCharmSlot.SlotEntry entry : CuriosCharmSlot.listCharmSlots(player)) {
            CharmOfKeepingRules.DeathProtectionKind kind =
                    classifyStack(entry.stack(), powderAvailable, charm2Item, charm1Item, true);
            if (kind != CharmOfKeepingRules.DeathProtectionKind.NONE) {
                candidates.add(new CharmOfKeepingRules.ProtectionCandidate(
                        kind, CharmOfKeepingRules.SlotLocation.CHARM_SLOT, entry.slot()));
            }
        }

        // 2. 副手（仅保管符咒 I/II；副手不死图腾归原版免死逻辑，严禁纳入背包图腾路径）
        for (int slot = 0; slot < inventory.offhand.size(); slot++) {
            CharmOfKeepingRules.DeathProtectionKind kind =
                    classifyStack(inventory.offhand.get(slot), false, charm2Item, charm1Item, false);
            if (kind != CharmOfKeepingRules.DeathProtectionKind.NONE) {
                candidates.add(new CharmOfKeepingRules.ProtectionCandidate(
                        kind, CharmOfKeepingRules.SlotLocation.OFFHAND, slot));
            }
        }

        // 3. 36 格主背包（排/列位置交由 CharmOfKeepingRules#compareCandidates 按视觉从上到下排序）
        for (int slot = 0; slot < inventory.items.size(); slot++) {
            CharmOfKeepingRules.DeathProtectionKind kind =
                    classifyStack(inventory.items.get(slot), powderAvailable, charm2Item, charm1Item, true);
            if (kind != CharmOfKeepingRules.DeathProtectionKind.NONE) {
                candidates.add(new CharmOfKeepingRules.ProtectionCandidate(
                        kind, CharmOfKeepingRules.SlotLocation.MAIN_INVENTORY, slot));
            }
        }

        return candidates;
    }

    private static CharmOfKeepingRules.DeathProtectionKind classifyStack(
            ItemStack stack,
            boolean powderAvailable,
            Item charm2Item,
            Item charm1Item,
            boolean allowTotem) {
        if (stack == null || stack.isEmpty()) {
            return CharmOfKeepingRules.DeathProtectionKind.NONE;
        }
        if (allowTotem && powderAvailable && stack.is(Items.TOTEM_OF_UNDYING)) {
            return CharmOfKeepingRules.DeathProtectionKind.BACKPACK_TOTEM;
        }
        if (charm2Item != null && stack.is(charm2Item)) {
            return CharmOfKeepingRules.DeathProtectionKind.CHARM_OF_KEEPING_2;
        }
        if (charm1Item != null && stack.is(charm1Item)) {
            return CharmOfKeepingRules.DeathProtectionKind.CHARM_OF_KEEPING_1;
        }
        return CharmOfKeepingRules.DeathProtectionKind.NONE;
    }

    private static boolean tryConsumeCandidate(
            ServerPlayer player,
            Inventory inventory,
            CharmOfKeepingRules.ProtectionCandidate candidate,
            Item charm2Item,
            Item charm1Item) {
        Item expectedItem = switch (candidate.kind()) {
            case BACKPACK_TOTEM -> Items.TOTEM_OF_UNDYING;
            case CHARM_OF_KEEPING_2 -> charm2Item;
            case CHARM_OF_KEEPING_1 -> charm1Item;
            case NONE -> null;
        };
        if (expectedItem == null) {
            return false;
        }

        if (candidate.location() == CharmOfKeepingRules.SlotLocation.CHARM_SLOT) {
            if (!CuriosCharmSlot.extractOne(player, candidate.slotIndex(), expectedItem)) {
                return false;
            }
            CompoundTag death = recordProtection(player, candidate.kind());
            if (candidate.kind().producesTotemPowder()) {
                handPowderToInventory(inventory, death, new ItemStack(BuiltInRegistries.ITEM.get(POWDER)));
            }
            inventory.setChanged();
            return true;
        }

        if (candidate.location() == CharmOfKeepingRules.SlotLocation.MAIN_INVENTORY) {
            ItemStack stack = inventory.items.get(candidate.slotIndex());
            if (stack.isEmpty() || !stack.is(expectedItem)) {
                return false;
            }
            CompoundTag death = recordProtection(player, candidate.kind());
            if (candidate.kind().producesTotemPowder()) {
                ItemStack powder = new ItemStack(BuiltInRegistries.ITEM.get(POWDER));
                if (stack.getCount() == 1) {
                    inventory.items.set(candidate.slotIndex(), powder);
                } else {
                    stack.shrink(1);
                    handPowderToInventory(inventory, death, powder);
                }
            } else {
                consumeOneFromList(inventory.items, candidate.slotIndex());
            }
            inventory.setChanged();
            return true;
        }

        if (candidate.location() == CharmOfKeepingRules.SlotLocation.OFFHAND) {
            ItemStack stack = inventory.offhand.get(candidate.slotIndex());
            if (stack.isEmpty() || !stack.is(expectedItem) || candidate.kind().producesTotemPowder()) {
                return false;
            }
            consumeOneFromList(inventory.offhand, candidate.slotIndex());
            recordProtection(player, candidate.kind());
            inventory.setChanged();
            return true;
        }

        return false;
    }

    private static void consumeOneFromList(NonNullList<ItemStack> list, int slot) {
        ItemStack stack = list.get(slot);
        if (stack.getCount() <= 1) {
            list.set(slot, ItemStack.EMPTY);
        } else {
            stack.shrink(1);
        }
    }

    private static CompoundTag recordProtection(ServerPlayer player, CharmOfKeepingRules.DeathProtectionKind kind) {
        CompoundTag death = new CompoundTag();
        death.putInt("level", player.experienceLevel);
        death.putFloat("progress", player.experienceProgress);
        death.putInt("total", player.totalExperience);
        death.putBoolean(FIELD_PRESERVE_MAX_HEALTH, kind.preservesMaxHealth());
        death.putBoolean(FIELD_PRESERVE_COCKTAIL, CharmOfKeepingRules.shouldPreserveRegionalCocktail(
                kind, CharmOfKeepingRules.PRESERVE_REGIONAL_COCKTAIL_ON_CHARM2));
        player.getPersistentData().put(KEY, death);
        return death;
    }

    private static Item optionalItem(ResourceLocation key) {
        return BuiltInRegistries.ITEM.containsKey(key) ? BuiltInRegistries.ITEM.get(key) : null;
    }

    public static boolean active(Player player) {
        return player.getPersistentData().contains(KEY, CompoundTag.TAG_COMPOUND);
    }

    /** 本次受保护死亡是否保留生命值上限（保险箱图腾 / 2 级保管符咒为 true；1 级保管符咒为 false）。 */
    public static boolean preservesMaxHealth(Player player) {
        if (!active(player)) {
            return false;
        }
        CompoundTag death = player.getPersistentData().getCompound(KEY);
        return !death.contains(FIELD_PRESERVE_MAX_HEALTH) || death.getBoolean(FIELD_PRESERVE_MAX_HEALTH);
    }

    /** 本次受保护死亡是否连同区域特调（+10 生命上限）一并保留。 */
    public static boolean preservesRegionalCocktail(Player player) {
        if (!active(player)) {
            return false;
        }
        return player.getPersistentData().getCompound(KEY).getBoolean(FIELD_PRESERVE_COCKTAIL);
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
