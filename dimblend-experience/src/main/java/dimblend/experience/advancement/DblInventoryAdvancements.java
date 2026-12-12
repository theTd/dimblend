package dimblend.experience.advancement;

import com.google.common.collect.Iterables;
import dimblend.experience.exploration.BedItems;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.neoforged.fml.ModList;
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
        boolean needsWine = DblAdvancements.isPending(player, DblAdvancements.DRINK_DRIVING);
        boolean needsSabers = DblAdvancements.isPending(player, DblAdvancements.LIGHTSABER_COLLECTION);
        boolean needsBed = DblAdvancements.isPending(player, DblAdvancements.DIFFERENT_BED);
        if (!needsWine && !needsSabers && !needsBed) {
            return;
        }

        var inventory = player.getInventory();
        if (needsBed && (inventory.items.stream().anyMatch(BedItems::isBed)
                || inventory.offhand.stream().anyMatch(BedItems::isBed))) {
            DblAdvancements.award(player, DblAdvancements.DIFFERENT_BED,
                    DblAdvancements.CRITERION_OBTAINED_BED);
        }
        if (needsWine && (inventory.items.stream().anyMatch(DblInventoryAdvancements::isBottledAlcoholicWine)
                || inventory.offhand.stream().anyMatch(DblInventoryAdvancements::isBottledAlcoholicWine))) {
            DblAdvancements.award(player, DblAdvancements.DRINK_DRIVING,
                    DblAdvancements.CRITERION_OBTAINED_COLORED_WINE);
        }
        if (needsSabers && meetsSaberRequirement(
                countDistinctLightsabers(Iterables.concat(inventory.items, inventory.offhand)))) {
            DblAdvancements.award(player, DblAdvancements.LIGHTSABER_COLLECTION,
                    DblAdvancements.CRITERION_COLLECTED_FIVE_LIGHTSABERS);
        }
    }

    /**
     * 酒馆的「微醺表」里也有醋（{@code kaleidoscope_tavern:vinegar}），用户锁定口径是
     * <b>排醋</b>，所以先按 id 显式排除，再查表。
     */
    private static final ResourceLocation VINEGAR =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", "vinegar");

    /**
     * 真·酒精瓶装酒（用户锁定口径：按酒馆微醺表判，排醋）。
     *
     * <p>必须是可放置的瓶装饮料（{@link BlockItem}）：葡萄（普通 {@code Item}）、
     * 可乐/汤力水（不可放置）都不算。酒馆在场且微醺表已加载时，以数据表里的
     * {@code kaleidoscope_tavern:slightly_tipsy} 效果为准；表不可用（反射失败 / 未加载 /
     * 单测环境）时回落到 16 个 cocktail tag 口径——仍会排除葡萄，修掉本来的 bug。</p>
     */
    private static boolean isBottledAlcoholicWine(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        if (!(item instanceof BlockItem)) {
            return false;
        }
        if (VINEGAR.equals(BuiltInRegistries.ITEM.getKey(item))) {
            return false;
        }
        Boolean tipsy = TavernTipsyTable.isTipsy(item);
        if (tipsy != null) {
            return tipsy;
        }
        return fallbackBottledWine(true, stack.is(Items.POTION), COLORED_WINE_TAGS.stream().anyMatch(stack::is));
    }

    /** 纯口径（可单测）：可放置 + 非药水 + 命中任一 cocktail tag。 */
    static boolean fallbackBottledWine(boolean blockItem, boolean potion, boolean matchesTag) {
        return blockItem && !potion && matchesTag;
    }

    static boolean isVinegarId(ResourceLocation itemId) {
        return VINEGAR.equals(itemId);
    }

    /**
     * 酒馆数据表访问：{@code DrinkEffectDataReloadListener.INSTANCE}（{@code Map<Item, DrinkEffectData>}）
     * → {@code DrinkEffectData#effects()} → {@code Entry#effect().value() == slightly_tipsy}。
     *
     * <p>酒馆只是 compileOnly 的可选模组，这里全部走反射并缓存 Field/Method；
     * 每次物品只做一次 map 查找与引用比较，不再分配 Holder/Optional。任一环节不可用
     * 就返回 {@code null}，调用方回落到 tag 口径。</p>
     */
    private static final class TavernTipsyTable {
        private static final String LISTENER_CLASS =
                "com.github.ysbbbbbb.kaleidoscopetavern.datamap.resources.DrinkEffectDataReloadListener";
        private static final ResourceLocation TIPSY =
                ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", "slightly_tipsy");

        /** 三个句柄同时为 null 表示「表不可用」；可用时每次调用只读 map 与 effect。 */
        private static final Field INSTANCE_FIELD;
        private static final Method EFFECTS;
        private static final Method ENTRY_EFFECT;

        static {
            Field instance = null;
            Method effects = null;
            Method entryEffect = null;
            try {
                ModList mods = ModList.get();
                if (mods != null && mods.isLoaded("kaleidoscope_tavern")) {
                    Class<?> listener = Class.forName(LISTENER_CLASS);
                    instance = listener.getField("INSTANCE");
                    Class<?> data = Class.forName(
                            "com.github.ysbbbbbb.kaleidoscopetavern.datamap.data.DrinkEffectData");
                    effects = data.getMethod("effects");
                    Class<?> entry = Class.forName(
                            "com.github.ysbbbbbb.kaleidoscopetavern.datamap.data.DrinkEffectData$Entry");
                    entryEffect = entry.getMethod("effect");
                }
            } catch (Exception | LinkageError unavailable) {
                instance = null;
                effects = null;
                entryEffect = null;
            }
            INSTANCE_FIELD = instance;
            EFFECTS = effects;
            ENTRY_EFFECT = entryEffect;
        }

        /** {@code null} = 表不可用（回落 tag）；否则为「该物品是否含微醺」。 */
        static Boolean isTipsy(Item item) {
            if (INSTANCE_FIELD == null) {
                return null;
            }
            try {
                Map<?, ?> table = (Map<?, ?>) INSTANCE_FIELD.get(null);
                if (table == null || table.isEmpty()) {
                    return null;
                }
                Object data = table.get(item);
                if (data == null) {
                    return Boolean.FALSE;
                }
                MobEffect tipsy = BuiltInRegistries.MOB_EFFECT.get(TIPSY);
                if (tipsy == null) {
                    return null;
                }
                for (Object group : (List<?>) EFFECTS.invoke(data)) {
                    for (Object entry : (List<?>) group) {
                        if (((Holder<?>) ENTRY_EFFECT.invoke(entry)).value() == tipsy) {
                            return Boolean.TRUE;
                        }
                    }
                }
                return Boolean.FALSE;
            } catch (ReflectiveOperationException | RuntimeException unusable) {
                return null;
            }
        }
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
