package dimblend.experience.compat.creatorsword;

import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

public final class SturdyEnchantmentClamp {
    // The max-level datapack entry is from Creator's Sword 0.2.8b.
    private static final ResourceKey<Enchantment> STURDY = ResourceKey.create(Registries.ENCHANTMENT,
            ResourceLocation.fromNamespaceAndPath("creatorsword", "sturdy"));

    private SturdyEnchantmentClamp() {}

    public static void register(IEventBus bus) {
        bus.addListener((PlayerEvent.PlayerLoggedInEvent event) -> onPlayerEntry(event));
        bus.addListener((PlayerEvent.PlayerRespawnEvent event) -> onPlayerEntry(event));
        bus.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> onPlayerEntry(event));
        bus.addListener((ItemEntityPickupEvent.Pre event) -> {
            if (event.getPlayer() instanceof ServerPlayer player) {
                var entity = event.getItemEntity();
                ItemStack stack = entity.getItem();
                Holder<Enchantment> sturdy = findSturdy(player.registryAccess());
                if (sturdy != null && clampStack(stack, sturdy)) {
                    entity.setItem(stack.copy());
                }
            }
        });
        bus.addListener((PlayerEvent.ItemCraftedEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                clampResult(player, event.getCrafting());
            }
        });
        bus.addListener((PlayerEvent.ItemSmeltedEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                clampResult(player, event.getSmelting());
            }
        });
        bus.addListener(SturdyEnchantmentClamp::onPlayerTick);
    }

    public static void onMenuOpened(ServerPlayer player, @Nullable MenuProvider provider) {
        Holder<Enchantment> sturdy = findSturdy(player.registryAccess());
        if (sturdy == null) {
            return;
        }
        boolean changed = clampContainer(player.getInventory(), sturdy);
        changed |= clampContainer(player.getEnderChestInventory(), sturdy);
        if (provider instanceof Container container) {
            changed |= clampContainer(container, sturdy);
        }
        for (Slot slot : player.containerMenu.slots) {
            if (clampStack(slot.getItem(), sturdy)) {
                slot.setChanged();
                changed = true;
            }
        }
        if (changed) {
            player.containerMenu.broadcastChanges();
        }
    }

    private static void onPlayerEntry(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Holder<Enchantment> sturdy = findSturdy(player.registryAccess());
            if (sturdy != null) {
                clampContainer(player.getInventory(), sturdy);
                clampContainer(player.getEnderChestInventory(), sturdy);
            }
        }
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 20 == 0) {
            Holder<Enchantment> sturdy = findSturdy(player.registryAccess());
            if (sturdy != null) {
                clampContainer(player.getInventory(), sturdy);
                clampStack(player.containerMenu.getCarried(), sturdy);
            }
        }
    }

    private static void clampResult(ServerPlayer player, ItemStack stack) {
        Holder<Enchantment> sturdy = findSturdy(player.registryAccess());
        if (sturdy != null && clampStack(stack, sturdy)) {
            player.getInventory().setChanged();
        }
    }

    private static boolean clampContainer(Container container, Holder<Enchantment> sturdy) {
        boolean changed = false;
        for (int i = 0; i < container.getContainerSize(); i++) {
            changed |= clampStack(container.getItem(i), sturdy);
        }
        if (changed) {
            container.setChanged();
        }
        return changed;
    }

    static boolean clampStack(ItemStack stack, Holder<Enchantment> sturdy) {
        if (stack.isEmpty()) {
            return false;
        }
        boolean applied = clampComponent(stack, DataComponents.ENCHANTMENTS, sturdy);
        return clampComponent(stack, DataComponents.STORED_ENCHANTMENTS, sturdy) || applied;
    }

    private static boolean clampComponent(ItemStack stack, DataComponentType<ItemEnchantments> component,
            Holder<Enchantment> sturdy) {
        ItemEnchantments original = stack.get(component);
        if (original == null) {
            return false;
        }
        ItemEnchantments clamped = clampEnchantments(original, sturdy);
        if (original == clamped) {
            return false;
        }
        stack.set(component, clamped);
        return true;
    }

    public static ItemEnchantments clampCache(ItemEnchantments enchantments, HolderLookup.Provider registries) {
        Holder<Enchantment> sturdy = findSturdy(registries);
        return sturdy == null ? enchantments : clampEnchantments(enchantments, sturdy);
    }

    public static void clampForDisenchantment(ItemStack input, HolderLookup.Provider registries) {
        Holder<Enchantment> sturdy = findSturdy(registries);
        if (sturdy != null) {
            clampStack(input, sturdy);
        }
    }

    static ItemEnchantments clampEnchantments(ItemEnchantments enchantments, Holder<Enchantment> sturdy) {
        if (enchantments.getLevel(sturdy) <= 1) {
            return enchantments;
        }
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(enchantments);
        mutable.set(sturdy, 1);
        return mutable.toImmutable();
    }

    @Nullable
    private static Holder<Enchantment> findSturdy(HolderLookup.Provider registries) {
        return registries.lookup(Registries.ENCHANTMENT).flatMap(registry -> registry.get(STURDY)).orElse(null);
    }
}
