package dimblend.experience.compat.cookery;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * Pure fuel-acceptance and burn-time rules for Kaleidoscope stoves, matching Create 6.0.10
 * {@code BlazeBurnerBlockEntity#tryUpdateFuel} normal-fuel capacity and overflow semantics.
 */
public final class StoveFuelRules {

    public static final int MAX_HEAT_CAPACITY = 10_000;
    public static final int INSERTION_THRESHOLD = 500;
    public static final int REGULAR_TAG_BURN_TIME = 1_600;
    public static final boolean ALLOW_BLAZE_CAKE = false;

    public static final ResourceLocation BLAZE_CAKE_ID = ResourceLocation.parse("create:blaze_cake");
    public static final ResourceLocation CREATIVE_BLAZE_CAKE_ID = ResourceLocation.parse("create:creative_blaze_cake");

    public record FuelInsertResult(boolean accepted, int newRemainingTicks) {
    }

    /**
     * Exact Create {@code BlazeBurnerBlockEntity#tryUpdateFuel} normal-fuel timing rule:
     * <ul>
     *   <li>When {@code remaining <= 500}: accept and add full {@code itemBurnTime} (allows e.g. lava bucket 20000).</li>
     *   <li>When {@code remaining > 500} and {@code forceOverflow}: accept up to {@link #MAX_HEAT_CAPACITY},
     *       rejecting if already {@code >= MAX_HEAT_CAPACITY}.</li>
     *   <li>Otherwise: reject.</li>
     * </ul>
     */
    public static FuelInsertResult tryAddFuel(int currentRemainingTicks, int itemBurnTime, boolean forceOverflow) {
        int current = Math.max(0, currentRemainingTicks);
        if (itemBurnTime <= 0) {
            return new FuelInsertResult(false, current);
        }
        if (current <= INSERTION_THRESHOLD) {
            long sum = (long) current + itemBurnTime;
            int capped = sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
            return new FuelInsertResult(true, capped);
        }
        if (forceOverflow) {
            if (current >= MAX_HEAT_CAPACITY) {
                return new FuelInsertResult(false, current);
            }
            long sum = (long) current + itemBurnTime;
            int capped = (int) Math.min(sum, MAX_HEAT_CAPACITY);
            return new FuelInsertResult(true, capped);
        }
        return new FuelInsertResult(false, current);
    }

    public static boolean isBlazeCakeId(ResourceLocation id) {
        return BLAZE_CAKE_ID.equals(id) || CREATIVE_BLAZE_CAKE_ID.equals(id);
    }

    /**
     * Resolves burn time in ticks for a candidate fuel stack.
     *
     * <p>Respects {@link #ALLOW_BLAZE_CAKE} before consulting furnace fuel maps (Create registers
     * {@code create:blaze_cake} in {@code neoforge:furnace_fuels} at 6400 ticks as well as in its
     * superheated data map). Optional Create data maps / tags are queried only when Create is loaded.</p>
     */
    public static int resolveFuelBurnTime(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!ALLOW_BLAZE_CAKE && isBlazeCakeId(id)) {
            return 0;
        }
        boolean createLoaded = ModList.get() != null && ModList.get().isLoaded("create");
        if (createLoaded) {
            if (!ALLOW_BLAZE_CAKE && CreateFuelBridge.isSuperheatedFuel(stack)) {
                return 0;
            }
            int regularDataMap = CreateFuelBridge.regularDataMapBurnTime(stack);
            if (regularDataMap > 0) {
                return regularDataMap;
            }
        }
        int furnaceBurnTime = stack.getBurnTime(null);
        if (furnaceBurnTime > 0) {
            return furnaceBurnTime;
        }
        if (createLoaded && CreateFuelBridge.isRegularTagFuel(stack)) {
            return REGULAR_TAG_BURN_TIME;
        }
        return 0;
    }

    /** Lazy holder so Create classes are only resolved when Create is actually loaded. */
    private static final class CreateFuelBridge {
        private static boolean isSuperheatedFuel(ItemStack stack) {
            var fuel = stack.getItem().builtInRegistryHolder()
                    .getData(com.simibubi.create.api.registry.CreateDataMaps.SUPERHEATED_BLAZE_BURNER_FUELS);
            if (fuel != null) {
                return true;
            }
            return com.simibubi.create.AllTags.AllItemTags.BLAZE_BURNER_FUEL_SPECIAL.matches(stack);
        }

        private static int regularDataMapBurnTime(ItemStack stack) {
            var fuel = stack.getItem().builtInRegistryHolder()
                    .getData(com.simibubi.create.api.registry.CreateDataMaps.REGULAR_BLAZE_BURNER_FUELS);
            return fuel != null ? fuel.burnTime() : 0;
        }

        private static boolean isRegularTagFuel(ItemStack stack) {
            return com.simibubi.create.AllTags.AllItemTags.BLAZE_BURNER_FUEL_REGULAR.matches(stack);
        }
    }

    private StoveFuelRules() {
    }
}
