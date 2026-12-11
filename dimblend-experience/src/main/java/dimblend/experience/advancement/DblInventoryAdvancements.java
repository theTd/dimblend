package dimblend.experience.advancement;

import com.google.common.collect.Iterables;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

public final class DblInventoryAdvancements {
    static final List<TagKey<Item>> COLORED_WINE_TAGS = List.of(
            "aqua", "black", "blue", "dark_aqua", "dark_blue", "dark_gray", "dark_green", "dark_purple",
            "dark_red", "gold", "gray", "green", "light_purple", "red", "white", "yellow").stream()
            .map(color -> TagKey.create(Registries.ITEM,
                    ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", "cocktail_ingredient_" + color)))
            .toList();
    private static final Set<ResourceLocation> SABER_ITEMS = Set.of(
            saberId("brass_saber"), saberId("zinc_saber"), saberId("copper_saber"),
            saberId("double_brass_saber"), saberId("double_zinc_saber"), saberId("double_copper_saber"),
            saberId("brass_saber_galaxy"));
    private static final int SABERS_REQUIRED = 5;

    private DblInventoryAdvancements() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(DblInventoryAdvancements::onPickup);
        NeoForge.EVENT_BUS.addListener(DblInventoryAdvancements::onCrafted);
        NeoForge.EVENT_BUS.addListener(DblInventoryAdvancements::onSmelted);
        NeoForge.EVENT_BUS.addListener(DblInventoryAdvancements::onPlayerTick);
    }

    private static void onPickup(ItemEntityPickupEvent.Post event) {
        checkInventory(event.getPlayer());
    }

    private static void onCrafted(PlayerEvent.ItemCraftedEvent event) {
        checkAfterSlotUpdate(event.getEntity());
    }

    private static void onSmelted(PlayerEvent.ItemSmeltedEvent event) {
        checkAfterSlotUpdate(event.getEntity());
    }

    private static void checkAfterSlotUpdate(Player entity) {
        if (entity instanceof ServerPlayer player) {
            // The result-slot callback can run before the menu has finished moving the result.
            var server = player.server;
            server.tell(new TickTask(server.getTickCount(), () -> checkInventory(player)));
        }
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity().tickCount % 20 == 0) {
            checkInventory(event.getEntity());
        }
    }

    private static void checkInventory(Player entity) {
        if (!(entity instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        boolean needsWine = isPending(player, DblAdvancements.DRINK_DRIVING);
        boolean needsSabers = isPending(player, DblAdvancements.LIGHTSABER_COLLECTION);
        if (!needsWine && !needsSabers) {
            return;
        }

        var inventory = player.getInventory();
        if (needsWine && (inventory.items.stream().anyMatch(DblInventoryAdvancements::isColoredWine)
                || inventory.offhand.stream().anyMatch(DblInventoryAdvancements::isColoredWine))) {
            DblAdvancements.award(player, DblAdvancements.DRINK_DRIVING,
                    DblAdvancements.CRITERION_OBTAINED_COLORED_WINE);
        }
        if (needsSabers && meetsSaberRequirement(
                countDistinctLightsabers(Iterables.concat(inventory.items, inventory.offhand)))) {
            DblAdvancements.award(player, DblAdvancements.LIGHTSABER_COLLECTION,
                    DblAdvancements.CRITERION_COLLECTED_FIVE_LIGHTSABERS);
        }
    }

    private static boolean isPending(ServerPlayer player, ResourceLocation id) {
        AdvancementHolder holder = player.server.getAdvancements().get(id);
        return holder != null && !player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    private static boolean isColoredWine(ItemStack stack) {
        return !stack.isEmpty() && !stack.is(Items.POTION) && COLORED_WINE_TAGS.stream().anyMatch(stack::is);
    }

    private static ResourceLocation saberId(String name) {
        return ResourceLocation.fromNamespaceAndPath("create_sabers", name);
    }

    static int countDistinctLightsabers(Iterable<ItemStack> stacks) {
        Set<SaberVariant> variants = new HashSet<>();
        collectSabers(stacks, variants);
        return variants.size();
    }

    private static void collectSabers(Iterable<ItemStack> stacks, Set<SaberVariant> variants) {
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                DyedItemColor dyed = stack.get(DataComponents.DYED_COLOR);
                addSaberVariant(variants, BuiltInRegistries.ITEM.getKey(stack.getItem()),
                        dyed == null ? null : dyed.rgb());
            }
        }
    }

    static void addSaberVariant(Set<SaberVariant> variants, ResourceLocation itemId, Integer dyedColor) {
        if (SABER_ITEMS.contains(itemId)) {
            variants.add(new SaberVariant(itemId, dyedColor == null ? null : dyedColor & 0xFFFFFF));
        }
    }

    static boolean meetsSaberRequirement(int count) {
        return count >= SABERS_REQUIRED;
    }

    record SaberVariant(ResourceLocation itemId, Integer dyedColor) {
    }
}
